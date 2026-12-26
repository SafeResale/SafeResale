from unittest.mock import AsyncMock, MagicMock

import pytest
from bson import ObjectId
from fastapi import HTTPException
from pymongo.errors import DuplicateKeyError

from app.api import auth, chat


@pytest.mark.asyncio
@pytest.mark.parametrize("conflict", ["legacy", "concurrent", "own"])
async def test_kyc_claim(monkeypatch, conflict):
    db = MagicMock()
    uid = ObjectId()
    monkeypatch.setattr(auth, "get_db", lambda: db)
    monkeypatch.setattr(auth, "audit_log", AsyncMock())
    db.users.create_index = AsyncMock()
    db.users.find_one = AsyncMock(return_value={"_id": ObjectId()} if conflict == "legacy" else None)
    db.users.update_one = AsyncMock(return_value=MagicMock(matched_count=1))
    if conflict == "concurrent":
        db.users.update_one.side_effect = DuplicateKeyError("already used")
    body = auth.KycIn(full_name="Test Seller", id_type="pan", id_number_hash="AB" * 32)
    call = auth.submit_kyc(body, MagicMock(), {"sub": str(uid)})
    if conflict == "own":
        assert (await call)["kyc_status"] == "approved"
        assert db.users.update_one.call_args.args[1]["$set"]["kyc_claim_v2"]
    else:
        with pytest.raises(HTTPException) as error:
            await call
        assert error.value.status_code == 409
        assert error.value.detail["code"] == "identity_already_registered"
        auth.audit_log.assert_not_awaited()
        if conflict == "legacy":
            db.users.update_one.assert_not_awaited()
    assert db.users.create_index.call_args.kwargs["unique"]
    assert db.users.find_one.call_args.args[0] == {"kyc_id_hash": "ab" * 32, "_id": {"$ne": uid}}


@pytest.mark.asyncio
async def test_agreement_closes_offers_but_not_chat(monkeypatch):
    db = MagicMock()
    seller, buyer, lid, tid, mid = [ObjectId() for _ in range(5)]
    thread = {"_id": tid, "seller_id": seller, "buyer_id": buyer, "listing_id": lid}
    db.escrows.find_one = AsyncMock(return_value=None)
    monkeypatch.setattr(chat, "get_db", lambda: db)
    monkeypatch.setattr(chat, "_ensure_indexes", AsyncMock())
    monkeypatch.setattr(chat, "available_to_buyers", AsyncMock(return_value=True))
    monkeypatch.setattr("app.core.rate_limit.check_rate_limit", AsyncMock())
    monkeypatch.setattr("app.core.fcm.send_notification", AsyncMock())
    db.listings.find_one = AsyncMock(return_value={"seller_id": seller})
    db.users.find_one = AsyncMock(return_value={"name": "Test"})
    db.chat_blocks.find_one = AsyncMock(return_value=None)
    db.chat_threads.find_one = AsyncMock(return_value=thread)
    db.chat_threads.find_one_and_update = AsyncMock(return_value=thread)
    def update(query, changes):
        thread.update(changes.get("$set", {}))
    db.chat_threads.update_one = AsyncMock(side_effect=update)
    db.chat_messages.find_one = AsyncMock(return_value={
        "_id": mid, "listing_id": lid, "thread_id": tid, "sender_id": buyer,
        "type": "offer", "offer_status": "pending", "offer_price": 8000})
    db.chat_messages.update_one = AsyncMock(return_value=MagicMock(matched_count=1))
    db.chat_messages.update_many = AsyncMock()
    db.chat_messages.insert_one = AsyncMock(return_value=MagicMock(inserted_id=ObjectId()))
    owner = {"sub": str(seller)}
    result = await chat.accept_offer(str(mid), MagicMock(), owner)
    assert result["accepted_offer_price"] == 8000 == thread["accepted_offer_price"]
    for call in (
        chat.send_message(str(lid), chat.SendIn(message="Another", offer_price=7000), MagicMock(), {"sub": str(buyer)}),
        chat.accept_offer(str(ObjectId()), MagicMock(), owner),
        chat.reject_offer(str(mid), MagicMock(), owner),
    ):
        with pytest.raises(HTTPException) as exc:
            await call
        assert exc.value.status_code == 409
    assert db.chat_messages.insert_one.await_count == 1
    await chat.send_message(str(lid), chat.SendIn(message="Hello"), MagicMock(), {"sub": str(buyer)})
    assert db.chat_messages.insert_one.await_count == 2
    assert thread["accepted_offer_price"] == 8000

