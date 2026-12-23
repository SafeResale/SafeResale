"""Vehicle RC Verification and AI Assessment Service.

Integrates with the Parivahan vehicle registration API (deployed at https://vehicle-rc-api-deploy.vercel.app/)
and performs deep AI analysis of:
- Ownership history and transfer chain risk
- Vehicle age and depreciation tier
- Road fitness compliance and legal validity
- Insurance coverage status and renewal costs
- Emission standards (BS norms) and metro green zone eligibility
- Cross-validation against seller declared listing metadata (brand, model, category)
- Automated extraction of canonical title, brand, model, and specs
"""
from typing import Any, Dict, List, Optional
from datetime import datetime, date
import re
import asyncio
import math
import httpx
import logging

logger = logging.getLogger(__name__)

VEHICLE_RC_API_BASE = "https://vehicle-rc-api-deploy.vercel.app"

# Common Indian brand name normalizer
MAKER_CLEANUP = {
    "MAHINDRATWOWHEELERSLTD": "Mahindra",
    "MAHINDRA & MAHINDRA LIMITED": "Mahindra",
    "MAHINDRA AND MAHINDRA": "Mahindra",
    "HONDA MOTORCYCLE & SCOOTER INDIA": "Honda",
    "HONDA CARS INDIA LTD": "Honda",
    "MARUTI SUZUKI INDIA LTD": "Maruti Suzuki",
    "MARUTI SUZUKI": "Maruti Suzuki",
    "TATA MOTORS LTD": "Tata",
    "TATA MOTORS": "Tata",
    "HYUNDAI MOTOR INDIA LTD": "Hyundai",
    "HYUNDAI": "Hyundai",
    "BAJAJ AUTO LTD": "Bajaj",
    "BAJAJ": "Bajaj",
    "TVS MOTOR COMPANY LTD": "TVS",
    "TVS MOTOR": "TVS",
    "ROYAL ENFIELD": "Royal Enfield",
    "EICHER MOTORS": "Royal Enfield",
    "YAMAHA MOTOR INDIA": "Yamaha",
    "INDIA YAMAHA MOTOR": "Yamaha",
    "SUZUKI MOTORCYCLE INDIA": "Suzuki",
    "TOYOTA KIRLOSKAR MOTOR": "Toyota",
    "KTM": "KTM",
    "HERO MOTOCORP LTD": "Hero",
    "HERO": "Hero",
    "KIA INDIA": "Kia",
}


def normalize_plate(plate: str) -> str:
    """Normalize Indian registration number (e.g. 'ka-03 hy 9449' -> 'KA03HY9449')."""
    if not plate:
        return ""
    return re.sub(r"[^A-Za-z0-9]", "", plate).upper()


def mask_owner_name(name: Optional[str]) -> str:
    """Mask owner name for privacy (e.g. 'PANDIYAN' -> 'P*****N')."""
    if not name:
        return "Verified Owner"
    name = name.strip()
    if len(name) <= 2:
        return name[0] + "*"
    return name[0] + "*" * (len(name) - 2) + name[-1]


def parse_date(date_str: Optional[str]) -> Optional[date]:
    """Parse common Indian Vahan date strings like '30-Mar-2015', '01-Jan-2020', '2020-01-01'."""
    if not date_str:
        return None
    date_str = str(date_str).strip()
    formats = [
        "%d-%b-%Y",
        "%d-%B-%Y",
        "%Y-%m-%d",
        "%d/%m/%Y",
        "%d-%m-%Y",
        "%d.%m.%Y",
    ]
    for fmt in formats:
        try:
            return datetime.strptime(date_str, fmt).date()
        except Exception:
            continue
    return None


async def _fetch_challan(plate: str) -> dict:
    # Only the provider's unpaid total is authoritative. Payable and court
    # can overlap with it. Never return owner data or individual offences.
    unavailable = {"status": "unavailable", "pending_amount": None, "count": None}
    try:
        async with httpx.AsyncClient(timeout=8.0) as client:
            response = await client.get(f"{VEHICLE_RC_API_BASE}/api/v1/challan/{plate}")
            response.raise_for_status()
            payload = response.json()
            if not payload.get("found"):
                return unavailable
            data = payload["data"]
            if normalize_plate(data["registration_number"]) != plate:
                return unavailable
            unpaid = data["totals"]["unpaid"]
            count, amount = unpaid["count"], unpaid["amount"]
            if (type(count) is not int or count < 0 or type(amount) not in (float, int)
                    or not math.isfinite(amount) or amount < 0):
                return unavailable
            return {"status": "available", "pending_amount": amount, "count": count}
    except (httpx.HTTPError, ValueError, KeyError, TypeError, AttributeError, OverflowError):
        return unavailable


