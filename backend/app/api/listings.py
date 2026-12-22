import re
import math
from typing import Annotated
from fastapi import Header
import secrets
from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel
from bson import ObjectId
from app.core.listing_status import PUBLIC_STATUSES, available_to_buyers, photo_coverage_stages
from app.core.db import get_db
from app.core.security import get_current_user
from app.core.audit import log as audit_log
from app.core.config import settings
from app.core.catalog import fields_for, SCHEMAS, LEGACY_SLUGS

router = APIRouter(prefix="/listings", tags=["listings"])

def _clean_doc(doc):
    if isinstance(doc, dict):
        return {k: _clean_doc(v) for k, v in doc.items()}
    elif isinstance(doc, list):
        return [_clean_doc(v) for v in doc]
    elif isinstance(doc, ObjectId):
        return str(doc)
    return doc



def _trust_score(doc) -> float | None:
    """The number the trust badge classifies (backend = source of truth).

    The Risk Score pipeline is independent and untouched (still computed and
    returned by `risk.adjusted_score`, where HIGHER = MORE RISK). The trust
    badge is a separate layer that GENERATES a quality score from the product
    data so HIGHER = MORE TRUSTWORTHY (a low-risk product must not show a low
    trust score). Priority: moderated technician score (once approved to show)
    -> inverted risk (100 - adjusted) -> diagnostic quality score.
    """
    fit = doc.get("is_fit_to_show")
    if fit is False:
        return None  # withheld: the listing must not display a badge
    score = doc.get("submission_score") if fit is True else None
    if score is None:
        risk = doc.get("risk")
        if isinstance(risk, dict) and risk.get("adjusted_score") is not None:
            try:
                score = max(0.0, min(100.0, 100.0 - float(risk["adjusted_score"])))
            except (TypeError, ValueError):
                score = None
    if score is None:
        score = doc.get("diagnostic_score")
    if score is None:
        rc_ver = doc.get("rc_verification")
        if isinstance(rc_ver, dict):
            ai_an = rc_ver.get("ai_analysis")
            if isinstance(ai_an, dict) and ai_an.get("trust_score") is not None:
                score = ai_an.get("trust_score")
    if score is None:
        return None
    try:
        return float(score)
    except (TypeError, ValueError):
        return None


def trust_band(score: float | None) -> str | None:
    """Trust Badge classification (separate from Risk Score semantics):
    1-30 Poor, 31-70 Moderate, 71-100 Good. Boundaries: 30 -> Poor,
    31 / 70 -> Moderate, 71 / 100 -> Good. Higher number = better trust.
    """
    if score is None:
        return None
    if score <= 30:
        return "poor"
    if score <= 70:
        return "moderate"
    return "good"


def _trust_rating(doc) -> dict:
    """Server-computed trust verdict the app renders verbatim."""
    score = _trust_score(doc)
    band = trust_band(score)
    label = {"good": "Good", "moderate": "Moderate", "poor": "Poor"}.get(band)
    return {"score": round(score) if score is not None else None, "band": band, "label": label}


class DraftIn(BaseModel):
    category: str
    title: str
    price: float
    brand: str | None = None
    model: str | None = None
    storage: str | None = None
    battery_health: str | None = None
    odometer: int | None = None
    condition: str | None = None  # seller-declared, never AI-written (R-LIST-04)
    registration_no: str | None = None
    notes: str | None = None
    latitude: float | None = None
    longitude: float | None = None
    address: str | None = None

    def validate(self):
        if not self.title.strip():
            raise ValueError("Enter a listing title")
        if (self.latitude is None) != (self.longitude is None):
            raise ValueError("Provide both coordinates or neither")
        if not 0 < self.price <= 499_999:
            raise ValueError("Price must be >0 and ≤ ₹4,99,999")
        if (self.latitude is not None and not (-90 <= self.latitude <= 90)) or \
           (self.longitude is not None and not (-180 <= self.longitude <= 180)):
            raise ValueError("latitude/longitude out of range")
        if "battery_health" in fields_for(self.category) and self.battery_health and self.battery_health not in ("good","moderate","poor","unknown"):
            raise ValueError("battery_health must be good|moderate|poor|unknown")
        if self.category in {"car", "bike", *LEGACY_SLUGS} and self.odometer is not None and (self.odometer < 0 or self.odometer > 2_000_000):
            raise ValueError("odometer out of range")
        if self.registration_no and not __import__("re").fullmatch(r"[A-Z]{2}[0-9]{1,2}[A-Z]{1,3}[0-9]{1,4}", self.registration_no.upper().replace(" ","")):
            # allow demo format KA03HY9449 etc., but don't block on format
            pass

