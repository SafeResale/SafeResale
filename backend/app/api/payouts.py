"""Simulated seller ledger. Never issues transfers."""
import time
from decimal import Decimal, ROUND_HALF_UP

from bson import ObjectId
from fastapi import APIRouter, Depends, HTTPException
from pymongo.errors import PyMongoError, DuplicateKeyError
from pydantic import BaseModel, ConfigDict, Field
from typing import Literal

from app.core.db import get_db
from app.api import route_test
from app.core.security import get_current_user

router = APIRouter(tags=["demo payouts"])
COMMISSION_BPS = 0


class BankDetails(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)
    holder: str = Field(min_length=2, max_length=100)
    bank: str = Field(min_length=2, max_length=100)
    account_type: Literal["Savings", "Current"]
    ifsc: str = Field(pattern=r"^[A-Z]{4}0[A-Z0-9]{6}$")
    last4: str = Field(pattern=r"^[0-9]{4}$")
    fingerprint: str = Field(pattern=r"^[a-f0-9]{64}$")
    previous: str | None = None


async def destination(db, seller_id):
    return await db.seller_banks.find_one({"_id": seller_id})


def masked(bank):
    if bank:
        return {k: bank[k] for k in ("holder", "bank", "account_type", "ifsc", "last4", "version")}


@router.post("/bank-accounts/test")
async def save_bank(body: BankDetails, user=Depends(get_current_user)):
    db = get_db()
    uid = ObjectId(user["sub"])
    if not await db.users.find_one({"_id": uid, "kyc_status": "approved"}):
        raise HTTPException(403, "Complete seller verification first")
    await db.seller_banks.create_index("fingerprint", unique=True)
    record = {**body.model_dump(exclude={"previous"}), "version": str(ObjectId()), "updated_at": time.time()}
    try:
        result = await db.seller_banks.update_one(
            {"_id": uid, "version": body.previous}, {"$set": record}, upsert=body.previous is None)
    except DuplicateKeyError:
        raise HTTPException(409, "Account already saved or changed. Refresh and try again.")
    if not result.matched_count and not result.upserted_id:
        raise HTTPException(409, "Bank details changed. Refresh and try again.")
    return masked(record)


def snapshot(bank, amount):
    gross = int((Decimal(str(amount)) * 100).quantize(Decimal("1"), rounding=ROUND_HALF_UP))
    fee = (gross * COMMISSION_BPS + 5000) // 10000
    return {"bank": bank["bank"], "last4": bank["last4"], "version": bank["version"],
            "gross": gross, "fee": fee, "net": gross - fee, "status": "awaiting_payment"}


def payout_fields(doc, status, now):
    # Embedded in the order so release and payout are a single atomic write.
    p = doc.get("demo_payout")
    if not p:
        return {}
    states = {"held": "awaiting_handover", "in_review": "on_hold", "refunded": "refunded",
              "released": "successful"}
    return {"demo_payout.status": states[status], "demo_payout.updated": now}


async def notify(db, seller_id, order_id, message):
    # Feed updates are best effort. Never repeat an order transition on a feed error.
    try:
        await db.notifications.insert_one({
            "user_id": seller_id, "title": "Demo payouts", "body": message,
            "type": "escrow", "data": {"order_id": str(order_id)}, "read": False,
            "created_at": time.time(),
        })
    except PyMongoError:
        import logging
        logging.getLogger(__name__).warning("Could not record demo payout notification")


async def transition(db, doc, status, fields):
    now = time.time()
    values = {**fields, "status": status, "updated_at": now, **payout_fields(doc, status, now)}
    if status == "released" and (doc["status"] != "held" or not doc.get("handover_at")
                                 or not fields.get("reviewed_at") or not fields.get("rating")):
        raise HTTPException(409, "Buyer review required after handover")
    result = await db.escrows.update_one({"_id": doc["_id"], "status": doc["status"]}, {"$set": values})
    if not result.matched_count:
        raise HTTPException(409, "Order changed. Refresh and try again.")
    if doc.get("demo_payout"):
        doc["demo_payout"]["status"] = values["demo_payout.status"]
        doc["demo_payout"]["updated"] = now
        if status in ("released", "refunded", "in_review"):
            label = values["demo_payout.status"].replace("_", " ")
            await notify(db, doc["seller_id"], doc["_id"],
                         f"{doc.get('listing_title') or 'Sale'} · Demo payout {label}. No money moved.")


CHECKOUT_TTL = 30 * 60


async def expire_checkouts(db, scope):
    """Retain expired attempts for audit and late payment reconciliation."""
    now = time.time()
    await db.escrows.update_many(
        {**scope, "status": "pending", "paid_at": None, "razorpay_payment_id": None,
         "created_at": {"$lte": now - CHECKOUT_TTL}},
        {"$set": {"status": "expired", "expired_at": now, "updated_at": now}})