async def fetch_vehicle_rc(registration_no: str) -> Dict[str, Any]:
    plate = normalize_plate(registration_no)
    if not plate:
        return await _fetch_registration(plate)
    record, challan = await asyncio.gather(_fetch_registration(plate), _fetch_challan(plate))
    record["challan"] = challan
    if record.get("found"):
        record["data"]["challan"] = challan
    return record


async def _fetch_registration(registration_no: str) -> Dict[str, Any]:
    """Fetch vehicle RC details from the external Parivahan vehicle API."""
    plate = normalize_plate(registration_no)
    if not plate:
        return {
            "status": "error",
            "found": False,
            "message": "Vehicle registration plate is required.",
            "registration_number": "",
        }

    url = f"{VEHICLE_RC_API_BASE}/api/v1/vehicle/{plate}"
    headers = {
        "User-Agent": "SafeResale-App/2.0 (RC-Verification-Service)",
        "Accept": "application/json",
    }

    try:
        async with httpx.AsyncClient(timeout=15.0) as client:
            resp = await client.get(url, headers=headers)
            if resp.status_code == 200:
                data = resp.json()
                if data.get("found") and data.get("data"):
                    rc_info = data["data"]
                    return {
                        "status": "success",
                        "found": True,
                        "registration_number": plate,
                        "data": rc_info,
                    }
                else:
                    return {
                        "status": "error",
                        "found": False,
                        "message": f"No RC record found for registration plate '{plate}'.",
                        "registration_number": plate,
                    }
            elif resp.status_code == 400:
                return {"status": "error", "found": False, "registration_number": plate,
                        "message": "Check the vehicle registration number."}
            elif resp.status_code == 404:
                return {
                    "status": "error",
                    "found": False,
                    "message": f"No RC record was found for '{plate}' in the Parivahan database.",
                    "registration_number": plate,
                }
            else:
                # Attempt fallback via POST /api/v1/vehicle
                post_resp = await client.post(
                    f"{VEHICLE_RC_API_BASE}/api/v1/vehicle",
                    json={"registration": plate},
                    headers=headers,
                )
                if post_resp.status_code == 200 and post_resp.json().get("found"):
                    return {
                        "status": "success",
                        "found": True,
                        "registration_number": plate,
                        "data": post_resp.json()["data"],
                    }
                return {
                    "status": "error",
                    "found": False,
                    "message": f"Vehicle lookup returned status {resp.status_code}.",
                    "registration_number": plate,
                }
    except httpx.TimeoutException:
        logger.warning(f"Timeout connecting to RC API for plate {plate}")
        return {
            "status": "error",
            "found": False,
            "message": "Parivahan verification service timed out. Please try again.",
            "registration_number": plate,
        }
    except Exception as e:
        logger.exception(f"Error fetching vehicle RC for {plate}: {e}")
        return {
            "status": "error",
            "found": False,
            "message": f"Failed to connect to RC service: {str(e)}",
            "registration_number": plate,
        }


def clean_brand_name(maker_raw: Optional[str]) -> str:
    """Extract a consumer-friendly brand name from the raw RTO maker string."""
    if not maker_raw:
        return "Unknown"
    m = maker_raw.strip().upper()
    for raw, clean in MAKER_CLEANUP.items():
        if raw in m:
            return clean
    # Fallback heuristics
    for b in ["HONDA", "SUZUKI", "YAMAHA", "BAJAJ", "TVS", "MAHINDRA", "TATA", "HYUNDAI", "TOYOTA", "KTM", "HERO", "ROYAL ENFIELD", "BMW", "AUDI", "MERCEDES"]:
        if b in m:
            return b.title()
    return maker_raw.title()


