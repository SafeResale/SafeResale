"""Decision engine — hard stops + bands + badge per 02-requirements.md R-DECISION."""

from app.core.listing_status import REQUIRED_ANGLES


def repeated_views(images: list[dict]) -> bool:
    """Flag nearly identical framing across most required views for review."""
    from pathlib import Path
    from PIL import Image, ImageChops, ImageStat
    from app.core.storage import storage

    root = Path(storage.base).resolve()
    keys = {im.get("angle"): im.get("stored_key") for im in images}
    views = []
    for angle in sorted(REQUIRED_ANGLES):
        key = keys.get(angle)
        if not key:
            continue
        try:
            path = (root / key).resolve()
            if not path.is_relative_to(root):
                continue
            with Image.open(path) as photo:
                photo.draft("RGB", (96, 96))
                views.append(photo.convert("RGB").resize((48, 48)))
        except (OSError, ValueError, Image.DecompressionBombError):
            continue
    # Allow similar side profiles. Require four matches including the reference.
    return any(sum(max(ImageStat.Stat(ImageChops.difference(ref, view)).rms) <= 5
                   for view in views) >= 4 for ref in views)


def hard_stops(listing: dict, images: list[dict], detections: list[dict], visual_analysis: dict | None = None) -> list[dict]:
    stops = []
    # missing required angles: the six canonical faces are mandatory, the two
    # 45° angles are optional bonus coverage (front_45 / back_45 do not count
    # towards the requirement, so a 6-angle capture is complete).
    required_angles = REQUIRED_ANGLES
    angles = {img.get("angle") for img in images}
    covered = angles & required_angles
    if len(covered) < len(required_angles):
        stops.append({"code": "HARD_MISSING_ANGLES", "level": "danger", "message": f"Only {len(covered)}/6 required angles captured (45° optional)"})
    # duplicate photos across angles: only byte-identical frames (same sha256
    # content hash) are real duplicates. Different sides/angles never collide,
    # so this cannot false-positive on a full 8-angle capture set.
    seen = set()
    for img in images:
        h = img.get("sha256")
        if not h:
            continue
        if h in seen:
            stops.append({"code": "HARD_DUPLICATE_IMAGES", "level": "danger", "message": "Duplicate images detected"})
            break
        seen.add(h)
    # critical defect (water_damage high confidence)
    for d in detections:
        if d.get("class") == "water_damage" and float(d.get("confidence",0)) > 0.7:
            stops.append({"code": "HARD_CRITICAL_DEFECT", "level": "danger", "message": "Critical water damage detected"})
            break
    # invalid metadata: price 0 or year out of range
    price = listing.get("price")
    if price is not None and (float(price) <= 0 or float(price) > 10_000_000):
        stops.append({"code": "HARD_INVALID_PRICE", "level": "danger", "message": "Price out of sane bounds"})
    year = listing.get("attributes", {}).get("year") or listing.get("year")
    if year is not None:
        try:
            y = int(year)
            if y < 1990 or y > 2030:
                stops.append({"code": "HARD_INVALID_YEAR", "level": "danger", "message": f"Year {y} invalid"})
        except: pass

    # AI Visual & Vehicle Consistency Checks
    cat = str(listing.get("category") or "").lower().strip()
    is_veh_cat = any(v in cat for v in ("bike", "car", "vehicle", "scooter", "motorcycle", "auto"))

    if visual_analysis and visual_analysis.get("status") == "classified" and float(visual_analysis.get("confidence") or 0) >= 0.5:
        is_veh = bool(visual_analysis.get("is_vehicle"))
        det_cat = str(visual_analysis.get("detected_category") or "other").lower().strip()
        veh_type = str(visual_analysis.get("vehicle_type") or "none").lower().strip()
        desc = str(visual_analysis.get("visual_description") or "").strip()

        if is_veh_cat:
            if not is_veh:
                desc_snip = f" ({desc[:120]})" if desc else ""
                stops.append({
                    "code": "HARD_NOT_A_VEHICLE",
                    "level": "danger",
                    "message": f"Uploaded photos do not depict a vehicle (detected: {det_cat}{desc_snip}). Authentic vehicle photos are required.",
                })
            elif cat == "car" and veh_type in ("motorcycle", "scooter", "bike"):
                stops.append({
                    "code": "HARD_VEHICLE_CATEGORY_MISMATCH",
                    "level": "danger",
                    "message": f"Uploaded photos depict a two-wheeler ({veh_type}), which does not match listing category 'car'.",
                })
            elif cat == "bike" and veh_type == "car":
                stops.append({
                    "code": "HARD_VEHICLE_CATEGORY_MISMATCH",
                    "level": "danger",
                    "message": f"Uploaded photos depict a car/four-wheeler, which does not match listing category 'bike'.",
                })
        else:
            if is_veh:
                stops.append({
                    "code": "HARD_CATEGORY_IMAGE_MISMATCH",
                    "level": "danger",
                    "message": f"Uploaded photos depict a vehicle ({veh_type}), which does not match listing category '{cat}'.",
                })

    # Parivahan RC vs Listing Details Cross-Validation
    if is_veh_cat:
        rc_ver = listing.get("rc_verification") or {}
        rc_data = rc_ver.get("rc_data") or listing.get("compliance") or {}
        veh_spec = rc_data.get("vehicle", {}) if isinstance(rc_data, dict) else {}
        rc_class = str(veh_spec.get("class") or "").upper()
        rc_maker = str(veh_spec.get("maker") or rc_data.get("maker") or "").upper()
        rc_model = str(veh_spec.get("model") or rc_data.get("model") or "").upper()

        if rc_class:
            is_two_wheeler_rc = any(k in rc_class for k in ("2WN", "SCOOTER", "M-CYCLE", "TWO WHEELER", "MOTORCYCLE"))
            is_four_wheeler_rc = any(k in rc_class for k in ("LMV", "MOTOR CAR", "CAR", "FOUR WHEELER", "4WN"))

            if cat == "car" and is_two_wheeler_rc:
                stops.append({
                    "code": "HARD_RC_CATEGORY_MISMATCH",
                    "level": "danger",
                    "message": f"Parivahan RC registration ({rc_class}) is a two-wheeler, which conflicts with listing category 'car'.",
                })
            elif cat == "bike" and is_four_wheeler_rc:
                stops.append({
                    "code": "HARD_RC_CATEGORY_MISMATCH",
                    "level": "danger",
                    "message": f"Parivahan RC registration ({rc_class}) is a four-wheeler/car, which conflicts with listing category 'bike'.",
                })

            if visual_analysis and visual_analysis.get("status") == "classified" and float(visual_analysis.get("confidence") or 0) >= 0.5:
                if is_two_wheeler_rc and visual_analysis.get("vehicle_type") == "car":
                    stops.append({
                        "code": "HARD_VISUAL_RC_MISMATCH",
                        "level": "danger",
                        "message": f"Uploaded photos show a car, but Parivahan registration is for a two-wheeler ({rc_maker} {rc_model}).",
                    })
                elif is_four_wheeler_rc and visual_analysis.get("vehicle_type") in ("motorcycle", "scooter"):
                    stops.append({
                        "code": "HARD_VISUAL_RC_MISMATCH",
                        "level": "danger",
                        "message": f"Uploaded photos show a two-wheeler, but Parivahan registration is for a car ({rc_maker} {rc_model}).",
                    })

        decl_brand = str(listing.get("brand") or "").strip().upper()
        decl_title = str(listing.get("title") or "").strip().upper()

        if rc_maker:
            major_brands = ["MARUTI", "SUZUKI", "HONDA", "HYUNDAI", "TATA", "TOYOTA", "MAHINDRA", "BAJAJ", "TVS", "YAMAHA", "ROYAL ENFIELD", "KTM", "HERO"]
            conflict = False
            for b in major_brands:
                in_decl = (b in decl_brand) or (b in decl_title)
                in_rc = (b in rc_maker) or (b in rc_model)
                if in_decl and not in_rc:
                    conflict = True
                    break
            if conflict:
                stops.append({
                    "code": "HARD_VEHICLE_DATA_MISMATCH",
                    "level": "danger",
                    "message": f"Declared vehicle brand/model ({decl_brand or decl_title}) contradicts Parivahan official RC record ({rc_maker} {rc_model}).",
                })

    return stops

