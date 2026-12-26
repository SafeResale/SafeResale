"""Listing-tied 1-1 polling chat (seller and buyer) — docs/13 PRD §6.4.

Collections:
  chat_threads: {listing_id, seller_id, buyer_id, participants, thread_with, last_message, last_message_at, updated_at, created_at, unread_counts}
    unique index on (listing_id, thread_with) == (listing_id, buyer_id)
  chat_messages: {thread_id, listing_id, sender_id, message, offer_price, created_at, type, read}
    index on (thread_id, created_at)
  chat_blocks: {blocker_id, blocked_id, created_at}
"""
import time
import re
from contextlib import asynccontextmanager
from typing import Optional

from bson import ObjectId
from bson.errors import InvalidId
from fastapi import APIRouter, Depends, HTTPException, Request, Query
from pydantic import BaseModel
from pymongo.errors import DuplicateKeyError

from app.core.listing_status import available_to_buyers
from app.core.db import get_db
from app.core.security import get_current_user

router = APIRouter(prefix="/chat", tags=["chat"])


def _oid(s: str) -> ObjectId:
    try:
        return ObjectId(s)
    except (InvalidId, Exception):
        raise HTTPException(status_code=422, detail={"code": "bad_id", "message": f"Invalid id: {s}"})


async def _ensure_indexes(db):
    try:
        await db.chat_threads.create_index([("listing_id", 1), ("thread_with", 1)], unique=True, background=True)
    except Exception:
        pass
    try:
        await db.chat_messages.create_index([("thread_id", 1), ("created_at", 1)], background=True)
    except Exception:
        pass
    try:
        await db.chat_blocks.create_index([("blocker_id", 1), ("blocked_id", 1)], unique=True, background=True)
    except Exception:
        pass


# Remove decorative prefixes from older generated notices without changing
# stored messages or the text a buyer or seller typed.
_NOTICE_PREFIX = re.compile(r"^[\U0001F000-\U0001FAFF\u2600-\u27BF\uFE0F\u200D ]+")


def _notice_text(text):
    return _NOTICE_PREFIX.sub("", text or "")


@asynccontextmanager
async def _offer_change(db, thread_id, enabled=True):
    """Serialize offer writes per buyer and listing, including across workers."""
    if not enabled:
        yield
        return
    now = time.time()
    owner = ObjectId()
    thread = await db.chat_threads.find_one_and_update(
        {"_id": thread_id, "$or": [{"offer_lock": None}, {"offer_lock.expires": {"$lt": now}}]},
        {"$set": {"offer_lock": {"id": owner, "expires": now + 30}}},
    )
    if not thread:
        raise HTTPException(409, detail={"code": "offer_busy", "message": "Offer is being updated. Please retry."})
    try:
        if (thread.get("offer_status") == "accepted" or thread.get("accepted_offer_price") is not None
                or thread.get("agreed_price") is not None):
            raise HTTPException(409, detail={"code": "offer_accepted",
                                            "message": "An offer has already been accepted for this conversation."})
        if await db.escrows.find_one({
            "listing_id": thread["listing_id"],
            "buyer_id": thread["buyer_id"],
            "status": {"$in": ["held", "in_review", "released"]},
        }, {"_id": 1}):
            raise HTTPException(409, detail={"code": "offer_payment_started",
                                            "message": "Offers are closed after payment."})
        yield
    finally:
        await db.chat_threads.update_one({"_id": thread_id, "offer_lock.id": owner},
                                         {"$unset": {"offer_lock": ""}})


class SendIn(BaseModel):
    message: str
    offer_price: Optional[float] = None
    recipient_id: Optional[str] = None  # optional: seller specifies buyer


def _is_blocked_sync(blocks, a: ObjectId, b: ObjectId) -> bool:
    # check caller has fetched blocks? helper for later
    return False


# ── POST /chat/listings/{listing_id}/send ───────────────────────────

