import hashlib
import hmac
import secrets
import time
from typing import Optional
from bson import ObjectId
from fastapi import APIRouter, Depends, HTTPException
import httpx
from pydantic import BaseModel, Field
from pymongo.errors import DuplicateKeyError

from app.core.config import settings
from app.core.listing_status import available_to_buyers
from app.core.db import get_db
from app.api.payouts import destination, snapshot, transition, expire_checkouts, CHECKOUT_TTL
from app.core.security import get_current_user, require_role

# Admin router (existing backward-compatible admin surface)
router = APIRouter(prefix="/admin/escrows", tags=["admin", "escrow"])

# Buyer/Seller user-facing router
buyer_router = APIRouter(prefix="/escrow", tags=["escrow"])

MIN_CHECKOUT_VERSION = 2
ESCROW_STATUSES = ("expired", "pending", "held", "in_review", "released", "refunded")

TRANSITIONS = {
    "pending": ("held", "refunded"),
    "held": ("in_review", "released", "refunded"),
    "in_review": ("released", "refunded"),
}


def _must_be(s: str) -> None:
    if s not in ESCROW_STATUSES:
        raise HTTPException(status_code=422, detail={"code": "bad_status", "message": f"Unknown status '{s}'"})


def _transition_from(current: str, action: str) -> str:
    nxt = {
        "hold": "held",
        "review": "in_review",
        "release": "released",
        "refund": "refunded",
    }.get(action)
    if nxt is None:
        raise HTTPException(status_code=422, detail={"code": "bad_action", "message": f"Unknown action '{action}'"})
    if nxt not in TRANSITIONS.get(current, ()):
        raise HTTPException(
            status_code=409,
            detail={"code": "invalid_transition", "message": f"Cannot '{action}' an escrow in '{current}'"},
        )
    return nxt


async def _get_escrow(db, escrow_id: str) -> dict:
    try:
        oid = ObjectId(escrow_id)
    except Exception:
        raise HTTPException(status_code=422, detail={"code": "bad_id", "message": "Invalid escrow id"})
    doc = await db.escrows.find_one({"_id": oid})
    if not doc:
        raise HTTPException(status_code=404, detail={"code": "not_found", "message": "Escrow not found"})
    return doc


def _public(doc: dict, for_user_id: str | None = None, is_admin: bool = False) -> dict:
    out = {**doc, "_id": str(doc["_id"])}
    for k in ("listing_id", "buyer_id", "seller_id", "active_escrow_id"):
        if doc.get(k):
            out[k] = str(doc[k])
    # Protect OTP: Only the buyer (who generates and gives it) or admin sees it
    if not is_admin and for_user_id and str(doc.get("buyer_id")) != for_user_id:
        out.pop("delivery_otp", None)
    if not is_admin:
        out.pop("demo_payout", None)
        out.pop("route_payout", None)
    return out


async def _notify_chat(db, listing_id: ObjectId, buyer_id: ObjectId, sender_id: ObjectId, text: str):
    """Post an automated system/protection update into the listing chat thread."""
    try:
        now = time.time()
        thread = await db.chat_threads.find_one({
            "listing_id": listing_id,
            "$or": [{"thread_with": buyer_id}, {"buyer_id": buyer_id}],
        })
        if thread:
            await db.chat_messages.insert_one({
                "thread_id": thread["_id"],
                "listing_id": listing_id,
                "sender_id": sender_id,
                "message": text,
                "type": "system",
                "created_at": now,
                "read": False,
            })
            await db.chat_threads.update_one(
                {"_id": thread["_id"]},
                {"$set": {"last_message": text, "last_message_at": now, "updated_at": now}},
            )
    except Exception as e:
        print(f"[escrow] Failed to post chat notification: {e}")


# ─────────────────────────────────────────────────────────────────────────────
# ADMIN ENDPOINTS (/admin/escrows)
# ─────────────────────────────────────────────────────────────────────────────