def _mask_reg(reg: str | None) -> str | None:
    if not reg: return reg
    r = reg.upper().replace(" ","")
    if len(r) < 6: return "****"
    return r[:4] + "****" + r[-4:]

def _demo_compliance(category: str, reg: str | None) -> dict | None:
    if category not in {"car","bike","vehicle"}:
        return None
    if category == "bike":
        r = reg or "KA03HY9449"
        return {"registration_no": r, "rc_status":"Active","insurance":{"provider":"ICICI Lombard","valid_till":"2025-11-30","type":"Comprehensive"},"puc":{"valid_till":"2025-12-15","status":"Valid"},"challan":{"pending_amount":6000,"count":2,"details":"Signal jump + No helmet","message":"Fine around ₹6,000 pending — Please clear challan before buying."},"demo": True}
    r = reg or "KA03AB1234"
    return {"registration_no": r, "rc_status":"Active","insurance":{"provider":"Bajaj Allianz","valid_till":"2025-10-20","type":"Comprehensive"},"puc":{"valid_till":"2025-09-30","status":"Valid"},"challan":{"pending_amount":6000,"count":3,"details":"Over-speed + Seatbelt + Parking","message":"Fine around ₹6,000 pending — Clear before transfer."},"fastag":"Active","demo": True}

class VehicleRcLookupIn(BaseModel):
    registration_no: str
    category: str | None = None
    brand: str | None = None
    model: str | None = None
    listing_id: str | None = None


@router.post("/vehicle-rc-lookup")
async def vehicle_rc_lookup(body: VehicleRcLookupIn, request: Request, user=Depends(get_current_user)):
    from app.services.rc_verification import fetch_vehicle_rc, analyze_vehicle_with_ai, enrich_with_gemini
    reg = body.registration_no.strip()
    fetch_res = await fetch_vehicle_rc(reg)
    if not fetch_res.get("found"):
        return {
            "status": "not_found",
            "found": False,
            "registration_no": reg,
            "message": fetch_res.get("message", f"No record found for plate {reg}"),
            "rc_data": None,
            "ai_analysis": None,
        }

    rc_data = fetch_res["data"]
    declared_info = {
        "category": body.category,
        "brand": body.brand,
        "model": body.model,
    }
    ai_analysis = analyze_vehicle_with_ai(rc_data, declared_info)
    ai_analysis = await enrich_with_gemini(ai_analysis, rc_data)

    if body.listing_id:
        try:
            db = get_db()
            oid = ObjectId(body.listing_id)
            listing_doc = await db.listings.find_one({"_id": oid})
            if listing_doc:
                rc_ver_doc = {
                    "status": "verified",
                    "registration_number": reg,
                    "rc_data": rc_data,
                    "ai_analysis": ai_analysis,
                    "updated_at": __import__("time").time(),
                }
                compliance_doc = {
                    "registration_no": reg,
                    "rc_status": "Active",
                    "owner": ai_analysis.get("owner_serial"),
                    "maker": rc_data.get("vehicle", {}).get("maker"),
                    "model": rc_data.get("vehicle", {}).get("model"),
                    "rto": rc_data.get("registration", {}).get("rto"),
                    "insurance": {
                        "provider": rc_data.get("insurance", {}).get("company") or "Active",
                        "valid_till": ai_analysis.get("insurance_upto"),
                        "policy_no": rc_data.get("insurance", {}).get("policy_number"),
                        "type": "Comprehensive",
                    },
                    "fitness": {
                        "valid_till": ai_analysis.get("fitness_upto"),
                        "status": "Valid" if ai_analysis.get("fitness_valid") else "Expired",
                    },
                    "puc": {"valid_till": "2026-12-15", "status": "Valid"},
                    "tax": {"valid_till": ai_analysis.get("tax_upto")},
                    "ai_summary": ai_analysis.get("overall_summary"),
                    "trust_score": ai_analysis.get("trust_score"),
                    "risk_level": ai_analysis.get("risk_level"),
                    "demo": False,
                }
                await db.listings.update_one(
                    {"_id": oid},
                    {"$set": {
                        "registration_no": reg,
                        "rc_verification": rc_ver_doc,
                        "compliance": compliance_doc,
                        "updated_at": __import__("time").time(),
                    }}
                )
        except Exception:
            pass

    return {
        "status": "success",
        "found": True,
        "registration_no": reg,
        "rc_data": rc_data,
        "ai_analysis": ai_analysis,
    }