async def _chat_read_only(db, lid, listing):
    # A release may already be committed while the listing update is still pending.
    if listing and listing.get("status") == "sold":
        return True
    return await db.escrows.find_one({"listing_id": lid, "status": "released"}, {"_id": 1}) is not None


async def _require_open_chat(db, lid, listing):
    if await _chat_read_only(db, lid, listing):
        raise HTTPException(410, detail={"code": "chat_closed", "message": "Item sold. This conversation is read-only."})


@router.post("/listings/{listing_id}/send", status_code=201)
async def send_message(listing_id: str, body: SendIn, request: Request, user=Depends(get_current_user)):
    from app.core.rate_limit import check_rate_limit
    await check_rate_limit(request, "general", key=user["sub"])
    db = get_db()
    await _ensure_indexes(db)

    msg = (body.message or "").strip()
    if not msg:
        raise HTTPException(status_code=422, detail={"code": "empty_message", "message": "Message cannot be empty"})
    if len(msg) > 2000:
        raise HTTPException(status_code=422, detail={"code": "too_long", "message": "Message too long (max 2000)"})
    if body.offer_price is not None and (body.offer_price <= 0 or body.offer_price > 10_000_000):
        raise HTTPException(status_code=422, detail={"code": "bad_offer", "message": "Invalid offer price"})

    lid = _oid(listing_id)
    listing = await db.listings.find_one({"_id": lid})
    if not listing:
        raise HTTPException(status_code=404, detail={"code": "not_found", "message": "Listing not found"})

    await _require_open_chat(db, lid, listing)
    seller_id = listing.get("seller_id")
    # seller_id may be stored as ObjectId or string
    if isinstance(seller_id, str):
        try:
            seller_id = ObjectId(seller_id)
        except Exception:
            raise HTTPException(status_code=500, detail={"code": "bad_seller", "message": "Listing seller invalid"})
    if seller_id is None:
        raise HTTPException(status_code=500, detail={"code": "no_seller", "message": "Listing has no seller"})

    sender_id = _oid(user["sub"])

    if body.offer_price is not None and str(seller_id) == user["sub"]:
        raise HTTPException(403, detail={"code": "buyer_only", "message": "Only buyers can make offers."})

    # Determine buyer_id / other_id
    if str(seller_id) == user["sub"]:
        # sender is seller
        if body.recipient_id:
            buyer_id = _oid(body.recipient_id)
            if str(buyer_id) == user["sub"]:
                raise HTTPException(status_code=400, detail={"code": "self_chat", "message": "Cannot chat with yourself"})
        else:
            # try to infer buyer from existing threads for this listing
            threads = await db.chat_threads.find({"listing_id": lid, "seller_id": seller_id}).to_list(100)
            if not threads:
                raise HTTPException(status_code=400, detail={"code": "no_thread", "message": "No existing conversation for this listing — buyer must message first, or specify recipient_id"})
            if len(threads) > 1:
                raise HTTPException(status_code=400, detail={"code": "ambiguous_thread", "message": "Multiple buyers for this listing — specify recipient_id"})
            buyer_id = threads[0]["buyer_id"]
            if isinstance(buyer_id, str):
                buyer_id = ObjectId(buyer_id)
    else:
        buyer_id = sender_id

    if str(buyer_id) == str(seller_id):
        raise HTTPException(status_code=400, detail={"code": "self_chat", "message": "Cannot chat with yourself"})

    other_id = seller_id if str(buyer_id) == user["sub"] else buyer_id

    # Block check: if either has blocked the other, forbid
    blocked = await db.chat_blocks.find_one({
        "$or": [
            {"blocker_id": other_id, "blocked_id": sender_id},
            {"blocker_id": sender_id, "blocked_id": other_id},
        ]
    })
    if blocked:
        raise HTTPException(status_code=403, detail={"code": "blocked", "message": "You cannot message this user (blocked)"})

    now = time.time()
    # Find or create thread
    filt = {"listing_id": lid, "buyer_id": buyer_id}
    thread = await db.chat_threads.find_one(filt)
    if (thread is None or body.offer_price is not None) and not await available_to_buyers(db, listing):
        raise HTTPException(status_code=409, detail={"code": "unavailable", "message": "Listing no longer available"})
    is_new = thread is None
    if thread is None:
        doc = {
            "listing_id": lid,
            "seller_id": seller_id,
            "buyer_id": buyer_id,
            "participants": [seller_id, buyer_id],
            "thread_with": str(buyer_id),
            "last_message": msg,
            "last_message_at": now,
            "updated_at": now,
            "created_at": now,
            "unread_counts": {str(other_id): 1, str(sender_id): 0},
        }
        try:
            res = await db.chat_threads.insert_one(doc)
            doc["_id"] = res.inserted_id
            thread = doc
        except DuplicateKeyError:
            thread = await db.chat_threads.find_one(filt)
            if thread is None:
                raise HTTPException(status_code=500, detail={"code": "thread_error", "message": "Could not create thread"})
            is_new = False

    thread_id = thread["_id"]

    # Insert message
    mdoc = {
        "thread_id": thread_id,
        "listing_id": lid,
        "sender_id": sender_id,
        "message": msg,
        "offer_price": body.offer_price,
        "offer_status": "pending" if body.offer_price is not None else None,
        "created_at": now,
        "type": "offer" if body.offer_price is not None else "text",
        "read": False,
    }
    async with _offer_change(db, thread_id, body.offer_price is not None):
        res2 = await db.chat_messages.insert_one(mdoc)
        mdoc["_id"] = res2.inserted_id

        # Update thread last_message / unread
        # For a newly created thread unread was already set to 1, so only bump if not new
        if is_new:
            await db.chat_threads.update_one(
                {"_id": thread_id},
                {"$set": {"last_message": msg, "last_message_at": now, "updated_at": now}},
            )
        else:
            await db.chat_threads.update_one(
                {"_id": thread_id},
                {
                    "$set": {"last_message": msg, "last_message_at": now, "updated_at": now},
                    "$inc": {f"unread_counts.{str(other_id)}": 1},
                },
            )

    # Send push notification to the recipient
    try:
        from app.core.fcm import send_notification
        sender_user = await db.users.find_one({"_id": sender_id})
        sender_name = sender_user.get("full_name") or sender_user.get("name") or sender_user.get("email") or "User"
        notif_title = f"Message on {listing.get('title', 'Ad')[:24]}"
        notif_body = f"{sender_name}: {msg[:80]}"
        await send_notification(
            user_id=other_id,
            title=notif_title,
            body=notif_body,
            data={"listing_id": listing_id, "thread_id": str(thread_id), "type": "chat"},
            notification_type="chat"
        )
    except Exception as e:
        print(f"[chat] notification warning: {e}")

    return {
        "message": {
            "id": str(mdoc["_id"]),
            "thread_id": str(thread_id),
            "listing_id": listing_id,
            "sender_id": str(sender_id),
            "message": msg,
            "offer_price": body.offer_price,
            "created_at": now,
            "type": mdoc["type"],
        },
        "thread_id": str(thread_id),
    }