@router.get("")
async def list_escrows(
    status: str | None = None,
    page: int = 1,
    page_size: int = 20,
    user=Depends(require_role("admin")),
):
    if status:
        _must_be(status)
    db = get_db()
    await expire_checkouts(db, {})
    q: dict = {"status": status} if status else {}
    total = await db.escrows.count_documents(q)
    docs = (
        await db.escrows.find(q)
        .sort("created_at", -1)
        .skip((page - 1) * page_size)
        .limit(page_size)
        .to_list(page_size)
    )
    return {"items": [_public(d, is_admin=True) for d in docs], "total": total, "page": page, "page_size": page_size}


@router.get("/kpis")
async def escrow_kpis(user=Depends(require_role("admin"))):
    db = get_db()
    held, review = 0.0, 0.0
    async for d in db.escrows.find({"status": {"$in": ["held", "in_review"]}}):
        if d["status"] == "held":
            held += d.get("amount", 0)
        else:
            review += d.get("amount", 0)
    counts = {}
    for s in ESCROW_STATUSES:
        counts[s] = await db.escrows.count_documents({"status": s})
    return {"held": round(held, 2), "in_review": round(review, 2), "in_hold_total": round(held + review, 2), "counts": counts}


@router.get("/{escrow_id}")
async def get_escrow(escrow_id: str, user=Depends(require_role("admin"))):
    db = get_db()
    doc = await _get_escrow(db, escrow_id)
    hops = await db.escrow_transitions.find({"escrow_id": doc["_id"]}).sort("created_at", 1).to_list(100)
    for h in hops:
        h["_id"] = str(h["_id"])
        h["escrow_id"] = str(h["escrow_id"])
        if h.get("actor_id"):
            h["actor_id"] = str(h["actor_id"])
    return {"escrow": _public(doc, is_admin=True), "transitions": hops}


async def _transition(escrow_id: str, action: str, user) -> dict:
    db = get_db()
    doc = await _get_escrow(db, escrow_id)
    nxt = _transition_from(doc["status"], action)
    now = time.time()

    # If action is refund and Razorpay was used, attempt Razorpay refund
    if action == "refund" and doc.get("razorpay_payment_id"):
        if (doc.get("demo_payout") or doc.get("route_payout")) and not settings.razorpay_key_id.startswith("rzp_test_"):
            raise HTTPException(503, "Demo refunds require test mode")
        try:
            async with httpx.AsyncClient(timeout=10.0) as client:
                rzp_resp = await client.post(
                    f"https://api.razorpay.com/v1/payments/{doc['razorpay_payment_id']}/refund",
                    auth=(settings.razorpay_key_id, settings.razorpay_key_secret),
                    json={"notes": {"escrow_id": str(doc["_id"]), "reason": "Admin arbitration refund"}},
                )
                if rzp_resp.status_code == 200:
                    doc["razorpay_refund_id"] = rzp_resp.json().get("id")
        except (httpx.HTTPError, ValueError):
            raise HTTPException(502, "Refund unconfirmed. Reconcile with Razorpay before retrying.") from None
        if not doc.get("razorpay_refund_id"):
            raise HTTPException(502, "Refund was not accepted by Razorpay")

    update_fields = {
        "status": nxt,
        "updated_at": now,
        "resolved_at" if nxt in ("released", "refunded") else "updated_at": now,
    }
    if doc.get("razorpay_refund_id"):
        update_fields["razorpay_refund_id"] = doc["razorpay_refund_id"]

    await transition(db, doc, nxt, update_fields)
    if nxt == "released":
        await db.listings.update_one({"_id": doc["listing_id"]}, {"$set": {"status": "sold", "updated_at": now}})
    await db.escrow_transitions.insert_one(
        {"escrow_id": doc["_id"], "from_status": doc["status"], "to_status": nxt, "action": action,
         "actor_id": ObjectId(user["sub"]), "actor_role": "admin", "created_at": now}
    )
    await db.audit_logs.insert_one(
        {"actor_id": ObjectId(user["sub"]), "actor_role": "admin", "action": f"admin.escrow.{action}",
         "target_type": "escrow", "target_id": doc["_id"],
         "detail": {"escrow_id": str(doc["_id"]), "from_status": doc["status"], "to_status": nxt},
         "created_at": now}
    )
    doc["status"] = nxt
    doc["updated_at"] = now
    return _public(doc, is_admin=True)