def clean_model_name(model_raw: Optional[str], brand_name: str) -> str:
    """Extract a consumer-friendly model name from the raw RTO model string."""
    if not model_raw:
        return "Vehicle"
    m = model_raw.strip()
    # Remove redundant brand prefix if present (e.g. "MAHINDRA GUSTO" -> "Gusto")
    b_pattern = re.escape(brand_name)
    cleaned = re.sub(rf"(?i)^\s*{b_pattern}\s*", "", m).strip()
    return cleaned.title() if cleaned else m.title()


def analyze_vehicle_with_ai(
    rc_data: Dict[str, Any],
    declared_listing: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    """Perform comprehensive AI analysis of the fetched Parivahan vehicle RC data."""
    declared = declared_listing or {}
    owner_info = rc_data.get("owner") or {}
    veh_info = rc_data.get("vehicle") or {}
    reg_info = rc_data.get("registration") or {}
    ins_info = rc_data.get("insurance") or {}
    val_info = rc_data.get("validity") or {}

    today = date.today()

    # 1. Dates & Age
    reg_date = parse_date(reg_info.get("date"))
    fitness_date = parse_date(val_info.get("fitness_upto"))
    insurance_date = parse_date(val_info.get("insurance_upto") or ins_info.get("valid_upto"))
    tax_date = parse_date(val_info.get("tax_upto"))

    age_years: Optional[float] = None
    if reg_date:
        days = (today - reg_date).days
        age_years = round(max(0.0, days / 365.25), 1)

    # 2. Validity Flags
    is_fitness_valid = fitness_date is not None and fitness_date >= today
    is_insurance_valid = insurance_date is not None and insurance_date >= today
    is_tax_valid = tax_date is not None and tax_date >= today

    fitness_days_left = (fitness_date - today).days if fitness_date else None
    insurance_days_left = (insurance_date - today).days if insurance_date else None

    # 3. Ownership Risk Assessment
    raw_serial = str(owner_info.get("serial") or "").strip().lower()
    owner_serial_num = 1
    if "second" in raw_serial or "2nd" in raw_serial or raw_serial == "2":
        owner_serial_num = 2
    elif "third" in raw_serial or "3rd" in raw_serial or raw_serial == "3":
        owner_serial_num = 3
    elif "fourth" in raw_serial or "4th" in raw_serial or raw_serial == "4":
        owner_serial_num = 4
    elif "fifth" in raw_serial or raw_serial.isdigit() and int(raw_serial) >= 5:
        owner_serial_num = 5

    score = 70  # Baseline
    highlights: List[str] = []
    warnings: List[str] = []
    actionable_tips: List[str] = []
    discrepancies: List[str] = []

    # Owner scoring
    if owner_serial_num == 1:
        score += 15
        highlights.append("First Owner vehicle: single-ownership history provides superior resale value and care confidence.")
    elif owner_serial_num == 2:
        score += 5
        highlights.append("Second Owner vehicle: moderate transfer history verified.")
        warnings.append("Second owner: verify original purchase invoice and service history.")
    else:
        score -= 15
        warnings.append(f"Multiple owners ({owner_serial_num} owners): inspect maintenance log and previous transfer chain.")

    # Fitness scoring
    if is_fitness_valid:
        score += 10
        if fitness_days_left and fitness_days_left > 365:
            highlights.append(f"Road fitness certified valid until {fitness_date.strftime('%d-%b-%Y')} (over {fitness_days_left // 365} year(s) remaining).")
        else:
            highlights.append(f"Road fitness is active until {fitness_date.strftime('%d-%b-%Y')}.")
            if fitness_days_left and fitness_days_left < 90:
                warnings.append(f"Fitness renewal required soon (expires in {fitness_days_left} days).")
    else:
        score -= 25
        warnings.append("Road fitness certificate is expired or invalid. Vehicle cannot legally operate on public roads.")
        actionable_tips.append("Must obtain valid RTO fitness certificate before completing transfer.")

    # Insurance scoring
    if is_insurance_valid:
        score += 10
        provider = ins_info.get("company") or "Active Provider"
        highlights.append(f"Active insurance policy with {provider} until {insurance_date.strftime('%d-%b-%Y')}.")
    else:
        score -= 15
        warnings.append("Vehicle insurance policy is expired. Buyer will need to purchase immediate coverage upon transfer.")
        actionable_tips.append("Factor Rs. 2,500 - 8,000 for mandatory comprehensive insurance renewal.")

    # Vehicle Age & Emission Norms
    fuel_norms = str(veh_info.get("fuel_norms") or "").strip().upper()
    fuel_type = str(veh_info.get("fuel_type") or "").strip().upper()

    if "BHARAT STAGE VI" in fuel_norms or "BS-VI" in fuel_norms or "BS6" in fuel_norms:
        score += 5
        highlights.append(f"BS-VI emission compliance: unrestricted access across all low-emission metro zones.")
    elif "BHARAT STAGE III" in fuel_norms or "BS-III" in fuel_norms or "BS3" in fuel_norms:
        warnings.append("BS-III emission norms: verify local municipal restrictions for vintage/older vehicles (e.g. Delhi NCR 15-year rule).")
    elif "BHARAT STAGE IV" in fuel_norms or "BS-IV" in fuel_norms or "BS4" in fuel_norms:
        highlights.append("BS-IV emission norms: road legal across Indian states.")

    if age_years is not None:
        if age_years > 14.0:
            warnings.append(f"Vehicle is {age_years} years old. Mandatory 15-year RTO fitness re-registration will be required.")
        elif age_years <= 3.0:
            score += 5
            highlights.append(f"Relatively new vehicle ({age_years} years old).")

    # 4. Cross-Reference against Seller Declared Listing Data
    maker_raw = veh_info.get("maker") or ""
    model_raw = veh_info.get("model") or ""
    cleaned_brand = clean_brand_name(maker_raw)
    cleaned_model = clean_model_name(model_raw, cleaned_brand)

    declared_brand = str(declared.get("brand") or "").strip()
    declared_model = str(declared.get("model") or "").strip()
    declared_title = str(declared.get("title") or "").strip()
    declared_cat = str(declared.get("category") or "").strip().lower()

    veh_class = str(veh_info.get("class") or "").upper()
    is_two_wheeler = any(k in veh_class for k in ["CYCLE", "SCOOTER", "2WN", "TWO WHEELER", "M-CYCLE"])
    is_four_wheeler = any(k in veh_class for k in ["MOTOR CAR", "LMV", "CAR", "4WN", "FOUR WHEELER"])

    if declared_cat == "bike" and not is_two_wheeler and is_four_wheeler:
        discrepancies.append(f"Category discrepancy: Seller listed under 'bike' but Parivahan RC indicates a 4-wheeler ({veh_class}).")
        score -= 20
    elif declared_cat == "car" and is_two_wheeler:
        discrepancies.append(f"Category discrepancy: Seller listed under 'car' but Parivahan RC indicates a two-wheeler ({veh_class}).")
        score -= 20

    if declared_brand:
        if cleaned_brand.lower() not in declared_brand.lower() and declared_brand.lower() not in cleaned_brand.lower():
            discrepancies.append(f"Brand mismatch: Seller declared '{declared_brand}', but Parivahan registration documents record '{cleaned_brand}'.")
            score -= 15

    if declared_model:
        if cleaned_model.lower() not in declared_model.lower() and declared_model.lower() not in declared_model.lower():
            # Check if any model words overlap
            d_words = set(re.findall(r"\w+", declared_model.lower()))
            c_words = set(re.findall(r"\w+", cleaned_model.lower()))
            if not d_words.intersection(c_words):
                discrepancies.append(f"Model mismatch: Seller claimed '{declared_model}', but Parivahan RC indicates '{model_raw}'.")
                score -= 10

    # Universal RTO Safety Actionable Tips
    actionable_tips.append("Ensure seller signs RTO Form 29 (Notice of Transfer) and Form 30 (Application for Transfer).")
    actionable_tips.append("Inspect physical chassis stamp and engine number to verify they match the masked Parivahan record.")

    # SafeResale Doorstep Inspector Suggestion Logic
    owner_desc = owner_info.get("serial") or "Owner"
    suggest_inspector = False
    inspector_reasons: List[str] = []
    if discrepancies:
        suggest_inspector = True
        inspector_reasons.append("Discrepancies between seller claim and Parivahan registration")
    if owner_serial_num >= 2:
        suggest_inspector = True
        inspector_reasons.append(f"{owner_desc} vehicle requires physical inspection of engine and transfer chain")
    if not is_fitness_valid:
        suggest_inspector = True
        inspector_reasons.append("Road fitness certificate is expired or expiring")
    if not is_insurance_valid:
        suggest_inspector = True
        inspector_reasons.append("Active insurance policy is expired")
    if age_years is not None and age_years >= 8.0:
        suggest_inspector = True
        inspector_reasons.append(f"Vehicle is {age_years} years old; on-site engine compression and frame check advised")

    if suggest_inspector:
        actionable_tips.append("A SafeResale doorstep Inspector can help you verify the engine, physical chassis stamp, and RTO paperwork before finalizing.")
        inspector_reason_text = "; ".join(inspector_reasons)
    else:
        inspector_reason_text = None

    # Clamp Score
    final_score = max(20, min(100, score))
    risk_level = "low" if final_score >= 75 else ("moderate" if final_score >= 50 else "high")

    # Synthesize AI Narrative Summary
    rto_city = reg_info.get("city") or reg_info.get("rto") or "Registered RTO"
    summary_parts = [
        f"Parivahan RC record confirmed for {cleaned_brand} {cleaned_model} ({owner_desc}) registered at {rto_city}.",
    ]
    if age_years is not None:
        summary_parts.append(f"Vehicle is {age_years} years old ({reg_date.strftime('%b %Y') if reg_date else ''}).")
    if is_fitness_valid and is_insurance_valid:
        summary_parts.append(f"Both road fitness and insurance coverage are active and compliant.")
    elif not is_fitness_valid:
        summary_parts.append("Road fitness is currently expired and requires urgent renewal.")
    elif not is_insurance_valid:
        summary_parts.append("Insurance policy is expired; mandatory third-party insurance must be secured.")

    if discrepancies:
        summary_parts.append(f"Note: {'; '.join(discrepancies)}.")

    if suggest_inspector:
        summary_parts.append("SafeResale doorstep Inspector verification is recommended before buying.")

    overall_summary = " ".join(summary_parts)

    suggested_year = reg_date.year if reg_date else ""
    suggested_title = f"{cleaned_brand} {cleaned_model} {suggested_year}".strip()

    return {
        "verified": True,
        "trust_score": final_score,
        "risk_level": risk_level,
        "vehicle_age_years": age_years,
        "registration_date": reg_date.isoformat() if reg_date else None,
        "fitness_valid": is_fitness_valid,
        "fitness_upto": fitness_date.strftime("%d-%b-%Y") if fitness_date else None,
        "fitness_days_left": fitness_days_left,
        "insurance_valid": is_insurance_valid,
        "insurance_upto": insurance_date.strftime("%d-%b-%Y") if insurance_date else None,
        "insurance_company": ins_info.get("company"),
        "tax_upto": tax_date.strftime("%d-%b-%Y") if tax_date else None,
        "owner_serial": owner_desc,
        "owner_serial_num": owner_serial_num,
        "masked_owner_name": mask_owner_name(owner_info.get("name")),
        "registered_rto": reg_info.get("rto"),
        "registered_city": reg_info.get("city"),
        "fuel_type": fuel_type,
        "fuel_norms": fuel_norms,
        "cubic_capacity": veh_info.get("cubic_capacity"),
        "seating_capacity": veh_info.get("seating_capacity"),
        "engine_number_masked": veh_info.get("engine_number"),
        "chassis_number_masked": veh_info.get("chassis_number"),
        "suggested_brand": cleaned_brand,
        "suggested_model": cleaned_model,
        "suggested_title": suggested_title,
        "discrepancies": discrepancies,
        "highlights": highlights,
        "warnings": warnings,
        "actionable_tips": actionable_tips,
        "suggest_inspector": suggest_inspector,
        "inspector_recommendation_reason": inspector_reason_text,
        "overall_summary": overall_summary,
        "analyzed_at": datetime.utcnow().isoformat(),
    }


async def enrich_with_gemini(analysis: Dict[str, Any], rc_data: Dict[str, Any]) -> Dict[str, Any]:
    """Query Google Gemini LLM specifically for RC AI vehicle evaluation and Inspector suggestion."""
    import os
    from app.core.config import settings
    # Specifically check RC dedicated Gemini key first
    gemini_key = (
        getattr(settings, "rc_gemini_api_key", None)
        or os.environ.get("RC_GEMINI_API_KEY")
        or settings.gemini_api_key
        or os.environ.get("GEMINI_API_KEY", "")
    )
    if not gemini_key:
        return analysis

    prompt = (
        f"You are SafeResale AI Vehicle Inspector. Analyze this Parivahan Vehicle RC data:\n"
        f"Vehicle: {analysis.get('suggested_brand')} {analysis.get('suggested_model')}\n"
        f"Age: {analysis.get('vehicle_age_years')} years, Fuel: {analysis.get('fuel_type')}, Norms: {analysis.get('fuel_norms')}\n"
        f"Owner: {analysis.get('owner_serial')}, RTO: {analysis.get('registered_rto')}\n"
        f"Fitness Valid: {analysis.get('fitness_valid')} (until {analysis.get('fitness_upto')})\n"
        f"Insurance Valid: {analysis.get('insurance_valid')} (until {analysis.get('insurance_upto')})\n"
        f"Discrepancies: {'; '.join(analysis.get('discrepancies', [])) or 'None'}\n"
        f"Write a concise, expert 2-sentence used-vehicle buying verdict for a buyer in India. "
        f"If there are any concerns (such as expired insurance, second/third owner, older vehicle, or discrepancies), "
        f"explicitly suggest that a SafeResale doorstep Inspector can help verify the engine, chassis stamp, and paperwork before purchasing. "
        f"Output plain text only."
    )

    models_to_try = ["gemini-3.5-flash-lite", "gemini-2.5-flash", "gemini-flash-latest"]
    for model_name in models_to_try:
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{model_name}:generateContent?key={gemini_key}"
        payload = {
            "contents": [{"parts": [{"text": prompt}]}],
            "generationConfig": {"temperature": 0.2, "maxOutputTokens": 200}
        }
        try:
            async with httpx.AsyncClient(timeout=8.0) as client:
                resp = await client.post(url, json=payload)
                if resp.status_code == 200:
                    data = resp.json()
                    cand = data.get("candidates", [])
                    if cand and cand[0].get("content", {}).get("parts"):
                        text = cand[0]["content"]["parts"][0].get("text", "").strip()
                        if text:
                            analysis["gemini_verdict"] = text
                            analysis["overall_summary"] = text
                            if "inspector" in text.lower():
                                analysis["suggest_inspector"] = True
                            return analysis
        except Exception as e:
            logger.debug(f"Gemini {model_name} attempt error: {e}")
            continue

    # Fallback to NVIDIA NIM if Gemini is unavailable or geo-restricted
    nv_key = (
        os.environ.get("NVAPI_KEY")
        or os.environ.get("NVIDIA_API_KEY")
        or getattr(settings, "nvapi_key", None)
        or getattr(settings, "nvidia_api_key", "")
    ).strip()
    if nv_key:
        try:
            nv_url = getattr(settings, "nvidia_endpoint", "https://integrate.api.nvidia.com/v1/chat/completions")
            nv_model = getattr(settings, "nvidia_model", "meta/llama-3.2-11b-vision-instruct")
            nv_payload = {
                "model": nv_model,
                "messages": [{"role": "user", "content": prompt}],
                "temperature": 0.2,
                "max_tokens": 200,
            }
            async with httpx.AsyncClient(timeout=10.0) as client:
                resp = await client.post(nv_url, json=nv_payload, headers={"Authorization": f"Bearer {nv_key}"})
                if resp.status_code == 200:
                    data = resp.json()
                    choices = data.get("choices", [])
                    if choices and choices[0].get("message", {}).get("content"):
                        text = choices[0]["message"]["content"].strip()
                        if text:
                            analysis["gemini_verdict"] = text
                            analysis["overall_summary"] = text
                            if "inspector" in text.lower():
                                analysis["suggest_inspector"] = True
                            return analysis
        except Exception as e:
            logger.debug(f"NVIDIA RC enrich attempt error: {e}")

    return analysis