# ── POST /chat/messages/{message_id}/accept-offer ───────────────────

@router.post("/messages/{message_id}/accept-offer")
async def accept_offer(message_id: str, request: Request, user=Depends(get_current_user)):
    db = get_db()
    await _ensure_indexes(db)
    mid = _oid(message_id)
    msg = await db.chat_messages.find_one({"_id": mid})
    if not msg:
        raise HTTPException(status_code=404, detail={"code": "not_found", "message": "Message not found"})

    if msg.get("type") != "offer" or msg.get("offer_price") is None:
        raise HTTPException(status_code=400, detail={"code": "not_an_offer", "message": "Message is not an offer"})

    thread = await db.chat_threads.find_one({"_id": msg["thread_id"]})
    if not thread:
        raise HTTPException(status_code=404, detail={"code": "thread_not_found", "message": "Thread not found"})

    seller_id = thread.get("seller_id")
    if str(seller_id) != user["sub"]:
        raise HTTPException(status_code=403, detail={"code": "forbidden", "message": "Only the seller can accept offers"})
    lid = thread["listing_id"]
    await _require_open_chat(db, lid, await db.listings.find_one({"_id": lid}, {"status": 1}))

    if msg.get("offer_status") == "accepted":
        return {
            "success": True,
            "message_id": message_id,
            "offer_status": "accepted",
            "accepted_offer_price": float(msg["offer_price"]),
            "message": "Offer already accepted",
        }

    if msg.get("offer_status") == "rejected":
        raise HTTPException(status_code=400, detail={"code": "already_rejected", "message": "Offer was already rejected"})

    now = time.time()
    offer_price = float(msg["offer_price"])
    buyer_id = msg["sender_id"]

    if str(thread.get("buyer_id")) != str(buyer_id):
        raise HTTPException(409, detail={"code": "invalid_offer", "message": "Invalid offer sender."})

    async with _offer_change(db, thread["_id"]):
        # Mark this offer as accepted
        changed = await db.chat_messages.update_one(
            {"_id": mid, "offer_status": "pending"},
            {"$set": {"offer_status": "accepted", "resolved_at": now}}
        )
        if not changed.matched_count:
            raise HTTPException(409, detail={"code": "offer_closed", "message": "This offer is no longer pending."})

        # Mark other pending offers in this thread as superseded
        await db.chat_messages.update_many(
            {"thread_id": thread["_id"], "type": "offer", "_id": {"$ne": mid}, "offer_status": "pending"},
            {"$set": {"offer_status": "superseded", "resolved_at": now}}
        )

        # Update thread with accepted offer price and status
        await db.chat_threads.update_one(
            {"_id": thread["_id"]},
            {"$set": {
                "accepted_offer_price": offer_price,
                "accepted_buyer_id": buyer_id,
                "offer_status": "accepted",
                "agreed_price": offer_price,
                "updated_at": now,
            }}
        )

    # Post system notification message into chat thread
    notice_text = f"Offer Accepted: Agreed price is ₹{int(offer_price)}. Proceed to payment with SafePay to reserve the item."
    await db.chat_messages.insert_one({
        "thread_id": thread["_id"],
        "listing_id": msg["listing_id"],
        "sender_id": _oid(user["sub"]),
        "message": notice_text,
        "type": "system",
        "created_at": now,
        "read": False,
    })
    await db.chat_threads.update_one(
        {"_id": thread["_id"]},
        {"$set": {"last_message": notice_text, "last_message_at": now, "updated_at": now}}
    )

    # Notify buyer via push
    try:
        from app.core.fcm import send_notification
        await send_notification(
            user_id=buyer_id,
            title="Offer Accepted!",
            body=f"Your offer of ₹{int(offer_price)} has been accepted. You can now proceed to payment.",
            data={"listing_id": str(msg["listing_id"]), "thread_id": str(thread["_id"]), "type": "offer_accepted"},
            notification_type="offer"
        )
    except Exception as e:
        print(f"[chat] notification warning: {e}")

    return {
        "success": True,
        "message_id": message_id,
        "offer_status": "accepted",
        "accepted_offer_price": offer_price,
        "message": "Offer accepted successfully",
    }


