from motor.motor_asyncio import AsyncIOMotorClient, AsyncIOMotorDatabase
from .config import settings

_client: AsyncIOMotorClient | None = None

def get_client() -> AsyncIOMotorClient:
    global _client
    if _client is None:
        _client = AsyncIOMotorClient(settings.mongo_url)
    return _client

def get_db() -> AsyncIOMotorDatabase:
    return get_client()[settings.db_name]

async def ping_db() -> bool:
    try:
        await get_client().admin.command("ping")
        return True
    except Exception:
        return False

async def ensure_kyc_index(users):
    """Reserve each submitted document once, leaving ordinary accounts unrestricted."""
    await users.create_index(
        [("kyc_id_type", 1), ("kyc_id_hash", 1)],
        name="unique_kyc_claim_v2",
        unique=True,
        partialFilterExpression={"kyc_claim_v2": True},
    )


async def ensure_indexes():
    """Ensure indexes for users including KYC fields."""
    try:
        db = get_db()
        await ensure_kyc_index(db.users)
        await db.users.create_index("kyc_status", background=True)
        await db.users.create_index("kyc_submitted_at", background=True, sparse=True)
    except Exception as e:
        print(f"[db] Warning: failed to ensure indexes: {type(e).__name__}")
