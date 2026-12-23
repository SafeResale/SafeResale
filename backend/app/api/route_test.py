"""Razorpay Route sandbox. Never submit user contact, identity or actual banking data."""
import asyncio
import re
import time
import uuid

import httpx
from bson import ObjectId
from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, ConfigDict, StrictBool
from pymongo.errors import DuplicateKeyError

from app.core.config import settings
from app.core.db import get_db
from app.core.security import get_current_user

router = APIRouter(prefix="/route-test", tags=["Razorpay Route test"])
BANKS = {"HDFC0000317": "HDFC Bank", "SBIN0000001": "State Bank of India"}


class AccountRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    ifsc: str
    terms_accepted: StrictBool


class RouteError(Exception):
    pass


async def call(method, path, body=None, key=None):
    if not settings.razorpay_key_id.startswith("rzp_test_") or not settings.razorpay_key_secret:
        raise RouteError("test_keys_required")
    headers = {"Idempotency-Key": key} if key else {}
    try:
        async with httpx.AsyncClient(base_url="https://api.razorpay.com/", timeout=12,
                                     auth=(settings.razorpay_key_id, settings.razorpay_key_secret)) as client:
            res = await client.request(method, path, json=body, headers=headers)
            if res.status_code in (401, 403):
                raise RouteError("access_denied")
            if res.status_code == 429:
                raise RouteError("rate_limited")
            if res.status_code >= 500:
                raise RouteError("provider_unavailable")
            if not res.is_success:
                raise RouteError("request_rejected")
            data = res.json()
            if not isinstance(data, dict):
                raise RouteError("invalid_response")
            return data
    except (httpx.HTTPError, ValueError) as exc:
        raise RouteError("provider_unavailable") from exc


def fixture(uid, ifsc):
    # Deterministic per seller for a stable idempotent retry. No profile data sent.
    ref = uuid.uuid5(uuid.NAMESPACE_URL, "saferesale/route-test/" + str(uid))
    name = "SafeResale Test Seller"
    bank = dict(account_number="9900" + f"{ref.int % 10**12:012d}", beneficiary_name=name,
                code_type="ifsc", code=ifsc, currency="INR", is_default=True)
    return str(ref), dict(type="route", tnc_accepted=True, reference_id=ref.hex[:20],
                           business_type="individual", legal_business_name=name,
                           email=f"sr{ref.hex[:16]}@example.com", phone="+919000090000",
                           settlement_accounts=[dict(method="bank_account", bank_account=bank)])


def status_for(product, record):
    activation = product.get("activation_status")
    if activation in ("needs_clarification", "rejected", "suspended"):
        return "needs_review"
    if product.get("product_name") != "route" or activation != "activated":
        return "pending_activation"
    config = product.get("active_configuration") or {}
    for entry in config.get("settlement_accounts") or []:
        bank = entry.get("bank_account") or {}
        if entry.get("method") != "bank_account" or not bank.get("is_default"):
            continue
        if entry.get("verification_status") in ("failed", "rejected"):
            return "needs_review"
        # Provider can mask all but the last two digits.
        if (entry.get("active") is True and entry.get("verification_status") == "verified"
                and bank.get("code") == record["ifsc"] and bank.get("currency") == "INR"
                and str(bank.get("account_number", "")).endswith(record["last4"][-2:])):
            return "verified"
    return "pending_verification"


def public(record):
    if record is None:
        return None
    return {k: record.get(k) for k in ("status", "bank", "ifsc", "last4", "updated", "error")}


async def refresh_bank(db, record):
    if not record or not record.get("account"):
        return record
    account, product = record["account"], record["product"]
    try:
        config = await call("GET", f"v2/accounts/{account}/products/{product}")
        if config.get("account_id") != account or config.get("id") != product:
            raise RouteError("invalid_response")
        values = {"status": status_for(config, record), "error": None}
    except RouteError as exc:
        values = {"status": "unavailable", "error": str(exc)}
    values["updated"] = time.time()
    await db.route_test_accounts.update_one({"_id": record["_id"], "account": account},
                                             {"$set": values})
    return {**record, **values}