# ── POST /chat/messages/{message_id}/reject-offer ───────────────────

@router.post("/messages/{message_id}/reject-offer")
async def reject_offer(message_id: str, request: Request, user=Depends(get_current_user)):
    db = get_db()
    await _ensure_indexes(db)
    mid = _oid(message_id)
    msg = await db.chat_messages.find_one({"_id": mid})
    if not msg:
        raise HTTPException(status_code=404, detail={"code": "not_found", "message": "Message not found"})

    if msg.get("type") != "offer" or msg.get("offer_price") is None:
        raise HTTPException(status_code=400, detail={"code": "not_an_offer", "message": "Message is not an offer"})

    thread = await db.chat_threads.find_one({"_id": msg["thread_id"]})
    if not thread:
        raise HTTPException(status_code=404, detail={"code": "thread_not_found", "message": "Thread not found"})

    seller_id = thread.get("seller_id")
    if str(seller_id) != user["sub"]:
        raise HTTPException(status_code=403, detail={"code": "forbidden", "message": "Only the seller can reject offers"})
    lid = thread["listing_id"]
    await _require_open_chat(db, lid, await db.listings.find_one({"_id": lid}, {"status": 1}))

    if msg.get("offer_status") == "rejected":
        return {"success": True, "message_id": message_id, "offer_status": "rejected", "message": "Offer already rejected"}

    now = time.time()
    offer_price = float(msg["offer_price"])
    buyer_id = msg["sender_id"]

    async with _offer_change(db, thread["_id"]):
        changed = await db.chat_messages.update_one(
            {"_id": mid, "offer_status": "pending"},
            {"$set": {"offer_status": "rejected", "resolved_at": now}}
        )
        if not changed.matched_count:
            raise HTTPException(409, detail={"code": "offer_closed", "message": "This offer is no longer pending."})

    notice_text = f"Offer of ₹{int(offer_price)} was declined by the seller."
    await db.chat_messages.insert_one({
        "thread_id": thread["_id"],
        "listing_id": msg["listing_id"],
        "sender_id": _oid(user["sub"]),
        "message": notice_text,
        "type": "system",
        "created_at": now,
        "read": False,
    })
    await db.chat_threads.update_one(
        {"_id": thread["_id"]},
        {"$set": {"last_message": notice_text, "last_message_at": now, "updated_at": now}}
    )

    try:
        from app.core.fcm import send_notification
        await send_notification(
            user_id=buyer_id,
            title="Offer Declined",
            body=f"Your offer of ₹{int(offer_price)} was declined by the seller.",
            data={"listing_id": str(msg["listing_id"]), "thread_id": str(thread["_id"]), "type": "offer_declined"},
            notification_type="offer"
        )
    except Exception as e:
        print(f"[chat] notification warning: {e}")

    return {
        "success": True,
        "message_id": message_id,
        "offer_status": "rejected",
        "message": "Offer rejected successfully",
    }