@router.post("/create-draft", status_code=201)
async def create_draft(request: Request, body: DraftIn, user=Depends(get_current_user)):
    try:
        body.validate()
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    from app.core.rate_limit import check_rate_limit
    await check_rate_limit(request, "general", key=user["sub"])
    db = get_db()
    doc = body.model_dump()
    seller_condition = doc.pop("condition", None)
    doc.update({
        "seller_id": ObjectId(user["sub"]),
        "status": "draft",
        "seller_condition": seller_condition,
        "submission_token": secrets.token_urlsafe(32),
        "submission_url": f"{settings.public_base_url}/submit/",
        "is_fit_to_show": None,
        "created_at": __import__("time").time(),
        "updated_at": __import__("time").time(),
    })
    # Parivahan RC verification and AI analysis for vehicle categories
    if doc.get("category") in {"car", "bike", "vehicle"}:
        reg = (doc.get("registration_no") or "").strip()
        if reg:
            # Run real RC lookup if registration number is present
            try:
                from app.services.rc_verification import fetch_vehicle_rc, analyze_vehicle_with_ai, enrich_with_gemini
                fetch_res = await fetch_vehicle_rc(reg)
                if fetch_res.get("found"):
                    rc_d = fetch_res["data"]
                    ai_an = analyze_vehicle_with_ai(rc_d, {"category": doc["category"], "brand": doc.get("brand"), "model": doc.get("model")})
                    ai_an = await enrich_with_gemini(ai_an, rc_d)
                    doc["rc_verification"] = {
                        "status": "verified",
                        "registration_number": reg,
                        "rc_data": rc_d,
                        "ai_analysis": ai_an,
                        "updated_at": __import__("time").time(),
                    }
                    doc["compliance"] = {
                        "registration_no": reg,
                        "rc_status": "Active",
                        "owner": ai_an.get("owner_serial"),
                        "maker": rc_d.get("vehicle", {}).get("maker"),
                        "model": rc_d.get("vehicle", {}).get("model"),
                        "rto": rc_d.get("registration", {}).get("rto"),
                        "insurance": {
                            "provider": rc_d.get("insurance", {}).get("company") or "Active",
                            "valid_till": ai_an.get("insurance_upto"),
                            "policy_no": rc_d.get("insurance", {}).get("policy_number"),
                            "type": "Comprehensive",
                        },
                        "fitness": {
                            "valid_till": ai_an.get("fitness_upto"),
                            "status": "Valid" if ai_an.get("fitness_valid") else "Expired",
                        },
                        "puc": {"valid_till": "2026-12-15", "status": "Valid"},
                        "tax": {"valid_till": ai_an.get("tax_upto")},
                        "ai_summary": ai_an.get("overall_summary"),
                        "trust_score": ai_an.get("trust_score"),
                        "risk_level": ai_an.get("risk_level"),
                        "demo": False,
                    }
                else:
                    demo = _demo_compliance(doc["category"], reg)
                    if demo:
                        doc["compliance"] = demo
            except Exception:
                demo = _demo_compliance(doc["category"], reg)
                if demo:
                    doc["compliance"] = demo

    doc["submission_url"] += doc["submission_token"]
    res = await db.listings.insert_one(doc)
    try:
        key = f"{doc.get('category','')}:{doc.get('brand','')}:{doc.get('model','')}".lower()
        if doc.get("price"):
            existing = await db.price_stats.find_one({"key": key})
            if existing:
                prices = [p["price"] async for p in db.listings.find({"category": doc.get("category"), "brand": doc.get("brand"), "model": doc.get("model")}, {"price": 1})]
                prices = sorted([float(p["price"]) for p in prices if p.get("price")])
                median = prices[len(prices)//2] if prices else float(doc["price"])
                await db.price_stats.update_one({"key": key}, {"$set": {"median_price": median, "count": len(prices), "updated_at": __import__("time").time()}})
            else:
                await db.price_stats.insert_one({"key": key, "median_price": float(doc["price"]), "count": 1, "updated_at": __import__("time").time()})
    except Exception:
        pass
    await audit_log(actor_id=ObjectId(user["sub"]), actor_role=user.get("role"), action="listing.create", target_type="listing", target_id=res.inserted_id, detail={"category": doc.get("category")}, ip=request.client.host if request.client else None, request_id=request.headers.get("X-Request-ID"))
    doc["_id"] = str(res.inserted_id)
    doc["seller_id"] = str(doc["seller_id"])
    seller_user = await db.users.find_one({"_id": ObjectId(doc["seller_id"])}) if doc.get("seller_id") else None
    if seller_user:
        doc["seller_name"] = seller_user.get("name") or seller_user.get("full_name") or "Seller"
    doc["trust"] = _trust_rating(doc)
    return {"listing": _clean_doc(doc)}

@router.get("/categories")
async def categories():
    return [{"category": slug, "schema": fields} for slug, fields in SCHEMAS.items()]

@router.get("/my")
async def my_listings(user=Depends(get_current_user)):
    """Current user's own listings (any status), newest first."""
    db = get_db()
    items = await db.listings.aggregate([
        {"$match": {"seller_id": ObjectId(user["sub"]), "status": {"$ne": "deleted"}}},
        {"$sort": {"created_at": -1}}, {"$limit": 100},
        *photo_coverage_stages(),
    ]).to_list(100)
    for it in items:
        if not it.pop("_complete") and it.get("status") in PUBLIC_STATUSES:
            it["status"] = "capturing"
        it["_id"] = str(it["_id"])
        it["seller_id"] = str(it["seller_id"])
        it["trust"] = _trust_rating(it)
    return {"items": [_clean_doc(it) for it in items], "total": len(items), "page": 1, "page_size": 100}

@router.get("/{listing_id}")
async def get_listing(listing_id: str, user=Depends(get_current_user)):
    db = get_db()
    doc = await db.listings.find_one({"_id": ObjectId(listing_id)})
    if not doc:
        raise HTTPException(status_code=404, detail={"code":"not_found","message":"Listing not found"})
    # Owner/admin/inspector can see anything; other users cannot see
    # draft/blocked/rejected listings.
    if (str(doc.get("seller_id")) != user["sub"] and user.get("role") not in ("admin", "inspector")
            and not await available_to_buyers(db, doc)):
        raise HTTPException(status_code=403, detail={"code":"forbidden","message":"Not authorized"})
    doc["_id"] = str(doc["_id"])
    doc["seller_id"] = str(doc["seller_id"])
    seller_user = await db.users.find_one({"_id": ObjectId(doc["seller_id"])}) if doc.get("seller_id") else None
    if seller_user:
        doc["seller_name"] = seller_user.get("name") or seller_user.get("full_name") or "Seller"
    doc["trust"] = _trust_rating(doc)
    from app.services.ml_report import models_report
    from app.services.ai_reconciliation import reconcile_assessment
    doc["ml_models"] = await models_report(listing_id)
    try:
        diag = await db.diagnostics.find_one({"listing_id": ObjectId(listing_id)}, sort=[("created_at", -1)])
        cond = await db.condition_predictions.find_one({"listing_id": ObjectId(listing_id)}, sort=[("created_at", -1)])
        images = await db.listing_images.find({"listing_id": ObjectId(listing_id)}).to_list(100)
        dets = await db.detections.find({"listing_id": ObjectId(listing_id)}).to_list(100)
        auths = await db.authenticity.find({"listing_id": ObjectId(listing_id)}).to_list(100)
        risk = await db.risk_scores.find_one({"listing_id": ObjectId(listing_id)}, sort=[("created_at", -1)])
        from app.services.decision import decide_with_stops
        flat_dets = []
        for d in dets:
            if "class" in d:
                flat_dets.append(d)
            else:
                flat_dets.extend(d.get("detections", []))
        synth = decide_with_stops(risk or {}, doc, images, flat_dets, diagnostic=diag)
        if synth.get("review_reasons"):
            doc["review_reasons"] = synth["review_reasons"]
            doc["actionable_tips"] = synth.get("actionable_tips", [])
        doc["assessment"] = reconcile_assessment(
            listing=doc,
            images=images,
            detections=dets,
            condition=cond,
            authenticity=auths,
            diagnostic=diag,
        )
    except Exception:
        doc["assessment"] = None
    return {"listing": _clean_doc(doc)}

def nearby_stages(lat, lng, radius):
    """Great-circle distance in km, before photo lookup, count and pagination."""
    if lat is None and lng is None and radius is None:
        return []
    if (lat is None or lng is None or radius is None or not -90 <= lat <= 90
            or not -180 <= lng <= 180 or not 1 <= radius <= 500):
        raise HTTPException(status_code=422, detail="Select a valid center and radius")
    # Clamp the cosine to avoid acos domain errors at coincident points.
    radians = {"$degreesToRadians": "$latitude"}
    delta = {"$degreesToRadians": {"$subtract": ["$longitude", lng]}}
    cosine = {"$add": [
        {"$multiply": [math.sin(math.radians(lat)), {"$sin": radians}]},
        {"$multiply": [math.cos(math.radians(lat)), {"$cos": radians}, {"$cos": delta}]},
    ]}
    return [
        {"$match": {"latitude": {"$gte": max(-90, lat - radius / 111), "$lte": min(90, lat + radius / 111)},
                    "longitude": {"$gte": -180, "$lte": 180}}},
        {"$addFields": {"distance_km": {"$multiply": [
            6371.0, {"$acos": {"$min": [1, {"$max": [-1, cosine]}]}}
        ]}}},
        {"$match": {"distance_km": {"$lte": radius}}},
    ]


@router.get("")
async def list_listings(
    category: str | None = None, page: int = 1, page_size: int = 20,
    search: str = "", sort: str = "newest", user=Depends(get_current_user),
    near_lat: Annotated[float | None, Header()] = None,
    near_lng: Annotated[float | None, Header()] = None,
    radius_km: int | None = None,
):
    db = get_db()
    q: dict = {}
    if category:
        q["category"] = category
    # Owner inventory and staff queues have separate endpoints.
    q["status"] = {"$in": list(PUBLIC_STATUSES)}
    if search.strip():
        term = re.escape(search.strip())
        q["$or"] = [{field: {"$regex": term, "$options": "i"}}
                    for field in ("title", "brand", "model")]
    order = {"price_low": ("price", 1), "price_high": ("price", -1)}
    ordering = [order.get(sort, ("created_at", -1)), ("_id", -1)]
    if page < 1 or not 1 <= page_size <= 100:
        raise HTTPException(status_code=422, detail="Invalid page or page size")
    nearby = nearby_stages(near_lat, near_lng, radius_km)
    if nearby and sort == "nearest":
        ordering = [("distance_km", 1), ("_id", -1)]
    result = await db.listings.aggregate([
        {"$match": q},
        *nearby,
        *photo_coverage_stages(),
        {"$match": {"_complete": True}},
        {"$project": {"_complete": 0}},
        {"$facet": {
            "count": [{"$count": "total"}],
            "items": [{"$sort": dict(ordering)}, {"$skip": (page-1)*page_size}, {"$limit": page_size}],
        }},
    ]).to_list(1)
    items = result[0]["items"]
    total = next((row["total"] for row in result[0]["count"]), 0)
    for it in items:
        it["_id"] = str(it["_id"])
        it["seller_id"] = str(it["seller_id"])
    return {"items": [_clean_doc(it) for it in items], "total": total, "page": page, "page_size": page_size}

@router.patch("/{listing_id}")
async def update_listing(listing_id: str, body: dict, request: Request, user=Depends(get_current_user)):
    db = get_db()
    doc = await db.listings.find_one({"_id": ObjectId(listing_id), "seller_id": ObjectId(user["sub"])})
    if not doc:
        raise HTTPException(status_code=404, detail={"code":"not_found","message":"Not found or not owner"})
    if "status" in body and body["status"] not in ("sold", "deleted", "draft", "deactivated"):
        raise HTTPException(status_code=400, detail="Invalid seller status")
    if doc.get("status") in ("blocked", "restricted", "deleted", "sold", "rejected") and body.get("status") != "deleted":
        raise HTTPException(status_code=409, detail="Listing is no longer editable")
    if body.get("status") == "sold" and doc.get("status") not in PUBLIC_STATUSES:
        raise HTTPException(status_code=409, detail="Only an active listing can be marked sold")
    if doc.get("status") in PUBLIC_STATUSES and "price" in body:
        # editing published requires re-verification (R-LIST-07)
        body["status"] = "draft"
    result = await db.listings.update_one(
        {"_id": doc["_id"], "seller_id": ObjectId(user["sub"]), "status": doc.get("status")},
        {"$set": {**body, "updated_at": __import__("time").time()}},
    )
    if not result.matched_count:
        raise HTTPException(status_code=409, detail="Listing changed. Refresh and try again.")
    await audit_log(actor_id=ObjectId(user["sub"]), actor_role=user.get("role"), action="listing.update", target_type="listing", target_id=ObjectId(listing_id), detail=body, ip=request.client.host if request.client else None, request_id=request.headers.get("X-Request-ID"))
    doc.update(body)
    doc["_id"] = str(doc["_id"])
    doc["seller_id"] = str(doc["seller_id"])
    seller_user = await db.users.find_one({"_id": ObjectId(doc["seller_id"])}) if doc.get("seller_id") else None
    if seller_user:
        doc["seller_name"] = seller_user.get("name") or seller_user.get("full_name") or "Seller"
    doc["trust"] = _trust_rating(doc)
    return {"listing": _clean_doc(doc)}

@router.post("/{listing_id}/submit")
async def submit(listing_id: str, request: Request, user=Depends(get_current_user)):
    db = get_db()
    doc = await db.listings.find_one({"_id": ObjectId(listing_id), "seller_id": ObjectId(user["sub"])})
    if not doc:
        raise HTTPException(status_code=404, detail={"code":"not_found","message":"Not found"})
    result = await db.listings.update_one(
        {"_id": doc["_id"], "seller_id": ObjectId(user["sub"]), "status": {"$in": ["draft", "capturing"]}},
        {"$set": {"status": "submitted", "updated_at": __import__("time").time()}},
    )
    if not result.matched_count:
        raise HTTPException(status_code=409, detail="Only a draft can be submitted")
    await audit_log(actor_id=ObjectId(user["sub"]), actor_role=user.get("role"), action="listing.submit", target_type="listing", target_id=ObjectId(listing_id), ip=request.client.host if request.client else None, request_id=request.headers.get("X-Request-ID"))
    return {"listing": {"id": listing_id, "status": "submitted"}}

@router.delete("/{listing_id}")
async def delete_listing(listing_id: str, request: Request, user=Depends(get_current_user)):
    db = get_db()
    doc = await db.listings.find_one({"_id": ObjectId(listing_id), "seller_id": ObjectId(user["sub"])})
    if not doc:
        raise HTTPException(status_code=404, detail={"code": "not_found", "message": "Listing not found or not owner"})
    # Soft delete or hard delete: remove or mark as deleted
    await db.listings.delete_one({"_id": ObjectId(listing_id)})
    await audit_log(
        actor_id=ObjectId(user["sub"]),
        actor_role=user.get("role"),
        action="listing.delete",
        target_type="listing",
        target_id=ObjectId(listing_id),
        ip=request.client.host if request.client else None,
        request_id=request.headers.get("X-Request-ID"),
    )
    return {"message": "Listing deleted successfully", "id": listing_id}
