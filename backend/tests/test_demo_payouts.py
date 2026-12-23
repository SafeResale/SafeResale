import asyncio
from unittest.mock import AsyncMock, MagicMock
from app.core.listing_status import REQUIRED_ANGLES

import pytest
from bson import ObjectId
from fastapi import HTTPException
from motor.motor_asyncio import AsyncIOMotorClient

from app.api import escrow, payouts


def test_demo_sales(monkeypatch, mongo_port):
    async def run():
        client = AsyncIOMotorClient("127.0.0.1", mongo_port, serverSelectionTimeoutMS=15000)
        try:
            db = client.demo_sales
            monkeypatch.setattr(payouts, "get_db", lambda: db)
            monkeypatch.setattr(escrow, "get_db", lambda: db)
            uid, other, lid = ObjectId(), ObjectId(), ObjectId()
            seller, buyer = {"sub": str(uid)}, {"sub": str(other)}
            details = dict(holder="Demo Seller", bank="Demo Bank", account_type="Savings",
                           ifsc="TEST0001234", last4="0000", fingerprint="a"*64)
            bank = payouts.BankDetails(**details)
            with pytest.raises(HTTPException):
                await payouts.save_bank(bank, seller)
            await db.users.insert_many([{"_id": k, "kyc_status": "approved"} for k in (uid, other)])
            saved = await payouts.save_bank(bank, seller)
            assert "fingerprint" not in saved
            with pytest.raises(HTTPException):
                await payouts.save_bank(bank, buyer)
            await db.listings.insert_one({"_id": lid, "seller_id": uid, "status": "approved",
                                          "title": "Phone", "price": 100.25})
            await db.listing_images.insert_many([{"listing_id": lid, "angle": a} for a in REQUIRED_ANGLES])
            for version in (0, 1):
                with pytest.raises(HTTPException) as outdated:
                    await escrow.create_order(escrow.CreateEscrowIn(listing_id=str(lid), app_version_code=version), buyer)
                assert outdated.value.status_code == 426
            request = escrow.CreateEscrowIn(listing_id=str(lid), app_version_code=2)
            monkeypatch.setattr(escrow.settings, "razorpay_key_id", "disabled")
            with pytest.raises(HTTPException) as live:
                await escrow.create_order(request, buyer)
            assert live.value.status_code == 503
            monkeypatch.setattr(escrow.settings, "razorpay_key_id", "rzp_test_fixture")
            gateway = MagicMock()
            reply = MagicMock(status_code=200)
            reply.json.return_value = {"id": "order_test"}
            gateway.return_value.__aenter__.return_value.post = AsyncMock(return_value=reply)
            monkeypatch.setattr(escrow.httpx, "AsyncClient", gateway)
            first, retry = await asyncio.gather(escrow.create_order(request, buyer), escrow.create_order(request, buyer))
            assert first == retry
            assert await db.escrows.count_documents({"status": "pending"}) == 1
            assert not (await payouts.history(seller))["rows"]
            await db.escrows.update_one({"_id": ObjectId(first["escrow_id"])}, {"$set": {"created_at": 1}})
            created = await escrow.create_order(request, buyer)
            assert created != first
            assert await db.escrows.count_documents({"status": "expired"}) == 1
            assert await escrow.create_order(request, buyer) == created
            query = {"_id": ObjectId(created["escrow_id"])}
            doc = await db.escrows.find_one(query)
            assert "demo_payout" not in escrow._public(doc, for_user_id=str(other))
            assert (await payouts.history(seller))["total"] == 0
            details.update(last4="1234", fingerprint="b"*64, previous=saved["version"])
            await payouts.save_bank(payouts.BankDetails(**details), seller)
            with pytest.raises(HTTPException):
                await payouts.save_bank(payouts.BankDetails(**details), seller)
            await payouts.transition(db, doc, "held", {"paid_at": 1, "delivery_otp": "123456"})
            review = escrow.BuyerReview(rating=4, comment="Good")
            code = escrow.VerifyOtpIn(otp="123456")
            oid = created["escrow_id"]
            with pytest.raises(HTTPException):
                await escrow.confirm_received(oid, review, buyer)
            with pytest.raises(HTTPException):
                await escrow.verify_handover_otp(oid, code, buyer)
            await escrow.verify_handover_otp(oid, code, seller)
            held = await payouts.history(seller)
            assert held["held"] == 10025 and held["paid"] == 0
            assert held["rows"][0]["stage"] == "Awaiting buyer review"
            with pytest.raises(HTTPException):
                await escrow.verify_handover_otp(oid, code, seller)
            with pytest.raises(HTTPException):
                await escrow.confirm_received(oid, review, seller)
            doc = await db.escrows.find_one(query)
            with pytest.raises(HTTPException):
                await payouts.transition(db, doc, "released", {})
            await escrow.confirm_received(oid, review, buyer)
            with pytest.raises(HTTPException):
                await escrow.confirm_received(oid, review, buyer)
            totals = await payouts.history(seller)
            assert totals["paid"] == 10025 and totals["held"] == 0
            assert totals["account"]["last4"] == "1234"
            row = totals["rows"][0]
            assert row["last4"] == "0000" and row["rating"] == 4
            assert all(event["at"] for event in row["events"])
            assert not (await payouts.history(buyer))["rows"]
            doc["_id"] = ObjectId()
            await db.escrows.insert_one(doc)
            await payouts.transition(db, doc, "in_review", {})
            with pytest.raises(HTTPException):
                await escrow.confirm_received(str(doc["_id"]), review, buyer)
            disputed = await db.escrows.find_one({"_id": doc["_id"]})
            await payouts.transition(db, disputed, "refunded", {"resolved_at": 4})
            assert (await payouts.history(seller))["total"] == 10025
            await db.escrows.insert_many([
                dict(seller_id=uid, status="released", amount=5500, paid_at=1, resolved_at=2, released_via="otp_handover"),
                dict(seller_id=uid, status="released", amount=8000, paid_at=1, resolved_at=2),
                dict(seller_id=uid, status="pending", amount=5500, created_at=1),
            ])
            data = await payouts.history(seller, timeline_version=2)
            assert data["historical"] == 1350000 and data["paid"] == 10025
            assert data["completed"] == 1360025 and data["held"] == 0
            assert len(data["rows"]) == 4
            old = [row for row in data["rows"] if row["historical"]]
            assert len(old) == 2 and all(row["rating"] is None for row in old)
            for row in old:
                assert [e["label"] for e in row["events"]] == [
                    "Buyer paid", "Held by SafeResale", "Item handed over",
                    "Buyer reviewed item", "Test payout to seller"]
                assert row["events"][3]["detail"] == "Not required at the time"
                assert row["events"][4]["detail"] == "No payout record available"
                assert all(e["at"] is None for e in row["events"][3:])
            otp = next(row for row in old if row["gross"] == 550000)
            assert otp["events"][2] == {"label": "Item handed over", "at": 2, "detail": "Confirmed via OTP"}
            other_sale = next(row for row in old if row["gross"] == 800000)
            assert other_sale["events"][2]["at"] is None
            fallback = await payouts.history(seller)
            for row in fallback["rows"]:
                if row["historical"]:
                    assert all(e["at"] for e in row["events"])
                    assert "Buyer reviewed item" in row["note"] and "Test payout to seller" in row["note"]
        finally:
            client.close()

    asyncio.run(run())

def test_simulated_review_is_seller_only():
    doc = dict(_id=ObjectId(), status="released", paid_at=1, resolved_at=2, released_via="otp_handover",
               demo_payout=dict(status="successful", gross=550000, net=550000, updated=4,
                                simulated_review=dict(at=3, rating=5, comment="Demo review")))
    row = payouts.sale(doc)
    assert [event["at"] for event in row["events"]] == [1, 1, 2, 3, 4]
    assert row["rating"] == 5 and "Demo" in row["stage"]
    assert "demo_payout" not in escrow._public(doc)
    assert "rating" not in doc and "reviewed_at" not in doc