# ── GET /chat (inbox) ───────────────────────────────────────────────

@router.get("")
async def list_threads(request: Request, user=Depends(get_current_user)):
    db = get_db()
    await _ensure_indexes(db)
    uid = _oid(user["sub"])
    threads = await db.chat_threads.find({"participants": uid}).sort("updated_at", -1).to_list(100)
    released = set(await db.escrows.distinct("listing_id", {
        "listing_id": {"$in": [t["listing_id"] for t in threads]}, "status": "released",
    })) if threads else set()
    out = []
    for t in threads:
        lid = t["listing_id"]
        listing = await db.listings.find_one({"_id": lid})
        if listing is None:
            continue
        # other user
        buyer_id = t.get("buyer_id")
        seller_id = t.get("seller_id")
        if isinstance(buyer_id, str):
            try:
                buyer_id = ObjectId(buyer_id)
            except Exception:
                buyer_id = None
        if isinstance(seller_id, str):
            try:
                seller_id = ObjectId(seller_id)
            except Exception:
                seller_id = None
        other_id = seller_id if str(buyer_id) == user["sub"] else buyer_id
        if other_id is None:
            other = {"id": "", "name": "Unknown", "email": ""}
        else:
            u = await db.users.find_one({"_id": other_id})
            if u:
                other = {"id": str(u["_id"]), "name": u.get("name") or "User", "email": u.get("email") or ""}
            else:
                other = {"id": str(other_id), "name": "User", "email": ""}
        unread = 0
        try:
            uc = t.get("unread_counts") or {}
            unread = int(uc.get(user["sub"], 0) or 0)
        except Exception:
            unread = 0
        # listing brief
        lb = {
            "id": str(listing["_id"]),
            "title": listing.get("title") or "",
            "price": listing.get("price") or 0,
            "category": listing.get("category") or "",
            "status": listing.get("status") or "",
        }
        # try to fetch cover thumbnail key (first image)
        is_selling = str(seller_id) == user["sub"] if seller_id else False
        out.append({
            "thread_id": str(t["_id"]),
            "read_only": listing.get("status") == "sold" or lid in released,
            "listing_id": str(t["listing_id"]),
            "listing": lb,
            "other_user": other,
            "last_message": _notice_text(t.get("last_message")),
            "last_message_at": t.get("last_message_at") or t.get("updated_at") or 0,
            "updated_at": t.get("updated_at") or 0,
            "unread": unread,
            "role": "selling" if is_selling else "buying",
        })
    return {"threads": out, "total": len(out)}


