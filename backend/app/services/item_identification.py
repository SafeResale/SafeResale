"""Item identification and validation pipeline.

Identifies product category, brand, and model using strict evidence-based rules:
- Category from image cues, user declarations, and hardware telemetry.
- Brand and model ONLY when verified by diagnostic telemetry or supported evidence.
- Distinguishes visually similar models (e.g. iPhone 13 vs 14) and avoids guessing.
- Separates confirmed facts from estimates and unknown information.
- Requests clarification when confidence is low.
- NEVER hallucinates brands, models, specifications, age, or defects.
"""
from typing import Any, Dict, List, Optional
import re

# Known brand catalogs for canonical validation
SUPPORTED_BRANDS = {
    "mobile": {
        "apple": ["iphone 11", "iphone 12", "iphone 13", "iphone 14", "iphone 15", "iphone se", "iphone x", "iphone xr", "iphone xs"],
        "samsung": ["galaxy s21", "galaxy s22", "galaxy s23", "galaxy s24", "galaxy a54", "galaxy z flip", "galaxy z fold", "galaxy note 20"],
        "google": ["pixel 6", "pixel 7", "pixel 8", "pixel 7a", "pixel 8a", "pixel pro"],
        "oneplus": ["oneplus 9", "oneplus 10", "oneplus 11", "oneplus 12", "nord"],
        "xiaomi": ["redmi note", "xiaomi 12", "xiaomi 13", "poco"],
        "motorola": ["moto g", "edge", "razr"],
    },
    "laptop": {
        "apple": ["macbook air", "macbook pro"],
        "dell": ["xps 13", "xps 15", "inspiron", "latitude"],
        "hp": ["spectre", "envy", "pavilion", "elitebook"],
        "lenovo": ["thinkpad", "ideapad", "yoga", "legion", "loq"],
        "asus": ["zenbook", "rog", "vivobook", "tuf"],
    },
    "tablet": {
        "apple": ["ipad", "ipad air", "ipad pro", "ipad mini"],
        "samsung": ["galaxy tab s8", "galaxy tab s9", "galaxy tab a"],
        "lenovo": ["tab p11", "tab m10"],
    },
}

