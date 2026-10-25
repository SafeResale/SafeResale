"""Hermetic tests for item identification, AI verification, and reconciliation."""
import pytest
from app.services.item_identification import identify_item
from app.services.ai_reconciliation import reconcile_assessment


def test_item_identification_no_hallucination():
    # Only generic image / title, no verified telemetry
    listing = {"title": "Selling black phone", "category": "mobile"}
    res = identify_item(listing, images=[{"image": "photo1.jpg"}])

    # Must NOT hallucinate a specific model name (e.g. iPhone 15 Pro)
    assert res["verification_status"] == "unverified"
    assert res["brand"] is None
    assert res["model"] is None
    assert res["needs_clarification"] is True
    assert "cannot be reliably determined" in " ".join(res["unknown_info"])


def test_item_identification_distinguishes_visually_similar():
    # User claims iPhone 13; visually ambiguous with iPhone 14
    listing = {"title": "iPhone 13 128GB", "category": "mobile", "brand": "Apple", "model": "iPhone 13"}
    res = identify_item(listing)

    assert res["verification_status"] == "seller_declared"
    assert res["similar_models_warning"] is not None
    assert "iPhone 13" in res["similar_models_warning"]
    assert "iPhone 14" in res["similar_models_warning"]


def test_item_identification_confirmed_by_diagnostics():
    # Paired device supplies hardware diagnostic info
    listing = {"title": "My Pixel", "category": "mobile"}
    diagnostic = {
        "category": "mobile",
        "device": {"model": "Pixel 7 Pro", "manufacturer": "Google", "os_version": "Android 14", "sdk": 34},
    }
    res = identify_item(listing, diagnostic=diagnostic)

    assert res["verification_status"] == "confirmed_by_diagnostics"
    assert res["brand"] == "Google"
    assert res["model"] == "Pixel 7 Pro"
    assert res["confidence"] >= 0.95
    assert any("Pixel 7 Pro" in f for f in res["confirmed_facts"])


def test_reconciliation_distinguishes_visual_vs_hardware_touch():
    # Visual analysis sees a crack, but hardware touch digitizer is 100% passed
    listing = {"title": "iPhone 13", "category": "mobile", "brand": "Apple", "model": "iPhone 13"}
    detections = [
        {"class": "crack", "confidence": 0.85, "image": "front.jpg"}
    ]
    diagnostic = {
        "score": 88,
        "device": {"model": "iPhone14,5", "manufacturer": "Apple"},
        "tests": [
            {"id": "touch", "name": "Touch screen", "status": "passed"},
            {"id": "display", "name": "Display panel", "status": "passed"},
        ],
    }

    report = reconcile_assessment(listing, detections=detections, diagnostic=diagnostic)

    # Distinguishes surface crack from internal hardware digitizer functionality
    assert len(report["visual_condition"]["verified_defects"]) == 1
    assert report["device_health"]["diagnostics_performed"] is True
    assert "Visual surface damage" in report["device_health"]["display_reconciliation"]
    assert "digitizer and touch display hardware are functionally intact" in report["device_health"]["display_reconciliation"]


def test_reconciliation_explicit_when_untested():
    # Device was NOT diagnosed by Diagnosis app
    listing = {"title": "Laptop", "category": "laptop", "brand": "Dell", "model": "XPS 13"}

    report = reconcile_assessment(listing, diagnostic=None)

    # Must explicitly state device has not been tested, NEVER fabricate score
    assert report["device_health"]["diagnostics_performed"] is False
    assert report["device_health"]["score"] is None
    assert "Device has not been tested" in report["device_health"]["status_message"]
    assert "Hardware functionality" in " ".join(report["unverified_claims"])


def test_reconciliation_detects_contradiction_seller_vs_visual():
    listing = {"title": "Pristine Phone", "category": "mobile", "seller_condition": "brand_new"}
    detections = [
        {"class": "dent", "confidence": 0.78, "image": "corner.jpg"},
        {"class": "scratch", "confidence": 0.72, "image": "back.jpg"},
    ]

    report = reconcile_assessment(listing, detections=detections)

    assert len(report["discrepancies"]) > 0
    assert any("Seller claimed 'brand_new'" in disc for disc in report["discrepancies"])
    assert report["needs_clarification"] is True