@router.post("/{escrow_id}/hold")
async def hold(escrow_id: str, user=Depends(require_role("admin"))):
    return {"escrow": await _transition(escrow_id, "hold", user)}


@router.post("/{escrow_id}/review")
async def review(escrow_id: str, user=Depends(require_role("admin"))):
    return {"escrow": await _transition(escrow_id, "review", user)}


@router.post("/{escrow_id}/release")
async def release(escrow_id: str, user=Depends(require_role("admin"))):
    return {"escrow": await _transition(escrow_id, "release", user)}


@router.post("/{escrow_id}/refund")
async def refund(escrow_id: str, user=Depends(require_role("admin"))):
    return {"escrow": await _transition(escrow_id, "refund", user)}


# ─────────────────────────────────────────────────────────────────────────────
# BUYER & SELLER USER ENDPOINTS (/escrow)
# ─────────────────────────────────────────────────────────────────────────────

class CreateEscrowIn(BaseModel):
    listing_id: str
    offer_price: Optional[float] = None
    app_version_code: int = Field(default=0, strict=True)


class VerifyPaymentIn(BaseModel):
    razorpay_payment_id: str
    razorpay_order_id: str
    razorpay_signature: str


class VerifyOtpIn(BaseModel):
    otp: str


class DisputeIn(BaseModel):
    reason: str
    details: Optional[str] = ""


def checkout_response(doc):
    return {"escrow_id": str(doc["_id"]), "listing_id": str(doc["listing_id"]),
            "listing_title": doc["listing_title"], "amount": doc["amount"], "currency": "INR",
            "razorpay_order_id": doc["razorpay_order_id"], "razorpay_key_id": settings.razorpay_key_id}


