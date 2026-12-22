"""Score-flow unit tests (no DB): upload-key guards, diagnostics normalization,
diagnostic risk honoring unsupported/unavailable (R-DIAG-02)."""
from app.api.uploads import _is_safe_key, _safe_filename
from app.api.verification import _normalize_diag_tests
from app.services.risk import diagnostic_risk


def test_safe_key_rejects_traversal():
    assert not _is_safe_key("../../etc/passwd")
    assert not _is_safe_key("/abs/path.jpg")
    assert not _is_safe_key("")
    assert not _is_safe_key("x" * 300)
    assert _is_safe_key("64f0/front_ab12_photo.jpg")


def test_safe_filename_strips_dirs():
    assert _safe_filename("../../x.png") == "x.png"
    assert _safe_filename("my photo!.jpg") == "my_photo_.jpg"


def test_normalize_marks_passed_and_coerces_status():
    tests = _normalize_diag_tests([
        {"id": "battery", "status": "passed", "value": 82},
        {"id": "wifi", "status": "bogus"},
        {"id": "gps", "status": "unsupported"},
        "not-a-dict",
    ])
    assert len(tests) == 3
    by_id = {t["id"]: t for t in tests}
    assert by_id["battery"]["passed"] is True
    assert by_id["wifi"]["status"] == "skipped" and by_id["wifi"]["passed"] is False
    assert by_id["gps"]["status"] == "unsupported" and by_id["gps"]["passed"] is False


def test_diagnostic_risk_all_pass_is_zero():
    diag = {"skipped": False, "tests": [
        {"id": "battery", "status": "passed", "passed": True},
        {"id": "wifi", "status": "passed", "passed": True},
    ]}
    r = diagnostic_risk(diag)
    assert r["score"] == 0


def test_diagnostic_risk_ignores_unsupported():
    diag = {"skipped": False, "tests": [
        {"id": "battery", "status": "passed", "passed": True},
        {"id": "gps", "status": "unsupported", "passed": False},
        {"id": "sensor_x", "status": "unavailable", "passed": False},
    ]}
    r = diagnostic_risk(diag)
    assert r["score"] == 0  # unsupported/unavailable are not strikes


def test_diagnostic_risk_counts_failed_and_skipped():
    diag = {"skipped": False, "tests": [
        {"id": "battery", "status": "failed", "passed": False},
        {"id": "wifi", "status": "skipped", "passed": False},
        {"id": "camera", "status": "passed", "passed": True},
    ]}
    r = diagnostic_risk(diag)
    assert r["score"] == 44
    assert set(r["basis"]) == {"battery", "wifi"}


def test_handheld_weights_and_listing_risk():
    from app.services.diagnostics import compute_diagnostics, HANDHELD
    assert len(HANDHELD) == 20 and round(sum(HANDHELD.values()), 6) == 1
    for category in ("mobile", "phone", "smartphone", "tablet"):
        tests = [{"id": key, "status": "passed"} for key in HANDHELD]
        tests.append({"id": "sys_functional", "status": "failed"})
        report = {"category": category, "tests": tests}
        scored = compute_diagnostics(report)
        assert scored["score"] == 100 and scored["report_version"] == "2.0"
        assert diagnostic_risk(scored)["score"] == 0
        for key, points in HANDHELD.items():
            tests.append({"id": key, "status": "failed"})
            scored = compute_diagnostics(report)
            assert scored["score"] == round(100 - points * 100)
            assert diagnostic_risk(scored)["score"] == round(points * 100)
            assert scored["metrics"]["failed"] == 1
            tests.pop()


def test_handheld_missing_denied_unsupported_and_legacy_display():
    from app.services.diagnostics import compute_diagnostics, HANDHELD
    tests = [{"id": key, "status": "passed"} for key in HANDHELD
             if key not in ("sys_display", "front_camera", "vibration", "buttons")]
    tests.extend([{"id": "display", "status": "passed"},
                  {"id": "vibration", "status": "unsupported"},
                  {"id": "front_camera", "status": "permission_required"}])
    result = compute_diagnostics({"tests": tests, "category": "tablet"})
    assert result["score"] == round(8700 / 97, 1)
    assert result["metrics"]["skipped"] == 1
    assert result["metrics"]["permission_required"] == 1
    assert result["metrics"]["unsupported"] == 1


def test_similar_views_flagged_for_review_without_blocking_distinct_photos(tmp_path, monkeypatch):
    from PIL import Image
    from app.services.decision import repeated_views, decide_with_stops
    from app.core.storage import storage
    from app.core.listing_status import REQUIRED_ANGLES
    monkeypatch.setattr(storage, "base", tmp_path)
    images = []
    for idx, angle in enumerate(sorted(REQUIRED_ANGLES)):
        key = angle + ".jpg"
        Image.new("RGB", (96, 96), (idx * 36, 10, 20)).save(tmp_path / key)
        images.append({"stored_key": key, "angle": angle})
    assert not repeated_views(images)
    for idx, image in enumerate(images[:4]):
        Image.new("RGB", (96, 96), (idx, 10, 20)).save(tmp_path / image["stored_key"])
    assert repeated_views(images)
    result = decide_with_stops({"adjusted_score": 8}, {"category": "mobile", "price": 100},
                               images, [], similar_views=True)
    assert result["status"] == "review"
    assert result["reason_code"] == "REVIEW_SIMILAR_ANGLES"


def test_review_never_claims_approval():
    from app.services.decision import badge_for
    assert badge_for("review", "draft") == "review_pending"