def badge_for(decision_status: str, listing_status: str) -> str:
    if decision_status == "approved" and listing_status == "published":
        return "verified"
    if decision_status == "review":
        return "review_pending"
    if listing_status == "inspection_pending":
        return "inspection_pending"
    return "restricted"

def decide_with_stops(
    risk: dict,
    listing: dict,
    images: list[dict],
    detections: list[dict],
    diagnostic: dict | None = None,
    visual_analysis: dict | None = None,
    similar_views: bool = False,
) -> dict:
    from app.services.risk import decide as risk_decide
    from app.services.item_identification import identify_item

    cat = str(listing.get("category") or "").lower().strip()
    is_device = cat in ("mobile", "laptop", "tablet", "phone", "smartphone")

    stops = hard_stops(listing, images, detections, visual_analysis=visual_analysis)
    if stops:
        stop_msgs = []
        actionable_tips = []
        for s in stops:
            code = s.get("code")
            msg = s.get("message")
            if code == "HARD_NOT_A_VEHICLE":
                stop_msgs.append(msg or "Uploaded photos do not depict a vehicle.")
                actionable_tips.append("Upload authentic, clear photos of the actual vehicle showing all 6 required angles. Do not upload photos of other objects or interiors.")
            elif code == "HARD_VEHICLE_CATEGORY_MISMATCH":
                stop_msgs.append(msg or "Uploaded photos do not match the listing vehicle category.")
                actionable_tips.append("Update the listing category to match the vehicle shown in your photos, or upload photos of the correct vehicle.")
            elif code == "HARD_CATEGORY_IMAGE_MISMATCH":
                stop_msgs.append(msg or "Uploaded photos do not match the listing category.")
                actionable_tips.append(f"Upload authentic photos of the actual {cat} you are selling.")
            elif code == "HARD_RC_CATEGORY_MISMATCH":
                stop_msgs.append(msg or "Registration certificate category conflicts with listing category.")
                actionable_tips.append("Ensure the entered registration number corresponds to the correct vehicle category (car vs bike).")
            elif code == "HARD_VEHICLE_DATA_MISMATCH":
                stop_msgs.append(msg or "Declared vehicle brand/model contradicts Parivahan official RC records.")
                actionable_tips.append("Update the listing title, brand, and model to match the vehicle on the official Parivahan registration certificate.")
            elif code == "HARD_VISUAL_RC_MISMATCH":
                stop_msgs.append(msg or "Uploaded vehicle photos conflict with registration certificate records.")
                actionable_tips.append("Upload photos of the vehicle matching the registration certificate, or check that you entered the correct plate number.")
            elif code == "HARD_DUPLICATE_IMAGES":
                stop_msgs.append("Duplicate images detected across required photo angles.")
                actionable_tips.append("Re-take distinct photos showing each angle of the actual item (front, back, left, right, top, bottom). Do not reuse the same photo for multiple angles.")
            elif code == "HARD_CRITICAL_DEFECT":
                stop_msgs.append("Critical defect detected (e.g. severe liquid ingress or structural crack).")
                actionable_tips.append("Items with critical defects cannot pass automated certification. Request an on-site physical inspection for certified evaluation.")
            elif code == "HARD_INVALID_PRICE":
                stop_msgs.append("Listing price is invalid or outside realistic range.")
                actionable_tips.append("Update the listing price with a valid amount greater than 0.")
            elif code == "HARD_INVALID_YEAR":
                stop_msgs.append("Model year is outside realistic range.")
                actionable_tips.append("Update the manufacturing year in listing details.")
            else:
                stop_msgs.append(msg or "Verification stop triggered.")
                actionable_tips.append("Please resolve the flagged verification requirements to proceed.")

        return {
            "status": "blocked",
            "reason_code": stops[0]["code"],
            "reasons": stops,
            "hard_stops": stops,
            "review_reasons": stop_msgs,
            "actionable_tips": actionable_tips,
        }
    base = dict(risk_decide(risk))
    base["hard_stops"] = stops

    # Generate transparent human-readable explanations of why the listing is in review
    review_reasons = []
    actionable_tips = []

    phys = risk.get("physical_risk") or {}
    diag = risk.get("diagnostic_risk") or {}
    behav = risk.get("behavioral_risk") or {}

    # 1. Device Hardware Mismatch check (only for electronic devices)
    has_device_mismatch = False
    if is_device and diagnostic and isinstance(diagnostic, dict) and diagnostic.get("device"):
        try:
            ident = identify_item(listing, images=images, detections=detections, diagnostic=diagnostic)
            if ident.get("device_mismatch"):
                has_device_mismatch = True
                mismatch_info = ident.get("device_mismatch_detail") or {}
                decl = mismatch_info.get("declared_device") or listing.get("title") or "declared model"
                diag_dev = mismatch_info.get("diagnosed_device") or "different model"
                msg = mismatch_info.get("message") or f"Device mismatch: Listing specifies '{decl}', but diagnostic test results were submitted from a '{diag_dev}'."
                review_reasons.append(msg)
                actionable_tips.append(f"Run the SafeResale Diagnosis app on the actual {decl} to submit authentic test results, or update your listing title and model to {diag_dev}.")
        except Exception:
            pass

    # 2. Price anomaly check
    if behav.get("score", 0) >= 35 or "price_anomaly" in behav.get("basis", []):
        price = listing.get("price")
        title = listing.get("title") or "this device"
        if price:
            review_reasons.append(f"Listed price (₹{price:,.0f}) is significantly higher than typical market rates for {title}.")
        else:
            review_reasons.append("Listed price deviates significantly from typical market rates.")
        actionable_tips.append("Adjust price closer to market value to lower behavioral risk.")

    # 3. Diagnostic checks (only applicable to devices)
    if is_device and (diagnostic or {}).get("report_version") == "2.0":
        metrics = diagnostic.get("metrics") or {}
        failed = int(metrics.get("failed", 0))
        unchecked = int(metrics.get("skipped", 0)) + int(metrics.get("permission_required", 0))
        if failed:
            review_reasons.append(f"Hardware checks with issues: {failed}.")
        if unchecked:
            review_reasons.append(f"Hardware checks left unconfirmed: {unchecked}.")
            actionable_tips.append("Complete skipped checks and allow the required permissions.")
    elif is_device and (diag.get("score", 0) >= 25 or (diag.get("basis") and diag.get("basis") != ["not_applicable"])):
        diag_items = []
        for b in diag.get("basis", []):
            if b == "touch":
                t_obj = next((t for t in (diagnostic.get("tests") or []) if t.get("id") == "touch"), None)
                cov = (t_obj.get("meta") or {}).get("covered_pct") if t_obj else None
                if cov is not None and cov > 0:
                    diag_items.append(f"Touch screen coverage was {cov}% (full screen coverage recommended)")
                else:
                    diag_items.append("Touch screen digitizer test was incomplete")
            elif b == "wifi":
                diag_items.append("Wi-Fi was disconnected (please turn on Wi-Fi in settings)")
            elif b == "bluetooth":
                diag_items.append("Bluetooth was disabled (please turn on Bluetooth in settings)")
            elif b == "gps":
                diag_items.append("Location/GPS was turned off (please turn on Location in settings)")
            elif b in ("battery", "battery_health"):
                diag_items.append("Battery health check failed")
            elif b == "camera":
                diag_items.append("Camera test failed")
            elif b == "skipped":
                diag_items.append("Hardware diagnostics were skipped")
            elif b != "no_tests":
                diag_items.append(f"{b} check failed")
        if diag_items:
            review_reasons.append(f"Hardware diagnostics incomplete: {'; '.join(diag_items)}.")
            actionable_tips.append("Turn on Wi-Fi and Bluetooth in quick settings and complete the full-screen touch test to verify hardware.")

    # 4. Physical / visual defects
    if phys.get("score", 0) >= 35:
        defects = [d for d in phys.get("basis", []) if d != "no_defects"]
        if defects:
            review_reasons.append(f"Visual analysis identified potential cosmetic defects: {', '.join(defects)}.")

    if similar_views and base.get("status") != "blocked":
        base.update(status="review", reason_code="REVIEW_SIMILAR_ANGLES")
        review_reasons.append("Several required photos appear to show the same view.")
        actionable_tips.append("Retake each side of the item from a different angle in good light.")

    # Device mismatch forces review even if composite risk was somehow low
    if has_device_mismatch:
        base["status"] = "review"
        base["reason_code"] = "REVIEW_DEVICE_MISMATCH"

    if base.get("status") == "review":
        if not review_reasons:
            s = risk.get("adjusted_score", 0)
            review_reasons.append(f"Composite risk score ({s}/100) requires verification review before public listing.")
        actionable_tips.append("Your listing stays private until the review is complete.")
        base["review_reasons"] = review_reasons
        base["actionable_tips"] = actionable_tips
        base["reasons"] = [{"code": "review_factor", "level": "warn", "message": r} for r in review_reasons]
    elif base.get("status") == "approved":
        base["review_reasons"] = []
        base["actionable_tips"] = ["Listing verified and ready for publication."]

    return base