@buyer_router.post("/orders/create", status_code=201)
async def create_order(body: CreateEscrowIn, user=Depends(get_current_user)):
    """Only creation requires an upgrade. Existing payments must still verify."""
    if body.app_version_code < MIN_CHECKOUT_VERSION:
        raise HTTPException(426, {"code": "update_required", "minimum_version": MIN_CHECKOUT_VERSION,
                                  "message": "Update SafeResale to version 1.1.0 or later before buying."})
    db = get_db()
    try:
        lid = ObjectId(body.listing_id)
    except Exception:
        raise HTTPException(status_code=422, detail={"code": "bad_id", "message": "Invalid listing id"})

    listing = await db.listings.find_one({"_id": lid})
    if not listing:
        raise HTTPException(status_code=404, detail={"code": "not_found", "message": "Listing not found"})

    if not await available_to_buyers(db, listing):
        raise HTTPException(status_code=409, detail={"code": "unavailable", "message": "Listing no longer available"})

    seller_id = listing.get("seller_id")
    if isinstance(seller_id, str):
        try:
            seller_id = ObjectId(seller_id)
        except Exception:
            raise HTTPException(status_code=500, detail={"code": "bad_seller", "message": "Invalid seller on listing"})

    buyer_id = ObjectId(user["sub"])
    if seller_id == buyer_id:
        raise HTTPException(status_code=400, detail={"code": "self_purchase", "message": "Cannot buy your own listing"})

    bank = await destination(db, seller_id)
    if not bank:
        raise HTTPException(409, "Seller needs a saved test bank account before checkout")
    if not settings.razorpay_key_id.startswith("rzp_test_"):
        raise HTTPException(503, "Demo payouts require Razorpay test mode. Live checkout is disabled.")

    active = await db.escrows.find_one({
        "listing_id": lid,
        "status": {"$in": ["held", "in_review"]},
    })
    if active:
        raise HTTPException(status_code=409, detail={"code": "already_sold", "message": "Item is already held in escrow"})

    # Check if there is an accepted offer between this buyer and seller
    accepted_thread = await db.chat_threads.find_one({
        "listing_id": lid,
        "buyer_id": buyer_id,
        "offer_status": "accepted",
    })
    if accepted_thread and accepted_thread.get("accepted_offer_price"):
        amount = float(accepted_thread["accepted_offer_price"])
    elif body.offer_price is not None and body.offer_price > 0:
        # Prevent payment initiation on an unaccepted offer
        raise HTTPException(
            status_code=400,
            detail={
                "code": "offer_not_accepted",
                "message": "This offer has not been accepted by the seller. Please wait for seller acceptance before proceeding to payment."
            }
        )
    else:
        amount = float(listing.get("price", 0))

    if amount <= 0:
        raise HTTPException(status_code=422, detail={"code": "invalid_amount", "message": "Listing price must be greater than zero"})

    await expire_checkouts(db, {"listing_id": lid})
    # Only this generation participates in the unique index. Preserve older attempts.
    await db.escrows.create_index(
        [("listing_id", 1), ("buyer_id", 1)], unique=True, name="one_pending_checkout_v2",
        partialFilterExpression={"status": "pending", "checkout_v2": True})
    pending = {"listing_id": lid, "buyer_id": buyer_id, "status": "pending", "checkout_v2": True}

    def reuse(existing):
        if (existing["amount"] != amount or existing["seller_id"] != seller_id
                or existing["demo_payout"]["version"] != bank["version"]):
            raise HTTPException(409, "Checkout details changed. Wait for the previous checkout to expire.")
        return checkout_response(existing)

    previous = await db.escrows.find_one(pending)
    if previous:
        return reuse(previous)

    amount_paise = int(round(amount * 100))
    now = time.time()
    try:
        async with httpx.AsyncClient(timeout=10.0) as client:
            rzp_res = await client.post(
                "https://api.razorpay.com/v1/orders",
                auth=(settings.razorpay_key_id, settings.razorpay_key_secret),
                json={
                    "amount": amount_paise,
                    "currency": "INR",
                    "receipt": f"escrow_{int(now)}",
                    "notes": {
                        "listing_id": body.listing_id,
                        "buyer_id": user["sub"],
                        "title": listing.get("title", "Product")[:30],
                    },
                },
            )
            if rzp_res.status_code != 200:
                raise HTTPException(status_code=502, detail={"code": "razorpay_error", "message": f"Razorpay order failed: {rzp_res.text}"})
            rzp_order = rzp_res.json()
            rzp_order_id = rzp_order["id"]
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(status_code=502, detail={"code": "razorpay_unreachable", "message": str(e)})

    escrow_id = ObjectId()
    escrow_doc = {
        "_id": escrow_id,
        "checkout_v2": True,
        "expires_at": now + CHECKOUT_TTL,
        "demo_payout": snapshot(bank, amount),
        "listing_id": lid,
        "listing_title": listing.get("title", "Product"),
        "buyer_id": buyer_id,
        "buyer_email": user.get("email", ""),
        "seller_id": seller_id,
        "amount": amount,
        "currency": "INR",
        "status": "pending",
        "razorpay_order_id": rzp_order_id,
        "created_at": now,
        "updated_at": now,
    }
    try:
        await db.escrows.insert_one(escrow_doc)
    except DuplicateKeyError:
        previous = await db.escrows.find_one(pending)
        if previous:
            return reuse(previous)
        raise HTTPException(409, "Order changed. Refresh before checkout.")
    await db.escrow_transitions.insert_one({
        "escrow_id": escrow_id,
        "from_status": None,
        "to_status": "pending",
        "action": "create",
        "actor_id": buyer_id,
        "actor_role": "buyer",
        "created_at": now,
    })

    return checkout_response(escrow_doc)