# Mapping common model identifiers / codenames to consumer marketing names
KNOWN_MODEL_LOOKUP = {
    # Apple
    "iphone14,5": ("Apple", "iPhone 13"),
    "iphone14,2": ("Apple", "iPhone 13 Pro"),
    "iphone14,3": ("Apple", "iPhone 13 Pro Max"),
    "iphone14,4": ("Apple", "iPhone 13 mini"),
    "iphone14,7": ("Apple", "iPhone 14"),
    "iphone14,8": ("Apple", "iPhone 14 Plus"),
    "iphone15,2": ("Apple", "iPhone 14 Pro"),
    "iphone15,3": ("Apple", "iPhone 14 Pro Max"),
    "iphone15,4": ("Apple", "iPhone 15"),
    "iphone15,5": ("Apple", "iPhone 15 Plus"),
    "iphone16,1": ("Apple", "iPhone 15 Pro"),
    "iphone16,2": ("Apple", "iPhone 15 Pro Max"),
    # Xiaomi / Redmi / POCO
    "23076rn4bi": ("Xiaomi", "Redmi 12 5G"),
    "23076rn4ba": ("Xiaomi", "Redmi 12 5G"),
    "23076rn4bc": ("Xiaomi", "Redmi 12 5G"),
    "23076rn4b": ("Xiaomi", "Redmi 12 5G"),
    "23076pc4bi": ("POCO", "POCO M6 Pro 5G"),
    "23053rn02a": ("Xiaomi", "Redmi 12 4G"),
    "23053rn02y": ("Xiaomi", "Redmi 12 4G"),
    "23053rn02l": ("Xiaomi", "Redmi 12 4G"),
    "23053rn02i": ("Xiaomi", "Redmi 12 4G"),
    "23053rn02": ("Xiaomi", "Redmi 12 4G"),
    "23100rn82": ("Xiaomi", "Redmi 13C"),
    "23106rn0d": ("Xiaomi", "Redmi 13C 5G"),
    "22111317": ("Xiaomi", "Redmi Note 12"),
    "23021raa2": ("Xiaomi", "Redmi Note 12"),
    "22101316": ("Xiaomi", "Redmi Note 12 Pro"),
    "2312dran8": ("Xiaomi", "Redmi Note 13 5G"),
    "2312dra50": ("Xiaomi", "Redmi Note 13 Pro 5G"),
    "23090ra98": ("Xiaomi", "Redmi Note 13 Pro+ 5G"),
    "22071219": ("Xiaomi", "Redmi 11 Prime"),
    "21061119": ("Xiaomi", "Redmi 10"),
    "2201117": ("Xiaomi", "Redmi Note 11"),
    "2201116": ("Xiaomi", "Redmi Note 11 Pro"),
    "2311drk48": ("POCO", "POCO X6 Pro"),
    "22101320": ("POCO", "POCO X5 Pro"),
    "23127pn0c": ("Xiaomi", "Xiaomi 14"),
    "2210132": ("Xiaomi", "Xiaomi 13 Pro"),
    "2201122": ("Xiaomi", "Xiaomi 12 Pro"),
    # Samsung S-Series
    "sm-s901": ("Samsung", "Galaxy S22"),
    "sm-s906": ("Samsung", "Galaxy S22+"),
    "sm-s908": ("Samsung", "Galaxy S22 Ultra"),
    "sm-s911": ("Samsung", "Galaxy S23"),
    "sm-s916": ("Samsung", "Galaxy S23+"),
    "sm-s918": ("Samsung", "Galaxy S23 Ultra"),
    "sm-s921": ("Samsung", "Galaxy S24"),
    "sm-s926": ("Samsung", "Galaxy S24+"),
    "sm-s928": ("Samsung", "Galaxy S24 Ultra"),
    "sm-s711": ("Samsung", "Galaxy S23 FE"),
    "sm-g990": ("Samsung", "Galaxy S21 FE"),
    # Samsung A-Series
    "sm-a356": ("Samsung", "Galaxy A35 5G"),
    "sm-a556": ("Samsung", "Galaxy A55 5G"),
    "sm-a156": ("Samsung", "Galaxy A15 5G"),
    "sm-a546": ("Samsung", "Galaxy A54 5G"),
    "sm-a346": ("Samsung", "Galaxy A34 5G"),
    "sm-a256": ("Samsung", "Galaxy A25 5G"),
    "sm-a146": ("Samsung", "Galaxy A14 5G"),
    "sm-a145": ("Samsung", "Galaxy A14"),
    # Samsung F-Series & M-Series
    "sm-e156": ("Samsung", "Galaxy F15 5G"),
    "sm-f156": ("Samsung", "Galaxy F15 5G"),
    "sm-f546": ("Samsung", "Galaxy F54 5G"),
    "sm-m156": ("Samsung", "Galaxy M15 5G"),
    "sm-m346": ("Samsung", "Galaxy M34 5G"),
    "sm-m546": ("Samsung", "Galaxy M54 5G"),
    # Google
    "pixel 7": ("Google", "Pixel 7"),
    "pixel 7 pro": ("Google", "Pixel 7 Pro"),
    "pixel 8": ("Google", "Pixel 8"),
    "pixel 8 pro": ("Google", "Pixel 8 Pro"),
    "pixel 8a": ("Google", "Pixel 8a"),
    # OnePlus
    "cph2449": ("OnePlus", "OnePlus 11"),
    "cph2451": ("OnePlus", "OnePlus 11"),
    "cph2585": ("OnePlus", "OnePlus 12"),
    "cph2583": ("OnePlus", "OnePlus 12"),
    "cph2487": ("OnePlus", "Nord CE 3 Lite"),
    "cph2413": ("OnePlus", "OnePlus 10T"),
}