# ── GET /chat/listings/{listing_id}/messages ────────────────────────

@router.get("/listings/{listing_id}/messages")
async def get_messages(
    listing_id: str,
    request: Request,
    page: int = Query(1, ge=1),
    page_size: int = Query(20, ge=1, le=100),
    latest: bool = False,
    with_user: Optional[str] = Query(None, alias="with"),
    buyer_id: Optional[str] = Query(None),
    user=Depends(get_current_user),
):
    db = get_db()
    await _ensure_indexes(db)
    lid = _oid(listing_id)
    uid = _oid(user["sub"])

    listing_doc = await db.listings.find_one({"_id": lid})
    read_only = await _chat_read_only(db, lid, listing_doc)

    # Resolve thread
    # with_user / buyer_id hints for seller viewing a specific buyer thread
    hint = with_user or buyer_id
    # also support recipient_id via query param "recipient_id"
    qp = request.query_params.get("recipient_id")
    if not hint and qp:
        hint = qp

    thread = None
    if hint:
        try:
            hint_oid = ObjectId(hint)
        except Exception:
            raise HTTPException(status_code=422, detail={"code": "bad_hint", "message": "Invalid with user id"})
        thread = await db.chat_threads.find_one({"listing_id": lid, "buyer_id": hint_oid, "participants": uid})
        if thread is None:
            thread = await db.chat_threads.find_one({"listing_id": lid, "participants": {"$all": [uid, hint_oid]}})
    else:
        # find threads where user participates for this listing
        candidates = await db.chat_threads.find({"listing_id": lid, "participants": uid}).sort("updated_at", -1).to_list(100)
        if not candidates:
            return {"messages": [], "read_only": read_only, "total": 0, "page": page, "page_size": page_size, "thread_id": None}
        if len(candidates) == 1:
            thread = candidates[0]
        else:
            raise HTTPException(status_code=409, detail={"code": "ambiguous_thread",
                "message": "Select a buyer from your inbox."})

    if thread is None:
        return {"messages": [], "read_only": read_only, "total": 0, "page": page, "page_size": page_size, "thread_id": None}

    thread_id = thread["_id"]
    total = await db.chat_messages.count_documents({"thread_id": thread_id})
    skip = (page - 1) * page_size
    direction = -1 if latest else 1
    msgs = await db.chat_messages.find({"thread_id": thread_id}).sort(
        [("created_at", direction), ("_id", direction)]
    ).skip(skip).limit(page_size).to_list(page_size)
    if latest:
        msgs.reverse()

    # Mark read: messages sent by other user become read, and unread count reset
    await db.chat_messages.update_many({"thread_id": thread_id, "sender_id": {"$ne": uid}, "read": False}, {"$set": {"read": True}})
    await db.chat_threads.update_one({"_id": thread_id}, {"$set": {f"unread_counts.{user['sub']}": 0}})

    # Fetch other_user and listing info for clean header & offer resolution
    buyer_id = thread.get("buyer_id")
    seller_id = thread.get("seller_id")
    other_id = seller_id if str(buyer_id) == user["sub"] else buyer_id

    other_user_data = {"id": str(other_id) if other_id else "", "name": "SafeResale User", "email": ""}
    if other_id:
        try:
            u = await db.users.find_one({"_id": ObjectId(str(other_id))})
            if u:
                other_user_data = {
                    "id": str(u["_id"]),
                    "name": u.get("name") or u.get("full_name") or ("Seller" if str(buyer_id) == user["sub"] else "Buyer"),
                    "email": u.get("email") or "",
                }
        except Exception:
            pass

    listing_data = {"id": str(lid), "title": "Product", "price": 0.0, "seller_id": str(seller_id) if seller_id else ""}
    if listing_doc:
        listing_data = {
            "id": str(listing_doc["_id"]),
            "title": listing_doc.get("title") or "Product",
            "price": float(listing_doc.get("price") or 0.0),
            "seller_id": str(listing_doc.get("seller_id") or ""),
        }

    out = []
    for m in msgs:
        out.append({
            "id": str(m["_id"]),
            "thread_id": str(m["thread_id"]),
            "listing_id": str(m["listing_id"]),
            "sender_id": str(m["sender_id"]),
            "message": _notice_text(m.get("message")) if m.get("type") == "system" else m.get("message") or "",
            "offer_price": m.get("offer_price"),
            "offer_status": m.get("offer_status") or ("pending" if m.get("offer_price") is not None else None),
            "created_at": m.get("created_at") or 0,
            "type": m.get("type") or "text",
            "read": m.get("read", False),
        })
    return {
        "messages": out,
        "read_only": read_only,
        "total": total,
        "page": page,
        "page_size": page_size,
        "thread_id": str(thread_id),
        "other_user": other_user_data,
        "listing": listing_data,
        "accepted_offer_price": thread.get("accepted_offer_price"),
        "offer_status": thread.get("offer_status"),
    }


