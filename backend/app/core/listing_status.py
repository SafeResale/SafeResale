"""Listing states visible to marketplace buyers."""

PUBLIC_STATUSES = ("approved", "published")

REQUIRED_ANGLES = frozenset(("front", "back", "left", "right", "top", "bottom"))


def photo_coverage_stages():
    """Check distinct required faces before paging, including legacy approvals."""
    return [
        {"$lookup": {"from": "listing_images", "localField": "_id",
                     "foreignField": "listing_id", "as": "_photos"}},
        {"$set": {"_complete": {"$setIsSubset": [sorted(REQUIRED_ANGLES), "$_photos.angle"]}}},
        {"$project": {"_photos": 0}},
    ]


async def available_to_buyers(db, listing):
    if listing.get("status") not in PUBLIC_STATUSES:
        return False
    angles = await db.listing_images.distinct("angle", {"listing_id": listing["_id"]})
    return REQUIRED_ANGLES.issubset(angles)