@pytest.mark.asyncio
async def test_paid_thread_cannot_change_price():
    db = MagicMock()
    tid, lid, buyer = ObjectId(), ObjectId(), ObjectId()
    db.chat_threads.find_one_and_update = AsyncMock(return_value={"listing_id": lid, "buyer_id": buyer})
    db.chat_threads.update_one = AsyncMock()
    db.escrows.find_one = AsyncMock(return_value={"_id": ObjectId()})
    with pytest.raises(HTTPException) as error:
        async with chat._offer_change(db, tid):
            pytest.fail("Price changes must stop after payment")
    assert error.value.detail["code"] == "offer_payment_started"
    assert db.escrows.find_one.call_args.args[0] == {
        "listing_id": lid, "buyer_id": buyer, "status": {"$in": ["held", "in_review", "released"]}}
    db.chat_threads.update_one.assert_awaited_once()


@pytest.mark.asyncio
@pytest.mark.parametrize("sold", [True, False])
async def test_purchase_preserves_history_but_disables_messages_and_offers(monkeypatch, sold):
    db = MagicMock()
    seller, buyer, lid, tid, mid = [ObjectId() for _ in range(5)]
    thread = {"_id": tid, "listing_id": lid, "seller_id": seller, "buyer_id": buyer}
    monkeypatch.setattr(chat, "get_db", lambda: db)
    monkeypatch.setattr(chat, "_ensure_indexes", AsyncMock())
    monkeypatch.setattr("app.core.rate_limit.check_rate_limit", AsyncMock())
    db.listings.find_one = AsyncMock(return_value={"_id": lid, "title": "Test item", "seller_id": seller, "status": "sold" if sold else "published"})
    # Exercise a legacy sale and a release committed just before the listing status update.
    db.escrows.find_one = AsyncMock(return_value=None if sold else {"listing_id": lid})
    db.escrows.distinct = AsyncMock(return_value=[] if sold else [lid])
    db.chat_threads.find.return_value.sort.return_value.to_list = AsyncMock(return_value=[thread])
    db.chat_threads.find_one = AsyncMock(return_value=thread)
    db.chat_messages.find_one = AsyncMock(return_value={"thread_id": tid, "type": "offer", "offer_price": 900})
    db.users.find_one = AsyncMock(side_effect=lambda q: {
        "_id": q["_id"], "name": "Seller" if q["_id"] == seller else "Buyer"})
    db.chat_messages.count_documents = AsyncMock(return_value=1)
    history = [{"_id": mid, "listing_id": lid, "thread_id": tid, "sender_id": buyer, "message": "Original message"}]
    db.chat_messages.find.return_value.sort.return_value.skip.return_value.limit.return_value.to_list = AsyncMock(return_value=history)
    db.chat_messages.update_many = AsyncMock()
    db.chat_threads.update_one = AsyncMock()
    for uid in (seller, buyer):
        account = {"sub": str(uid)}
        expected_peer = "Seller" if uid == buyer else "Buyer"
        inbox = await chat.list_threads(None, account)
        assert inbox["threads"][0]["read_only"] is True
        assert inbox["threads"][0]["other_user"]["name"] == expected_peer
        result = await chat.get_messages(str(lid), MagicMock(query_params={}), page=1, page_size=20,
                                         with_user=None, buyer_id=None, user=account)
        assert result["read_only"] is True
        assert result["listing"]["title"] == "Test item"
        assert result["other_user"]["name"] == expected_peer
        assert result["messages"][0]["message"] == "Original message"
        with pytest.raises(HTTPException) as send_error:
            await chat.send_message(str(lid), chat.SendIn(message="test"), None, account)
        assert send_error.value.status_code == 410
    for action in (chat.accept_offer, chat.reject_offer):
        with pytest.raises(HTTPException) as offer_error:
            await action(str(mid), None, {"sub": str(seller)})
        assert offer_error.value.status_code == 410
    db.chat_messages.insert_one.assert_not_called()