# ── Block / Unblock ─────────────────────────────────────────────────

@router.post("/block/{user_id}", status_code=200)
@router.post("/block-user/{user_id}", status_code=200)
async def block_user(user_id: str, request: Request, user=Depends(get_current_user)):
    from app.core.rate_limit import check_rate_limit
    await check_rate_limit(request, "general", key=user["sub"])
    db = get_db()
    await _ensure_indexes(db)
    if user_id == user["sub"]:
        raise HTTPException(status_code=400, detail={"code": "self_block", "message": "Cannot block yourself"})
    target = _oid(user_id)
    exists = await db.users.find_one({"_id": target})
    if not exists:
        raise HTTPException(status_code=404, detail={"code": "not_found", "message": "User not found"})
    blocker = _oid(user["sub"])
    await db.chat_blocks.update_one(
        {"blocker_id": blocker, "blocked_id": target},
        {"$set": {"blocker_id": blocker, "blocked_id": target, "created_at": time.time()}},
        upsert=True,
    )
    return {"blocked": True, "user_id": user_id}


@router.post("/unblock/{user_id}", status_code=200)
@router.post("/unblock-user/{user_id}", status_code=200)
@router.delete("/block/{user_id}", status_code=200)
@router.delete("/block-user/{user_id}", status_code=200)
async def unblock_user(user_id: str, request: Request, user=Depends(get_current_user)):
    db = get_db()
    await _ensure_indexes(db)
    target = _oid(user_id)
    blocker = _oid(user["sub"])
    await db.chat_blocks.delete_one({"blocker_id": blocker, "blocked_id": target})
    return {"blocked": False, "user_id": user_id}


@router.get("/blocked")
async def list_blocked(user=Depends(get_current_user)):
    db = get_db()
    await _ensure_indexes(db)
    blocker = _oid(user["sub"])
    rows = await db.chat_blocks.find({"blocker_id": blocker}).to_list(100)
    out = []
    for r in rows:
        uid = r["blocked_id"]
        u = await db.users.find_one({"_id": uid})
        out.append({
            "user_id": str(uid),
            "name": (u.get("name") if u else None) or "User",
            "email": (u.get("email") if u else None) or "",
            "created_at": r.get("created_at") or 0,
        })
    return {"blocked": out, "total": len(out)}

