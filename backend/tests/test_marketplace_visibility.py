import asyncio
from unittest.mock import AsyncMock, MagicMock

import pytest
from bson import ObjectId
from fastapi import HTTPException

from app.api import listings


@pytest.fixture
def inventory(monkeypatch):
    db = MagicMock()
    monkeypatch.setattr(listings, "get_db", lambda: db)
    db.listings.aggregate.return_value.to_list = AsyncMock(return_value=[{"count": [], "items": []}])
    return db.listings


@pytest.mark.parametrize("role", ["seller", "buyer", "admin", "inspector"])
def test_marketplace_has_no_owner_or_role_exception(inventory, role):
    user = {"sub": str(ObjectId()), "role": role}
    asyncio.run(listings.list_listings(category="phone", user=user))
    query = {"category": "phone", "status": {"$in": ["approved", "published"]}}
    pipeline = inventory.aggregate.call_args.args[0]
    assert pipeline[0] == {"$match": query}
    assert {"$match": {"_complete": True}} in pipeline[:-1]
    assert "$facet" in pipeline[-1]


def test_literal_search_and_sort_before_paging(inventory):
    asyncio.run(listings.list_listings(search="a+", sort="price_low", user={}))
    pipeline = inventory.aggregate.call_args.args[0]
    query = pipeline[0]["$match"]
    assert query["$or"] == [{field: {"$regex": r"a\+", "$options": "i"}}
                            for field in ("title", "brand", "model")]
    assert pipeline[-1]["$facet"]["items"][0] == {"$sort": {"price": 1, "_id": -1}}


@pytest.mark.parametrize("status", ["blocked", "review", "deleted", "sold", "draft", None])
def test_unavailable_direct_link(inventory, status):
    inventory.find_one = AsyncMock(return_value={"status": status, "seller_id": ObjectId()})
    with pytest.raises(HTTPException) as exc:
        asyncio.run(listings.get_listing(str(ObjectId()), user={"sub": str(ObjectId())}))
    assert exc.value.status_code == 403


@pytest.mark.parametrize("status", ["approved", "published"])
def test_seller_cannot_self_approve(inventory, status):
    inventory.find_one = AsyncMock(return_value={"status": "blocked"})
    with pytest.raises(HTTPException) as exc:
        asyncio.run(listings.update_listing(str(ObjectId()), {"status": status}, None,
                                            user={"sub": str(ObjectId())}))
    assert exc.value.status_code == 400
    inventory.update_one.assert_not_called()


@pytest.mark.parametrize("fields", [
    {"latitude": 10}, {"longitude": 20}, {"latitude": 91, "longitude": 100},
    {"price": 0}, {"title": "  "},
])
def test_invalid_draft_returns_validation_error(fields):
    data = {"title": "Phone", "category": "mobile", "price": 100, **fields}
    with pytest.raises(HTTPException) as exc:
        asyncio.run(listings.create_draft(None, listings.DraftIn(**data), user={}))
    assert exc.value.status_code == 422


def test_text_only_meetup_has_no_default_pin():
    draft = listings.DraftIn(title="Phone", category="mobile", price=100, address="Central station")
    draft.validate()
    assert draft.latitude is None and draft.longitude is None


@pytest.mark.parametrize("status", ["blocked", "sold", "review", "deleted", "draft"])
def test_checkout_requires_active_listing(monkeypatch, status):
    from app.api import escrow
    db = MagicMock()
    db.listings.find_one = AsyncMock(return_value={"status": status})
    monkeypatch.setattr(escrow, "get_db", lambda: db)
    with pytest.raises(HTTPException) as exc:
        asyncio.run(escrow.create_order(escrow.CreateEscrowIn(listing_id=str(ObjectId()), app_version_code=2), user={}))
    assert exc.value.status_code == 409