@buyer_router.post("/orders/{escrow_id}/verify-payment")
async def verify_payment(escrow_id: str, body: VerifyPaymentIn, user=Depends(get_current_user)):
    """Verifies Razorpay payment signature and locks funds in Escrow ('held')."""
    db = get_db()
    doc = await _get_escrow(db, escrow_id)

    if str(doc["buyer_id"]) != user["sub"]:
        raise HTTPException(status_code=403, detail={"code": "forbidden", "message": "Only buyer can verify this payment"})

    if doc["status"] not in ("pending", "expired"):
        if doc["status"] == "held":
            return {"escrow": _public(doc, for_user_id=user["sub"]), "message": "Payment already verified and held"}
        raise HTTPException(status_code=409, detail={"code": "invalid_status", "message": f"Escrow is in '{doc['status']}' state"})

    if body.razorpay_order_id != doc["razorpay_order_id"]:
        raise HTTPException(400, "Order mismatch")
    msg = f"{body.razorpay_order_id}|{body.razorpay_payment_id}".encode()
    gen_sig = hmac.new(settings.razorpay_key_secret.encode(), msg, hashlib.sha256).hexdigest()

    if not hmac.compare_digest(gen_sig, body.razorpay_signature):
        raise HTTPException(status_code=400, detail={"code": "bad_signature", "message": "Razorpay payment signature mismatch"})

    # Expiry stops reuse, but a delayed signed payment still needs reconciliation.
    if await db.escrows.find_one({"listing_id": doc["listing_id"], "_id": {"$ne": doc["_id"]},
                                  "status": {"$in": ["held", "in_review", "released"]}}):
        raise HTTPException(409, "Another order already holds this listing. Contact support for reconciliation.")
    now = time.time()
    await transition(db, doc, "held", {
            "razorpay_payment_id": body.razorpay_payment_id,
            "paid_at": now,
            "updated_at": now,
        })
    await db.escrow_transitions.insert_one({
        "escrow_id": doc["_id"],
        "from_status": doc["status"],
        "to_status": "held",
        "action": "pay",
        "actor_id": ObjectId(user["sub"]),
        "actor_role": "buyer",
        "created_at": now,
    })

    # Mark listing as reserved
    await db.listings.update_one(
        {"_id": doc["listing_id"]},
        {"$set": {"status": "reserved", "active_escrow_id": str(doc["_id"]), "updated_at": now}},
    )

    # Post chat notification
    notice = f"SafePay Protection Active: Payment of ₹{doc.get('amount', 0):.0f} is securely held in escrow. Meet for in-person inspection and Handover OTP verification."
    await _notify_chat(db, doc["listing_id"], doc["buyer_id"], ObjectId(user["sub"]), notice)

    # Send push notifications
    try:
        from app.core.fcm import send_notification
        # To seller
        await send_notification(
            user_id=doc["seller_id"],
            title="Payment Secured in Escrow",
            body=f"Buyer paid ₹{doc.get('amount', 0):.0f} for {doc.get('listing_title', 'item')}. Please coordinate delivery in Chat.",
            data={"listing_id": str(doc["listing_id"]), "type": "escrow_held"},
            notification_type="escrow"
        )
        # To buyer
        await send_notification(
            user_id=doc["buyer_id"],
            title="Escrow Funded Successfully",
            body=f"Your ₹{doc.get('amount', 0):.0f} is securely held. Inspect the item upon delivery before sharing Handover OTP.",
            data={"listing_id": str(doc["listing_id"]), "type": "escrow_held"},
            notification_type="escrow"
        )
    except Exception as e:
        print(f"[escrow] push notification warning: {e}")

    doc["status"] = "held"
    doc["razorpay_payment_id"] = body.razorpay_payment_id
    doc["paid_at"] = now
    doc["updated_at"] = now
    return {"escrow": _public(doc, for_user_id=user["sub"])}


@buyer_router.post("/orders/{escrow_id}/generate-otp")
async def generate_handover_otp(escrow_id: str, user=Depends(get_current_user)):
    """Buyer reveals/generates the 6-digit delivery handover OTP to share with seller upon receiving the item."""
    db = get_db()
    doc = await _get_escrow(db, escrow_id)

    if str(doc["buyer_id"]) != user["sub"]:
        raise HTTPException(status_code=403, detail={"code": "forbidden", "message": "Only buyer can generate delivery OTP"})

    if doc["status"] != "held":
        raise HTTPException(status_code=409, detail={"code": "invalid_status", "message": f"Escrow is in '{doc['status']}' state"})

    now = time.time()
    if doc.get("handover_at"):
        raise HTTPException(409, "Handover already recorded")
    otp = doc.get("delivery_otp")
    if not otp:
        otp = f"{secrets.randbelow(900000) + 100000}"
        result = await db.escrows.update_one(
            {"_id": doc["_id"], "status": "held", "handover_at": None, "delivery_otp": None},
            {"$set": {"delivery_otp": otp, "otp_generated_at": now, "updated_at": now}}
        )
        if not result.matched_count:
            raise HTTPException(409, "Order changed. Refresh and try again.")
        doc["delivery_otp"] = otp

        notice = "Handover Code Ready: Buyer has generated their 6-digit Handover OTP. Enter the code upon physical meetup to record delivery before buyer review."
        await _notify_chat(db, doc["listing_id"], doc["buyer_id"], ObjectId(user["sub"]), notice)

        try:
            from app.core.fcm import send_notification
            await send_notification(
                user_id=doc["seller_id"],
                title="Buyer Ready for Handover",
                body=f"Buyer is ready for handover of {doc.get('listing_title', 'device')}. Ask buyer for their 6-digit code upon handover.",
                data={"listing_id": str(doc["listing_id"]), "type": "escrow_otp_ready"},
                notification_type="escrow"
            )
        except Exception as e:
            print(f"[escrow] notification warning: {e}")

    return {"otp": otp, "escrow": _public(doc, for_user_id=user["sub"])}


