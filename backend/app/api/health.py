import asyncio
from app.services.vision_provider import get_provider
from fastapi import APIRouter
from app.core.db import ping_db
from app.core.config import settings

router = APIRouter()

@router.get("/health")
async def health():
    db_ok = await ping_db()
    try:
        provider = await asyncio.to_thread(get_provider)
        name = "stub" if provider.simulated() else "real"
        versions = getattr(provider, "model_versions", lambda: {})()
    except Exception:
        name, versions = "unavailable", {}
    return {
        "status": "ok" if db_ok and name != "unavailable" else "degraded",
        "db": "up" if db_ok else "down",
        "cache": settings.cache_driver,
        "storage": settings.storage_driver,
        "vision_provider": name,
        "vision_models": versions,
    }
