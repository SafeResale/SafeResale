import asyncio

import pytest
from bson import ObjectId
from fastapi import HTTPException, Request
from motor.motor_asyncio import AsyncIOMotorClient

from app.api import auth
from app.core import audit

@pytest.mark.parametrize("kind", ["aadhaar", "pan", "voter_id", "driving_licence", "passport"])
def test_kyc_ownership(monkeypatch, mongo_port, kind):
    async def run():
        client = AsyncIOMotorClient("127.0.0.1", mongo_port, serverSelectionTimeoutMS=15000)
        try:
            db = client["kyc_test_" + kind]
            monkeypatch.setattr(auth, "get_db", lambda: db)
            monkeypatch.setattr(audit, "get_db", lambda: db)
            ids = [ObjectId() for _ in range(3)]
            await db.users.insert_many([{"_id": uid} for uid in ids])

            async def claim(uid, digest):
                body = auth.KycIn(full_name="Test Seller", id_type=kind, id_number_hash=digest)
                try:
                    result = await auth.submit_kyc(body, Request({"type": "http", "headers": []}), {"sub": str(uid)})
                    assert result["kyc_status"] == "approved"
                    return 200
                except HTTPException as exc:
                    return exc.status_code

            # A legacy duplicate must block approval without changing either owner.
            await db.users.update_many({"_id": {"$in": ids[:2]}},
                                       {"$set": {"kyc_id_type": kind, "kyc_id_hash": "d" * 64}})
            assert await claim(ids[2], "d" * 64) == 409
            assert await claim(ids[2], "e" * 64) == 200
            assert await db.users.count_documents({"kyc_id_hash": "d" * 64}) == 2
            await db.users.update_many({"_id": {"$in": ids[:2]}}, {"$unset": {"kyc_id_type": "", "kyc_id_hash": ""}})
            results = await asyncio.gather(claim(ids[0], "a" * 64), claim(ids[1], "A" * 64))
            assert sorted(results) == [200, 409]
            owner, other = ids[results.index(200)], ids[results.index(409)]
            assert await db.users.count_documents({"verified": True}) == 2
            assert await claim(owner, "a" * 64) == 200
            assert await claim(owner, "b" * 64) == 403
            assert await claim(other, "a" * 64) == 409
            assert await claim(other, "b" * 64) == 200
        finally:
            client.close()

    asyncio.run(run())