@buyer_router.post("/orders/{escrow_id}/verify-otp")
async def verify_handover_otp(escrow_id: str, body: VerifyOtpIn, user=Depends(get_current_user)):
    db = get_db()
    doc = await _get_escrow(db, escrow_id)
    if str(doc["seller_id"]) != user["sub"]:
        raise HTTPException(403, "Only the seller can record handover")
    if doc["status"] != "held" or doc.get("handover_at"):
        raise HTTPException(409, "Handover unavailable")
    otp = doc.get("delivery_otp")
    if not otp or body.otp.strip() != otp:
        raise HTTPException(400, "Invalid handover code")
    now = time.time()
    fields = {"handover_at": now, "updated_at": now}
    if doc.get("demo_payout"):
        fields["demo_payout.status"] = "awaiting_review"
    result = await db.escrows.update_one(
        {"_id": doc["_id"], "status": "held", "handover_at": None, "delivery_otp": otp},
        {"$set": fields, "$unset": {"delivery_otp": ""}})
    if not result.matched_count:
        raise HTTPException(409, "Order changed. Refresh and try again.")
    await _notify_chat(db, doc["listing_id"], doc["buyer_id"], doc["seller_id"],
                       "Handover recorded. Awaiting buyer review before the test payout.")
    return {"escrow": _public(await _get_escrow(db, escrow_id), for_user_id=user["sub"])}


class BuyerReview(BaseModel):
    rating: int = Field(ge=1, le=5, strict=True)
    comment: str = Field(default="", max_length=400)


@buyer_router.post("/orders/{escrow_id}/confirm-received")
async def confirm_received(escrow_id: str, body: BuyerReview, user=Depends(get_current_user)):
    db = get_db()
    doc = await _get_escrow(db, escrow_id)
    if str(doc["buyer_id"]) != user["sub"]:
        raise HTTPException(403, "Only the buyer can review this purchase")
    if doc["status"] != "held" or not doc.get("handover_at"):
        raise HTTPException(409, "Review requires a held payment and recorded handover")
    now = time.time()
    await transition(db, doc, "released", {
        "resolved_at": now, "reviewed_at": now, "rating": body.rating,
        "comment": body.comment.strip(), "released_via": "buyer_review"})
    await db.listings.update_one({"_id": doc["listing_id"]}, {"$set": {"status": "sold", "updated_at": now}})
    await db.escrow_transitions.insert_one({
        "escrow_id": doc["_id"], "from_status": "held", "to_status": "released",
        "action": "buyer_review", "actor_id": doc["buyer_id"], "actor_role": "buyer", "created_at": now})
    await _notify_chat(db, doc["listing_id"], doc["buyer_id"], doc["buyer_id"],
                       "Order complete. Buyer reviewed the item and confirmed receipt. No real money moved.")
    return {"escrow": _public(await _get_escrow(db, escrow_id), for_user_id=user["sub"])}