@pytest.mark.asyncio
async def test_assessment_endpoint(monkeypatch):
    from fastapi.testclient import TestClient
    from app.main import app
    from bson import ObjectId
    from app.core.security import create_access_token

    class MockCol:
        def __init__(self, data=None):
            self.docs = data or []
        async def find_one(self, query=None, sort=None):
            return self.docs[-1] if self.docs else None
        def find(self, query=None):
            class _Cur:
                def __init__(self, d): self.d = d
                async def to_list(self, n=None): return list(self.d)
            return _Cur(self.docs)

    uid = str(ObjectId())
    lid = str(ObjectId())
    mock_listing = {"_id": ObjectId(lid), "seller_id": ObjectId(uid), "title": "Test Device", "category": "mobile", "status": "draft"}
    mock_db = type("DB", (), {
        "listings": MockCol([mock_listing]),
        "diagnostics": MockCol([]),
        "condition_predictions": MockCol([]),
        "listing_images": MockCol([]),
        "detections": MockCol([]),
        "authenticity": MockCol([]),
    })()

    monkeypatch.setattr("app.core.db.get_db", lambda: mock_db)
    monkeypatch.setattr("app.api.verification.get_db", lambda: mock_db)

    token = create_access_token(uid, "user")
    tc = TestClient(app)
    res = tc.get(f"/listings/{lid}/assessment", headers={"Authorization": f"Bearer {token}"})
    assert res.status_code == 200
    data = res.json()
    assert "assessment" in data
    assert data["assessment"]["device_health"]["diagnostics_performed"] is False
    assert "Device has not been tested" in data["assessment"]["device_health"]["status_message"]


def test_device_mismatch_samsung_f15_vs_a35():
    # Listing specifies "Samsung F15" in title
    listing = {"title": "Samsung F15", "category": "mobile", "price": 100000}
    # Diagnosis telemetry returned from Samsung A35 (SM-A356E)
    diagnostic = {
        "category": "mobile",
        "device": {"model": "samsung SM-A356E", "os_version": "Android 16", "sdk": 36},
        "score": 44,
    }

    ident = identify_item(listing, diagnostic=diagnostic)
    assert ident["device_mismatch"] is True
    assert ident["device_mismatch_detail"] is not None
    assert "Samsung F15" in ident["device_mismatch_detail"]["declared_device"]
    assert "Galaxy A35" in ident["device_mismatch_detail"]["diagnosed_device"]
    assert "SM-A356E" in ident["device_mismatch_detail"]["diagnosed_device"]

    report = reconcile_assessment(listing, diagnostic=diagnostic)
    assert report["device_mismatch"] is True
    assert any("Device mismatch" in disc for disc in report["discrepancies"])

    from app.services.decision import decide_with_stops
    req_images = [{"angle": a} for a in ["front", "back", "left", "right", "top", "bottom"]]
    decision = decide_with_stops({"adjusted_score": 15}, listing, req_images, [], diagnostic=diagnostic)
    assert decision["status"] == "review"
    assert any("Device mismatch" in r for r in decision["review_reasons"])
    assert any("Samsung F15" in r and "A35" in r for r in decision["review_reasons"])
    assert any("SafeResale Diagnosis app on the actual" in tip for tip in decision["actionable_tips"])