@router.post("/account")
async def onboard(body: AccountRequest, user=Depends(get_current_user)):
    uid = ObjectId(user["sub"])
    db = get_db()
    if not body.terms_accepted or body.ifsc not in BANKS:
        raise HTTPException(422, "Select a test bank and accept the Route terms")
    if not await db.users.find_one({"_id": uid, "kyc_status": "approved"}, {"_id": 1}):
        raise HTTPException(403, "Complete your seller check first")
    key, payload = fixture(uid, body.ifsc)
    now = time.time()
    record = {"_id": uid, "bank": BANKS[body.ifsc], "ifsc": body.ifsc,
              "last4": payload["settlement_accounts"][0]["bank_account"]["account_number"][-4:],
              "terms_accepted_at": now, "status": "submitting", "updated": now}
    await db.route_test_accounts.create_index("account", unique=True, sparse=True)
    try:
        await db.route_test_accounts.insert_one(record)
    except DuplicateKeyError:
        existing = await db.route_test_accounts.find_one({"_id": uid})
        if existing["ifsc"] != body.ifsc:
            raise HTTPException(409, "Use the original test bank for retries")
        if existing.get("account"):
            return public(existing)
        if existing["updated"] > now - 30:
            raise HTTPException(429, "Wait 30 seconds before retrying")
        lock = await db.route_test_accounts.update_one(
            {"_id": uid, "updated": existing["updated"], "account": {"$exists": False}},
            {"$set": {"updated": now, "status": "submitting"}})
        if not lock.matched_count:
            raise HTTPException(409, "Request already in progress")
    try:
        result = await call("POST", "v2/accounts", payload, key)
        product = result.get("product_config") or {}
        if (result.get("reference_id") != payload["reference_id"]
                or not re.fullmatch(r"acc_[A-Za-z0-9]+", result.get("id") or "")
                or not re.fullmatch(r"acc_prd_[A-Za-z0-9]+", product.get("id") or "")):
            raise RouteError("invalid_response")
        values = {"account": result["id"], "product": product["id"],
                  "status": status_for(product, record), "error": None}
    except RouteError as exc:
        values = {"status": "not_linked", "error": str(exc)}
    values["updated"] = time.time()
    await db.route_test_accounts.update_one({"_id": uid}, {"$set": values})
    return public({**record, **values})


async def destination(db, uid):
    record = await db.route_test_accounts.find_one({"_id": ObjectId(uid), "status": "verified"})
    if record and record.get("account"):
        return {**record, "version": record["account"], "provider": "route_test"}
    return None


def transfer_values(item, doc):
    p = doc["route_payout"]
    if (item.get("recipient") != p["version"] or item.get("source") != doc["razorpay_payment_id"]
            or item.get("amount") != p["net"] or item.get("currency") != "INR"
            or not re.fullmatch(r"trf_[a-zA-Z0-9]+", item.get("id") or "")
            or p.get("transfer_id", item["id"]) != item["id"]):
        raise RouteError("transfer_mismatch")
    status = item.get("status")
    if item.get("amount_reversed") or status in ("reversed", "partially_reversed"):
        state = "reversed"
    elif status == "failed":
        state = "failed"
    elif status == "processed" and item.get("settlement_status") == "settled":
        state = "settled"
    elif status == "processed":
        state = "processed"
    else:
        state = "processing"
    return {"status": state, "transfer_id": item["id"],
            "settlement": item.get("settlement_status"), "error": None}


async def reconcile(db, doc):
    """Only one worker can POST. After an ambiguous result all retries are reads."""
    if doc.get("status") != "released" or "route_payout" not in doc:
        return
    p = doc["route_payout"]
    pid = doc.get("razorpay_payment_id", "")
    if not re.fullmatch(r"pay_[a-zA-Z0-9]+", pid):
        return
    query = {"_id": doc["_id"], "status": "released", "route_payout.updated": p["updated"]}
    path = f"v1/payments/{pid}"
    try:
        if p["status"] == "queued":
            payment = await call("GET", path)
            if (payment.get("id") != pid or payment.get("order_id") != doc["razorpay_order_id"]
                    or payment.get("currency") != "INR" or payment.get("amount") != p["gross"]
                    or payment.get("amount_refunded", 0) != 0 or payment.get("status") != "captured"):
                raise RouteError("capture_unconfirmed")
            account = await db.route_test_accounts.find_one({"_id": doc["seller_id"], "account": p["version"]})
            if not account or (await refresh_bank(db, account))["status"] != "verified":
                raise RouteError("bank_unverified")
        if p.get("transfer_id"):
            item = await call("GET", "v1/transfers/" + p["transfer_id"])
        else:
            result = await call("GET", path + "/transfers")
            items = result.get("items")
            if not isinstance(items, list) or len(items) > 1:
                raise RouteError("transfer_mismatch")
            if items:
                item = items[0]
            elif p["status"] == "queued":
                stamp = time.time()
                lock = await db.escrows.update_one({**query, "route_payout.status": "queued"},
                    {"$set": {"route_payout.status": "reconciling", "route_payout.updated": stamp}})
                if not lock.matched_count:
                    return
                query["route_payout.updated"] = stamp
                transfer = {"account": p["version"], "amount": p["net"], "currency": "INR",
                            "on_hold": False, "notes": {"escrow": str(doc["_id"])}}
                result = await call("POST", path + "/transfers", {"transfers": [transfer]})
                if not result.get("items"):
                    raise RouteError("transfer_unconfirmed")
                item = result["items"][0]
            else:
                return
        values = transfer_values(item, doc)
    except RouteError as exc:
        values = {"error": str(exc)}
    values["updated"] = time.time()
    await db.escrows.update_one(query, {"$set": {"route_payout." + k: v for k, v in values.items()}})


@router.post("/sync")
async def sync(user=Depends(get_current_user)):
    db = get_db()
    uid = ObjectId(user["sub"])
    record = await db.route_test_accounts.find_one({"_id": uid})
    updated = await refresh_bank(db, record)
    docs = await db.escrows.find({"seller_id": uid, "status": "released",
        "route_payout.status": {"$in": ["queued", "reconciling", "processing", "processed"]}}
        ).sort("route_payout.updated", 1).limit(3).to_list(3)
    await asyncio.gather(*(reconcile(db, doc) for doc in docs))
    return {"account": public(updated)}