@pytest.mark.parametrize("offer", [None, 90])
def test_no_new_chat_or_offer_for_blocked_item(monkeypatch, offer):
    from app.api import chat
    db = MagicMock()
    db.escrows.find_one = AsyncMock(return_value=None)
    db.listings.find_one = AsyncMock(return_value={"status": "blocked", "seller_id": ObjectId()})
    db.chat_blocks.find_one = AsyncMock(return_value=None)
    db.chat_threads.find_one = AsyncMock(return_value={"_id": ObjectId()} if offer else None)
    monkeypatch.setattr(chat, "get_db", lambda: db)
    monkeypatch.setattr(chat, "_ensure_indexes", AsyncMock())
    monkeypatch.setattr("app.core.rate_limit.check_rate_limit", AsyncMock())
    body = chat.SendIn(message="Available?", offer_price=offer)
    with pytest.raises(HTTPException) as exc:
        asyncio.run(chat.send_message(str(ObjectId()), body, None, user={"sub": str(ObjectId())}))
    assert exc.value.status_code == 409


def test_submit_checks_current_status_atomically(inventory):
    inventory.find_one = AsyncMock(return_value={"_id": ObjectId(), "status": "draft"})
    inventory.update_one = AsyncMock(return_value=MagicMock(matched_count=0))
    with pytest.raises(HTTPException) as exc:
        asyncio.run(listings.submit(str(ObjectId()), None, user={"sub": str(ObjectId())}))
    assert exc.value.status_code == 409
    assert inventory.update_one.call_args.args[0]["status"] == {"$in": ["draft", "capturing"]}


@pytest.mark.parametrize("last,expected", [("bottom", True), ("front_45", False), ("front", False)])
def test_legacy_approval_requires_all_six_faces(last, expected):
    db = MagicMock()
    db.listing_images.distinct = AsyncMock(return_value=["front", "back", "left", "right", "top", last])
    item = {"_id": ObjectId(), "status": "approved"}
    assert asyncio.run(listings.available_to_buyers(db, item)) is expected


def test_radius_filtered_before_count_and_paging(inventory):
    asyncio.run(listings.list_listings(near_lat=12.9, near_lng=77.5, radius_km=25, sort="nearest", user={}))
    pipeline = inventory.aggregate.call_args.args[0]
    assert {"$match": {"distance_km": {"$lte": 25}}} in pipeline[:-1]
    assert pipeline[-1]["$facet"]["items"][0] == {"$sort": {"distance_km": 1, "_id": -1}}
    assert {"$match": {"_complete": True}} in pipeline[:-1]


@pytest.mark.parametrize("args", [(None, 12, 5), (91, 10, 5), (0, 0, -1), (1, 2, None)])
def test_invalid_radius_fails_closed(args):
    with pytest.raises(HTTPException) as error:
        listings.nearby_stages(*args)
    assert error.value.status_code == 422


def test_seller_chat_uses_selected_buyer_only(monkeypatch):
    from app.api import chat
    db = MagicMock()
    db.escrows.find_one = AsyncMock(return_value=None)
    monkeypatch.setattr(chat, "get_db", lambda: db)
    monkeypatch.setattr(chat, "_ensure_indexes", AsyncMock())
    seller, lid, a, b = (ObjectId() for _ in range(4))
    threads = {uid: {"_id": ObjectId(), "buyer_id": uid, "seller_id": seller} for uid in (a, b)}
    db.chat_threads.find.return_value.sort.return_value.to_list = AsyncMock(return_value=list(threads.values()))
    db.chat_threads.find_one = AsyncMock(side_effect=lambda q: threads[q["buyer_id"]])
    db.chat_threads.update_one = AsyncMock()
    db.chat_messages.update_many = AsyncMock()
    db.chat_messages.count_documents = AsyncMock(return_value=0)
    db.chat_messages.find.return_value.sort.return_value.skip.return_value.limit.return_value.to_list = AsyncMock(return_value=[])
    db.users.find_one = db.listings.find_one = AsyncMock(return_value=None)
    def fetch(peer):
        return asyncio.run(chat.get_messages(str(lid), MagicMock(query_params={}), page=1, page_size=100,
                                              latest=True, with_user=peer, buyer_id=None, user={"sub": str(seller)}))
    with pytest.raises(HTTPException) as exc:
        fetch(None)
    assert exc.value.status_code == 409
    db.chat_messages.update_many.assert_not_awaited()
    for uid in (a, b):
        result = fetch(str(uid))
        assert result["thread_id"] == str(threads[uid]["_id"])
        assert db.chat_messages.find.call_args.args[0] == {"thread_id": threads[uid]["_id"]}
        assert db.chat_messages.update_many.call_args.args[0]["thread_id"] == threads[uid]["_id"]