def sale(doc, timeline_version=2):
    p = doc.get("demo_payout") or {}
    status = doc["status"]
    paid = status == "released" and p.get("status") == "successful"
    historical = (status == "released" and bool(doc.get("paid_at")) and not p
                  and not doc.get("route_payout") and not doc.get("reviewed_at"))
    note = None
    stage = {
        "pending": "Awaiting buyer payment",
        "held": "Awaiting buyer review" if doc.get("handover_at") else "In escrow · Awaiting handover",
        "in_review": "Disputed · Payout paused",
        "released": "Test payout complete" if paid else "Closed · Payout unconfirmed",
        "refunded": "Refunded to buyer",
    }.get(status, status)
    events = [("Buyer paid", doc.get("paid_at")), ("Held by SafeResale", doc.get("paid_at")),
              ("Item handed over", doc.get("handover_at")), ("Buyer reviewed item", doc.get("reviewed_at")),
              ("Test payout to seller", p.get("updated") if paid else None)]
    # Demo reviews live only in the seller simulator, never on the buyer's order.
    demo_review = p.get("simulated_review") if paid else None
    if demo_review:
        stage = "Test payout complete · Demo review"
        if doc.get("released_via") == "otp_handover":
            events[2] = ("Item handed over · OTP confirmed", doc.get("handover_at") or doc.get("resolved_at"))
        events[3] = ("Buyer reviewed item · Demo", demo_review["at"])
        note = "Simulated review and payout for a previous system sale."
    elif historical:
        stage = "Completed · Previous system"
        via_otp = doc.get("released_via") == "otp_handover"
        handover = doc.get("handover_at") or (doc.get("resolved_at") if via_otp else None)
        events[2] = ("Item handed over", handover)
        details = {
            "Item handed over": "Confirmed via OTP" if via_otp else (None if handover else "No handover record available"),
            "Buyer reviewed item": "Not required at the time",
            "Test payout to seller": "No payout record available",
        }
    elif status in ("refunded", "in_review") or (status == "released" and not paid):
        events = [(label, at) for label, at in events if at]
        events.append((stage, doc.get("resolved_at") or doc.get("updated_at")))
    timeline = [{"label": label, "at": at} for label, at in events]
    if historical:
        for event in timeline:
            event["detail"] = details.get(event["label"])
        if timeline_version < 2:
            # 1.1.0 displays every missing date as Pending. Render undated steps in its note area.
            if via_otp:
                timeline[2]["label"] = "Item handed over · Confirmed via OTP" if handover else "Item handed over"
            note = "\n\n".join(f"{e['label']}\n{e['detail']}" for e in timeline if not e["at"])
            timeline = [e for e in timeline if e["at"]]
    return {"order": str(doc["_id"]), "title": doc.get("listing_title") or "Sale",
            "gross": p.get("gross", round(doc.get("amount", 0) * 100)),
            "historical": historical, "note": note, "stage": stage, "bank": p.get("bank"), "last4": p.get("last4"),
            "rating": (demo_review or doc).get("rating"), "comment": (demo_review or doc).get("comment"),
            "events": timeline}


@router.get("/payouts/me")
async def history(user=Depends(get_current_user), timeline_version: int = 1):
    db = get_db()
    uid = ObjectId(user["sub"])
    profile = await db.users.find_one({"_id": uid}, {"kyc_status": 1})
    rows = []
    held = paid = completed = historical = 0
    await expire_checkouts(db, {"seller_id": uid})
    query = {"seller_id": uid, "status": {"$in": ["held", "in_review", "released", "refunded"]}}
    async for doc in db.escrows.find(query).sort("updated_at", -1):
        if doc["status"] == "refunded" and not doc.get("paid_at"):
            continue
        row = sale(doc, timeline_version)
        rows.append(row)
        if doc["status"] in ("held", "in_review"):
            held += row["gross"]
        elif doc["status"] == "released":
            successful = (doc.get("demo_payout") or {}).get("status") == "successful"
            if doc.get("paid_at") or successful:
                completed += row["gross"]
            if row["historical"]:
                historical += row["gross"]
            if successful:
                paid += doc["demo_payout"]["net"]
    return {"provider": "simulation", "account": masked(await destination(db, uid)),
            "eligible": (profile or {}).get("kyc_status") == "approved",
            "total": completed, "completed": completed, "historical": historical, "held": held, "paid": paid, "rows": rows}


async def route_history(user=Depends(get_current_user)):
    db = get_db()
    uid = ObjectId(user["sub"])
    bank = await db.route_test_accounts.find_one({"_id": uid})
    profile = await db.users.find_one({"_id": uid})
    paid = pending = 0
    rows = []
    cursor = db.escrows.find({"seller_id": uid, "route_payout": {"$exists": True},
                              "status": {"$ne": "pending"}}).sort("updated_at", -1)
    async for doc in cursor:
        p = doc["route_payout"]
        if p["status"] == "settled":
            paid += p["net"]
        elif p["status"] not in ("refunded", "reversed"):
            pending += p["net"]
        rows.append({"transfer_id": p.get("transfer_id"), "error": p.get("error"),
                     "settlement": p.get("settlement"), "order": str(doc["_id"]), "title": doc.get("listing_title") or "Sale",
                     **{k: p[k] for k in ("gross", "fee", "net", "bank", "last4", "status", "updated")}})
    return {"provider": "route_test", "account": route_test.public(bank), "holder": "SafeResale Test Seller",
            "eligible": (profile or {}).get("kyc_status") == "approved",
            "paid": paid, "pending": pending, "rows": rows}