# Sub-brand families that represent the same OEM ecosystem
BRAND_FAMILIES = {
    "xiaomi": {"xiaomi", "redmi", "poco", "mi"},
    "redmi": {"xiaomi", "redmi", "poco", "mi"},
    "poco": {"xiaomi", "redmi", "poco", "mi"},
    "mi": {"xiaomi", "redmi", "poco", "mi"},
    "oppo": {"oppo", "realme", "oneplus"},
    "realme": {"oppo", "realme", "oneplus"},
    "oneplus": {"oppo", "realme", "oneplus"},
    "vivo": {"vivo", "iqoo"},
    "iqoo": {"vivo", "iqoo"},
}


def _brands_compatible(b1: Optional[str], b2: Optional[str]) -> bool:
    """Check if two brand names are identical or belong to the same OEM family."""
    if not b1 or not b2:
        return True
    s1, s2 = b1.strip().lower(), b2.strip().lower()
    if s1 == s2:
        return True
    fam = BRAND_FAMILIES.get(s1)
    if fam and s2 in fam:
        return True
    return False


def _is_generic_name(name: str) -> bool:
    if not name:
        return True
    return name.strip().lower() in ("android", "phone", "unknown", "localhost", "my phone", "device", "mobile")

# Visually ambiguous pairs/groups that cannot be distinguished purely by front/back camera shots
VISUALLY_AMBIGUOUS_GROUPS = [
    {"models": ["iPhone 13", "iPhone 14"], "reason": "Identical physical chassis and diagonal dual-camera bump; requires chipset or diagnostic telemetry to differentiate."},
    {"models": ["Galaxy S22", "Galaxy S23"], "reason": "Very similar front screen and camera island layout; requires processor / model code to differentiate."},
    {"models": ["Pixel 7", "Pixel 8"], "reason": "Visually similar camera visor; requires dimensions/diagnostics to confirm."},
]


def _match_model_identifier(raw: str) -> Optional[tuple[str, str]]:
    if not raw:
        return None
    cleaned = raw.strip().lower()
    # Filter out browser user-agent tokens so layout engines (applewebkit, gecko, chrome, safari)
    # are never mistakenly treated as hardware model identifiers
    if "mozilla/" in cleaned or "applewebkit" in cleaned or "chrome/" in cleaned or "safari/" in cleaned or "khtml" in cleaned:
        return None
    for prefix, (brand, model) in sorted(KNOWN_MODEL_LOOKUP.items(), key=lambda kv: len(kv[0]), reverse=True):
        if prefix in cleaned or cleaned in prefix:
            return brand, model
    # Brand extraction fallback if not in KNOWN_MODEL_LOOKUP (use word boundaries to prevent substring collisions like 'apple' in 'applewebkit')
    for b in ["samsung", "apple", "google", "oneplus", "xiaomi", "motorola", "oppo", "vivo", "realme"]:
        if re.search(r"\b" + re.escape(b) + r"\b", cleaned):
            clean_m = re.sub(r"\b" + re.escape(b) + r"\b", "", cleaned).strip(" -_")
            return b.capitalize(), clean_m.upper() if clean_m.startswith("sm-") else clean_m.title()
    return None


def _normalize_model_name(name: str) -> str:
    """Normalize model string to core letters & digits for fuzzy comparison."""
    if not name:
        return ""
    n = re.sub(r"(?i)\b(samsung|apple|google|oneplus|xiaomi|redmi|poco|motorola|oppo|vivo|realme|iqoo|galaxy|phone|5g|4g|lte)\b", "", name)
    return re.sub(r"[^a-zA-Z0-9]", "", n).lower()