@buyer_router.post("/orders/{escrow_id}/dispute")
async def raise_dispute(escrow_id: str, body: DisputeIn, user=Depends(get_current_user)):
    """Buyer raises an inspection defect or dispute; freezes funds ('in_review')."""
    db = get_db()
    doc = await _get_escrow(db, escrow_id)

    if str(doc["buyer_id"]) != user["sub"] and str(doc["seller_id"]) != user["sub"]:
        raise HTTPException(status_code=403, detail={"code": "forbidden", "message": "Only participants can raise a dispute"})

    if doc["status"] != "held":
        raise HTTPException(status_code=409, detail={"code": "invalid_status", "message": f"Cannot dispute escrow in '{doc['status']}' state"})

    now = time.time()
    await transition(db, doc, "in_review", {
            "dispute_reason": body.reason,
            "dispute_details": body.details or "",
            "disputed_at": now,
            "updated_at": now,
        })
    await db.escrow_transitions.insert_one({
        "escrow_id": doc["_id"],
        "from_status": "held",
        "to_status": "in_review",
        "action": "review",
        "actor_id": ObjectId(user["sub"]),
        "actor_role": "buyer" if str(doc["buyer_id"]) == user["sub"] else "seller",
        "created_at": now,
    })

    notice = f"Dispute Opened: Order placed under review ('{body.reason}'). SafeResale Trust & Safety team has been alerted for arbitration."
    await _notify_chat(db, doc["listing_id"], doc["buyer_id"], ObjectId(user["sub"]), notice)

    try:
        from app.core.fcm import send_notification
        await send_notification(
            user_id=doc["seller_id"],
            title="Escrow Dispute Raised",
            body=f"Buyer opened a dispute: '{body.reason}'. SafeResale moderation team is reviewing.",
            data={"listing_id": str(doc["listing_id"]), "type": "escrow_dispute"},
            notification_type="escrow"
        )
    except Exception as e:
        print(f"[escrow] notification warning: {e}")

    doc["status"] = "in_review"
    doc["dispute_reason"] = body.reason
    doc["dispute_details"] = body.details or ""
    doc["disputed_at"] = now
    doc["updated_at"] = now
    return {"escrow": _public(doc, for_user_id=user["sub"])}


@buyer_router.get("/orders/my-orders")
async def my_orders(user=Depends(get_current_user)):
    """Returns all active and past escrow transactions for the current user (as buyer or seller)."""
    db = get_db()
    uid = ObjectId(user["sub"])
    await expire_checkouts(db, {"buyer_id": uid})
    docs = await db.escrows.find({"$or": [
        {"buyer_id": uid, "status": {"$ne": "expired"}},
        {"seller_id": uid, "status": {"$nin": ["pending", "expired"]}},
    ]}).sort("created_at", -1).to_list(100)

    items = []
    for d in docs:
        pub = _public(d, for_user_id=user["sub"])
        pub["user_role"] = "buyer" if str(d["buyer_id"]) == user["sub"] else "seller"
        listing = await db.listings.find_one({"_id": d["listing_id"]})
        if listing:
            pub["listing_title"] = listing.get("title", pub.get("listing_title", "Product"))
            photos = listing.get("photos", [])
            pub["thumbnail_url"] = photos[0].get("url") if photos else None
        items.append(pub)

    return {"items": items}


@buyer_router.get("/orders/by-listing/{listing_id}")
async def get_listing_escrow(listing_id: str, user=Depends(get_current_user)):
    """Checks if there is an active escrow order for this listing involving the caller."""
    db = get_db()
    try:
        lid = ObjectId(listing_id)
    except Exception:
        raise HTTPException(status_code=422, detail={"code": "bad_id", "message": "Invalid listing id"})

    uid = ObjectId(user["sub"])
    await expire_checkouts(db, {"listing_id": lid, "buyer_id": uid})
    doc = await db.escrows.find_one({
        "listing_id": lid,
        "$or": [{"buyer_id": uid}, {"seller_id": uid}],
        "status": {"$in": ["held", "in_review", "released"]},
    }, sort=[("created_at", -1)])
    if not doc:
        doc = await db.escrows.find_one({"listing_id": lid, "buyer_id": uid, "status": "pending"},
                                        sort=[("created_at", -1)])

    if not doc:
        return {"escrow": None}

    pub = _public(doc, for_user_id=user["sub"])
    pub["user_role"] = "buyer" if str(doc["buyer_id"]) == user["sub"] else "seller"
    return {"escrow": pub}
