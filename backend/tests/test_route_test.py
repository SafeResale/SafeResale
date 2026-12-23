import asyncio
from unittest.mock import AsyncMock, MagicMock

import pytest
from bson import ObjectId
from fastapi import HTTPException
from motor.motor_asyncio import AsyncIOMotorClient

from app.api import escrow, payouts, route_test as route



def test_no_live_keys(monkeypatch):
    monkeypatch.setattr(route.settings, "razorpay_key_id", "rzp_live_not_a_key")
    with pytest.raises(route.RouteError, match="test_keys_required"):
        asyncio.run(route.call("GET", "v1/payments"))


def test_provider_denied(monkeypatch):
    monkeypatch.setattr(route.settings, "razorpay_key_id", "rzp_test_fixture")
    monkeypatch.setattr(route.settings, "razorpay_key_secret", "test")
    client = MagicMock()
    client.return_value.__aenter__.return_value.request = AsyncMock(return_value=MagicMock(status_code=403))
    monkeypatch.setattr(route.httpx, "AsyncClient", client)
    with pytest.raises(route.RouteError, match="access_denied"):
        asyncio.run(route.call("POST", "v2/accounts", {}))


@pytest.mark.parametrize("timeout", [True, False])
def test_route_flow(monkeypatch, mongo_port, timeout):
    async def run():
        client = AsyncIOMotorClient("127.0.0.1", mongo_port, serverSelectionTimeoutMS=15000)
        try:
            db = client["route" + str(timeout)]
            for module in (route, escrow, payouts):
                monkeypatch.setattr(module, "get_db", lambda: db)
            uid, other, lid = ObjectId(), ObjectId(), ObjectId()
            seller, buyer = {"sub": str(uid)}, {"sub": str(other)}
            await db.users.insert_one({"_id": uid, "kyc_status": "approved"})
            details = route.AccountRequest(ifsc="HDFC0000317", terms_accepted=True)
            with pytest.raises(HTTPException):
                await route.onboard(details, buyer)
            with pytest.raises(HTTPException):
                await route.onboard(route.AccountRequest(ifsc=details.ifsc, terms_accepted=False), seller)
            key, payload = route.fixture(uid, details.ifsc)
            bank = payload["settlement_accounts"][0]
            bank.update(active=True, verification_status="pending")
            product = dict(id="acc_prd_test", account_id="acc_fixture", product_name="route",
                           activation_status="activated", active_configuration={"settlement_accounts": [bank]})
            account = dict(id="acc_fixture", reference_id=payload["reference_id"], product_config=product)
            transfers = []
            posts = []

            async def provider(method, path, body=None, idem=None):
                if path == "v2/accounts":
                    assert idem == key and body["tnc_accepted"]
                    return account
                if path == "v2/accounts/acc_fixture/products/acc_prd_test":
                    return product
                if path == "v1/payments/pay_test":
                    return dict(id="pay_test", order_id="order_test", amount=10025,
                                status="captured", amount_refunded=0, currency="INR")
                if path == "v1/transfers/trf_test":
                    return transfers[0]
                assert path == "v1/payments/pay_test/transfers"
                if method == "POST":
                    req = body["transfers"][0]
                    posts.append(req)
                    assert req["amount"] == 10025 and req["account"] == account["id"]
                    transfers.append(dict(id="trf_test", source="pay_test", recipient="acc_fixture",
                                          amount=10025, status="processed", currency="INR",
                                          settlement_status="pending"))
                    if timeout:
                        raise route.RouteError("provider_unavailable")
                return {"items": transfers}

            monkeypatch.setattr(route, "call", provider)
            assert (await route.onboard(details, seller))["status"] == "pending_verification"
            assert await route.destination(db, uid) is None
            bank["verification_status"] = "verified"
            assert (await route.sync(seller))["account"]["status"] == "verified"
            destination = await route.destination(db, uid)
            snapshot = payouts.snapshot(destination, 100.25)
            snapshot.update(status="queued", updated=1)
            doc = {"_id": ObjectId(), "seller_id": uid, "buyer_id": other, "listing_id": lid,
                   "razorpay_order_id": "order_test", "route_payout": snapshot, "razorpay_payment_id": "pay_test", "status": "released"}
            await db.escrows.insert_one(doc)
            assert "route_payout" not in escrow._public(doc, for_user_id=str(other))
            await route.reconcile(db, doc)
            await route.sync(seller)
            assert (await payouts.route_history(seller))["paid"] == 0
            assert (await payouts.route_history(seller))["pending"] == 10025
            transfers[0]["settlement_status"] = "settled"
            await route.sync(seller)
            assert (await payouts.route_history(seller))["paid"] == 10025
            assert len(posts) == 1
            assert not (await payouts.route_history(buyer))["rows"]
        finally:
            client.close()

    asyncio.run(run())