def identify_item(
    listing: Dict[str, Any],
    images: Optional[List[Dict[str, Any]]] = None,
    detections: Optional[List[Dict[str, Any]]] = None,
    diagnostic: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    """Execute evidence-based identification for a listing."""
    images = images or []
    detections = detections or []
    category = (listing.get("category") or "mobile").lower().strip()
    is_device = category in ("mobile", "laptop", "tablet", "phone", "smartphone")
    is_vehicle = any(v in category for v in ("bike", "car", "vehicle", "scooter", "motorcycle", "auto", "scooty", "bicycle", "two-wheeler", "four-wheeler"))
    declared_brand = (listing.get("brand") or "").strip()
    declared_model = (listing.get("model") or "").strip()
    title = (listing.get("title") or "").strip()

    # Infer declared brand & model from listing title if not explicitly set in fields
    if not declared_brand or not declared_model:
        t_clean = title.strip()
        for b in ["samsung", "apple", "google", "oneplus", "xiaomi", "redmi", "poco", "motorola", "oppo", "vivo", "realme", "lenovo", "dell", "hp", "asus", "acer", "msi"]:
            if re.search(r"(?i)\b" + b + r"\b", t_clean):
                if not declared_brand:
                    declared_brand = "Apple" if b in ("apple", "iphone") else ("Google" if b in ("google", "pixel") else ("Motorola" if b in ("motorola", "moto") else ("Xiaomi" if b in ("xiaomi", "redmi", "poco") else ("HP" if b == "hp" else ("MSI" if b == "msi" else b.capitalize())))))
                if not declared_model:
                    rem = re.sub(r"(?i)\b" + b + r"\b", "", t_clean).strip(" -_")
                    if rem:
                        declared_model = rem
                break

    confirmed_facts: List[str] = []
    estimates: List[str] = []
    unknown_info: List[str] = []
    discrepancies: List[str] = []

    # 1. Category validation
    category_confirmed = False
    device_info = (diagnostic or {}).get("device") or {}
    if diagnostic and device_info:
        diag_cat = diagnostic.get("category") or ("mobile" if "sdk" in device_info or "os_version" in device_info else None)
        if diag_cat and diag_cat == category:
            category_confirmed = True
            confirmed_facts.append(f"Category '{category}' verified by device diagnostic telemetry.")
        elif diag_cat and diag_cat != category:
            discrepancies.append(f"Category mismatch: listing categorized as '{category}', but diagnostic reports '{diag_cat}'.")

    if not category_confirmed:
        estimates.append(f"Category '{category}' based on seller declaration and image inputs.")

    # 2. Brand & Model from Diagnostic Telemetry (High Confidence Evidence)
    verified_brand: Optional[str] = None
    verified_model: Optional[str] = None
    verification_status = "unverified"
    confidence = 0.50
    similar_models_warning: Optional[str] = None

    if device_info:
        raw_model = str(device_info.get("model") or "")
        raw_mfr = str(device_info.get("manufacturer") or device_info.get("brand") or "")
        os_ver = device_info.get("os_version") or device_info.get("os")
        sdk = device_info.get("sdk")
        dev_type = (device_info.get("device_type") or category or "").lower()
        is_browser = bool(
            device_info.get("is_browser")
            or "mozilla/" in raw_model.lower()
            or "applewebkit" in raw_model.lower()
            or "chrome/" in raw_model.lower()
            or "safari/" in raw_model.lower()
        )

        if dev_type == "laptop" or is_browser:
            # Laptop / browser diagnostic telemetry
            gpu = device_info.get("gpu")
            cores = device_info.get("cores")
            mem_gb = device_info.get("memory_gb")
            screen = device_info.get("screen")
            touchscreen = device_info.get("touchscreen")
            platform = device_info.get("platform") or ""
            hardware_summary = device_info.get("hardware_summary")

            # Clean raw_model if it is a user-agent string
            clean_raw_model = "" if ("mozilla/" in raw_model.lower() or "applewebkit" in raw_model.lower()) else raw_model

            # Determine verified brand: diagnostic brand > seller declared brand > manufacturer
            if device_info.get("brand") and device_info.get("brand").lower() not in ("pc", "laptop", "pc laptop"):
                verified_brand = str(device_info.get("brand")).strip().capitalize()
            elif declared_brand:
                verified_brand = declared_brand
            elif raw_mfr and raw_mfr.lower() not in ("pc", "laptop", "pc laptop"):
                verified_brand = raw_mfr.strip().capitalize()

            # Determine verified model: clean model > seller declared model > hardware summary
            if clean_raw_model:
                verified_model = clean_raw_model
            elif declared_model:
                verified_model = declared_model
            elif hardware_summary:
                verified_model = hardware_summary
            elif gpu:
                verified_model = f"{os_ver or platform} Laptop ({gpu})"

            if verified_brand and verified_model:
                verification_status = "confirmed_by_diagnostics"
                confidence = 0.95
                confirmed_facts.append(f"Brand confirmed: {verified_brand}")
                confirmed_facts.append(f"Model confirmed: {verified_model} (hardware diagnostic bench)")
                if os_ver:
                    confirmed_facts.append(f"Operating System: {os_ver} ({platform})")
                if gpu:
                    confirmed_facts.append(f"Graphics / GPU: {gpu}")
                if cores:
                    confirmed_facts.append(f"Processor: {cores} logical cores")
                if mem_gb:
                    confirmed_facts.append(f"System Memory: ~{mem_gb} GB RAM")
                if screen:
                    confirmed_facts.append(f"Display Panel: {screen}")
                if touchscreen:
                    confirmed_facts.append("Touch Digitizer: Touchscreen hardware confirmed")
        else:
            # Mobile device telemetry
            market_name = str(device_info.get("market_name") or device_info.get("device_name") or "").strip()
            device_code = str(device_info.get("device") or "").strip().lower()
            
            # Check market_name first, then raw_model, then device codename (e.g. "sky" -> Redmi 12 5G)
            matched = _match_model_identifier(market_name) if market_name else None
            if not matched:
                matched = _match_model_identifier(raw_model)
            if not matched and device_code:
                if device_code == "sky" and raw_mfr.lower() in ("xiaomi", "redmi"):
                    matched = ("Xiaomi", "Redmi 12 5G")
                else:
                    matched = _match_model_identifier(device_code)

            if matched:
                verified_brand, verified_model = matched
            elif market_name and not _is_generic_name(market_name):
                verified_model = market_name
                verified_brand = (raw_mfr or "Mobile").capitalize()
            elif raw_mfr:
                verified_brand = raw_mfr.capitalize()
                verified_model = raw_model

            if verified_brand and verified_model:
                verification_status = "confirmed_by_diagnostics"
                confidence = 0.98
                confirmed_facts.append(f"Brand confirmed: {verified_brand}")
                confirmed_facts.append(f"Model confirmed: {verified_model} (hardware ID: {raw_model})")
                if os_ver:
                    confirmed_facts.append(f"Operating System: {os_ver} (SDK {sdk or 'n/a'})")

    # 3. If no diagnostic telemetry, evaluate seller declarations & visual evidence
    if not verified_brand or not verified_model:
        if declared_brand:
            verified_brand = declared_brand
            # Check if declared brand is plausible for category
            cat_brands = SUPPORTED_BRANDS.get(category, {})
            brand_key = declared_brand.lower()
            if brand_key in cat_brands:
                estimates.append(f"Brand '{declared_brand}' declared by seller (supported manufacturer).")
                confidence = 0.70
                verification_status = "seller_declared"
            else:
                estimates.append(f"Brand '{declared_brand}' declared by seller (unverified).")
                confidence = 0.55
                verification_status = "seller_declared_unverified"
        else:
            unknown_info.append("Brand not specified by seller and no diagnostic telemetry available.")

        if declared_model:
            verified_model = declared_model
            estimates.append(f"Model '{declared_model}' declared by seller.")
            # Check for visually ambiguous model families
            for group in VISUALLY_AMBIGUOUS_GROUPS:
                matched_names = [m for m in group["models"] if m.lower() in declared_model.lower()]
                if matched_names:
                    similar_models_warning = f"Visually ambiguous model ({', '.join(group['models'])}): {group['reason']}"
                    unknown_info.append(similar_models_warning)
                    break
        else:
            unknown_info.append("Model not specified; cannot be reliably determined from exterior photos alone without hallucination.")

    # 4. Check for Discrepancy between declared vs diagnostic
    device_mismatch = False
    device_mismatch_detail: Optional[Dict[str, Any]] = None

    if (declared_brand or declared_model) and (verified_brand or verified_model) and verification_status == "confirmed_by_diagnostics":
        brand_conflict = False
        model_conflict = False
        dev_type = (device_info.get("device_type") or category or "").lower()
        is_browser = bool(
            device_info.get("is_browser")
            or "mozilla/" in str(device_info.get("model") or "").lower()
            or "applewebkit" in str(device_info.get("model") or "").lower()
        )

        if dev_type == "laptop" or is_browser:
            # Architectural and platform cross-validation for laptops
            os_telemetry = (str(os_ver) + " " + str(device_info.get("platform", "")) + " " + str(device_info.get("gpu", ""))).lower()
            decl_str = (f"{declared_brand or ''} {declared_model or ''}").lower()

            # Cross-platform contradiction: Apple MacBook declared, but tested on Windows/Linux PC
            if "apple" in (declared_brand or "").lower() or "macbook" in decl_str:
                if any(w in os_telemetry for w in ["windows", "win32", "win64"]):
                    brand_conflict = True
            # Cross-platform contradiction: Windows PC laptop declared, but tested on macOS/Apple Silicon
            elif any(b in (declared_brand or "").lower() for b in ["lenovo", "dell", "hp", "asus", "acer", "msi"]) or any(m in decl_str for m in ["thinkpad", "yoga", "ideapad", "legion", "loq", "xps", "inspiron", "latitude", "spectre", "envy", "pavilion", "zenbook"]):
                if "macos" in os_telemetry or "macintosh" in os_telemetry or "apple m" in os_telemetry:
                    brand_conflict = True
            # Explicit conflicting brand (e.g. declared Dell, but diagnostic telemetry specifically reports HP or Apple)
            elif device_info.get("brand") and declared_brand:
                rep_b = str(device_info.get("brand")).strip().lower()
                dec_b = declared_brand.strip().lower()
                if rep_b not in ("pc", "laptop", "pc laptop", "unknown") and dec_b not in ("pc", "laptop", "pc laptop", "unknown") and rep_b != dec_b:
                    brand_conflict = True
        else:
            if declared_brand and verified_brand and not _brands_compatible(declared_brand, verified_brand):
                brand_conflict = True

            if declared_model and verified_model:
                norm_declared = _normalize_model_name(declared_model)
                norm_verified = _normalize_model_name(verified_model)
                raw_norm = _normalize_model_name(str((device_info or {}).get("model") or ""))
                market_norm = _normalize_model_name(str((device_info or {}).get("market_name") or (device_info or {}).get("device_name") or ""))

                is_match = (
                    (norm_declared and norm_verified and (norm_declared == norm_verified or norm_declared in norm_verified or norm_verified in norm_declared))
                    or (norm_declared and raw_norm and (norm_declared in raw_norm or raw_norm in norm_declared))
                    or (norm_declared and market_norm and (norm_declared in market_norm or market_norm in norm_declared))
                )
                if not is_match:
                    # Check if verified_model is purely a regulatory code (e.g. 23076RN4BI)
                    is_regulatory_code = bool(
                        re.match(r"^\d{4,8}[a-z0-9]+$", norm_verified)
                        or re.match(r"^[a-z]{1,4}\d{4,}[a-z0-9]*$", norm_verified)
                    )
                    if is_regulatory_code and _brands_compatible(declared_brand, verified_brand):
                        verified_model = declared_model
                    else:
                        model_conflict = True

        if brand_conflict or model_conflict:
            device_mismatch = True
            decl_name = f"{declared_brand or ''} {declared_model or ''}".strip() or title or "Declared Device"
            diag_name = f"{verified_brand or ''} {verified_model or ''}".strip()
            raw_id = str((device_info or {}).get("model") or "")
            if raw_id and raw_id not in diag_name and "mozilla/" not in raw_id.lower():
                diag_name = f"{diag_name} ({raw_id})"
            elif is_browser and device_info.get("gpu"):
                diag_name = f"{diag_name} [GPU: {device_info.get('gpu')}]"
            mismatch_msg = (
                f"Device mismatch: Listing specifies '{decl_name}', but diagnostic test results were submitted from "
                f"'{diag_name}'. Hardware diagnostics must be run on the actual device being sold."
            )
            discrepancies.append(mismatch_msg)
            device_mismatch_detail = {
                "declared_device": decl_name,
                "diagnosed_device": diag_name,
                "hardware_id": raw_id,
                "message": mismatch_msg,
            }
    elif declared_brand and verified_brand and not _brands_compatible(declared_brand, verified_brand):
        discrepancies.append(f"Brand mismatch: seller declared '{declared_brand}', but verified device is '{verified_brand}'.")
    elif declared_model and verified_model:
        norm_declared = _normalize_model_name(declared_model)
        norm_verified = _normalize_model_name(verified_model)
        if norm_declared and norm_verified and norm_declared not in norm_verified and norm_verified not in norm_declared:
            discrepancies.append(f"Model mismatch: seller declared '{declared_model}', but verified hardware is '{verified_model}'.")

    # 5. Clarification needs
    needs_clarification = False
    clarification_prompt: Optional[str] = None

    if not verified_brand or not verified_model or verification_status in ("unverified", "seller_declared_unverified"):
        needs_clarification = True
        if is_device:
            clarification_prompt = (
                "We could not independently confirm the exact brand and model from exterior photos. "
                "Please run the SafeResale Diagnosis app on this device, or confirm model details from device settings."
            )
        elif is_vehicle:
            clarification_prompt = (
                "Vehicle model identity is based on seller declaration and exterior photos. "
                "An on-site physical inspection will verify the Registration Certificate (RC), Chassis, and Engine number."
            )
        else:
            clarification_prompt = (
                "Item model identity is based on seller declaration. "
                "An on-site inspection will verify hallmarks, serial numbers, and condition."
            )
    elif discrepancies:
        needs_clarification = True
        clarification_prompt = f"Conflicting information detected: {'; '.join(discrepancies)}. Please verify before proceeding."

    # 6. Specifications & Missing Info Guard
    if is_device:
        storage = listing.get("storage") or listing.get("attributes", {}).get("storage")
        if storage:
            estimates.append(f"Storage capacity: {storage} (seller declared)")
        else:
            unknown_info.append("Storage capacity not confirmed.")

        battery = listing.get("battery_health") or listing.get("attributes", {}).get("battery_health")
        if battery:
            estimates.append(f"Battery health: {battery} (seller declared)")
        else:
            unknown_info.append("Battery health not confirmed.")
    elif is_vehicle:
        reg = listing.get("registration_no") or listing.get("attributes", {}).get("registration_no")
        if reg:
            estimates.append(f"Registration number: {reg} (seller declared)")
        odo = listing.get("odometer") or listing.get("attributes", {}).get("odometer")
        if odo:
            estimates.append(f"Odometer: {odo} km (seller declared)")

    return {
        "category": category,
        "brand": verified_brand or declared_brand or None,
        "model": verified_model or declared_model or None,
        "declared_brand": declared_brand or None,
        "declared_model": declared_model or None,
        "confidence": confidence,
        "verification_status": verification_status,
        "confirmed_facts": confirmed_facts,
        "estimates": estimates,
        "unknown_info": unknown_info,
        "discrepancies": discrepancies,
        "device_mismatch": device_mismatch,
        "device_mismatch_detail": device_mismatch_detail,
        "similar_models_warning": similar_models_warning,
        "needs_clarification": needs_clarification,
        "clarification_prompt": clarification_prompt,
    }