def test_laptop_browser_diagnostics_lenovo_yoga():
    # Declared listing is a Lenovo Yoga 9i laptop
    listing = {
        "title": "Lenovo Lenovo Yoga 9i (14) - Model 2021",
        "category": "laptop",
        "brand": "Lenovo",
        "model": "Lenovo Yoga 9i (14)",
    }
    # Diagnostics submitted from browser with rich hardware telemetry
    diagnostic = {
        "category": "laptop",
        "score": 95,
        "device": {
            "device_type": "laptop",
            "is_browser": True,
            "brand": "Lenovo",
            "model": "Lenovo Yoga 9i (14)",
            "os": "Windows 10 / 11 (64-bit)",
            "platform": "Windows",
            "gpu": "Intel(R) Iris(R) Xe Graphics",
            "gpu_vendor": "Intel",
            "cores": 8,
            "memory_gb": 16,
            "screen": "1920x1080",
            "touchscreen": True,
            "user_agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            "hardware_summary": "Windows 10 / 11 (64-bit) • Intel(R) Iris(R) Xe Graphics • 8 Cores • 16GB RAM • Touchscreen (1920x1080)",
        },
        "tests": [
            {"id": "keyboard", "name": "Keyboard", "status": "passed"},
            {"id": "display", "name": "Display panel", "status": "passed"},
            {"id": "battery", "name": "Battery", "status": "passed"},
        ],
    }

    ident = identify_item(listing, diagnostic=diagnostic)
    # Must NOT report device mismatch or mistakenly identify as Apple
    assert ident["device_mismatch"] is False
    assert ident["brand"] == "Lenovo"
    assert "Yoga" in ident["model"]
    assert ident["verification_status"] == "confirmed_by_diagnostics"
    assert any("Intel(R) Iris(R) Xe Graphics" in f for f in ident["confirmed_facts"])
    assert any("8 logical cores" in f for f in ident["confirmed_facts"])
    assert any("Touchscreen" in f for f in ident["confirmed_facts"])

    report = reconcile_assessment(listing, diagnostic=diagnostic)
    assert report["device_mismatch"] is False
    assert not any("Device mismatch" in disc for disc in report["discrepancies"])
    assert not any("Apple" in disc for disc in report["discrepancies"])


def test_laptop_browser_diagnostics_raw_user_agent_no_apple():
    # Legacy browser submission where model field contained raw User-Agent
    listing = {
        "title": "Lenovo Yoga 9i",
        "category": "laptop",
        "brand": "Lenovo",
        "model": "Yoga 9i",
    }
    diagnostic = {
        "category": "laptop",
        "score": 90,
        "device": {
            "device_type": "laptop",
            "model": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            "platform": "Win32",
        },
    }

    ident = identify_item(listing, diagnostic=diagnostic)
    assert ident["device_mismatch"] is False
    assert ident["brand"] == "Lenovo"
    assert ident["brand"] != "Apple"


def test_laptop_real_cross_platform_mismatch():
    # Seller listed Apple MacBook, but diagnostics ran on a Windows PC
    listing = {
        "title": "Apple MacBook Pro M2",
        "category": "laptop",
        "brand": "Apple",
        "model": "MacBook Pro 14",
    }
    diagnostic = {
        "category": "laptop",
        "score": 85,
        "device": {
            "device_type": "laptop",
            "is_browser": True,
            "brand": "PC Laptop",
            "os": "Windows 10 / 11 (64-bit)",
            "platform": "Windows",
            "gpu": "Intel(R) Iris(R) Xe Graphics",
        },
    }

    ident = identify_item(listing, diagnostic=diagnostic)
    assert ident["device_mismatch"] is True
    assert ident["device_mismatch_detail"] is not None
    assert "Apple" in ident["device_mismatch_detail"]["declared_device"]
    assert any("Device mismatch" in d for d in ident["discrepancies"])


def test_xiaomi_redmi_regulatory_model_identification():
    # Xiaomi Redmi 12 5G (regulatory model 23076RN4BI, brand Redmi, codename sky)
    listing = {"title": "redmi 12 5g", "brand": "Xiaomi", "model": "Redmi 12 5G", "category": "mobile"}
    diagnostic = {
        "category": "mobile",
        "device": {
            "model": "Xiaomi 23076RN4BI",
            "manufacturer": "Xiaomi",
            "brand": "Redmi",
            "device": "sky",
            "os_version": "Android 14",
            "sdk": 34,
        },
    }
    res = identify_item(listing, diagnostic=diagnostic)
    assert res["verification_status"] == "confirmed_by_diagnostics"
    assert res["brand"] == "Xiaomi"
    assert res["model"] == "Redmi 12 5G"
    assert res["device_mismatch"] is False
    assert len(res["discrepancies"]) == 0
