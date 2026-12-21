import os

import numpy as np
import pytest
from PIL import Image

from app.core.config import settings
from app.services.onnx_vision import _detect, grade
from app.services.vision_provider import get_provider


def test_no_simulation_when_models_are_missing(monkeypatch, tmp_path):
    monkeypatch.setattr(settings, "vision_provider", "real")
    monkeypatch.setattr(settings, "ml_weights_dir", str(tmp_path))
    with pytest.raises(FileNotFoundError):
        get_provider()


def test_detector_restores_coordinates_and_suppresses_overlaps():
    class Session:
        def run(self, outputs, inputs):
            assert inputs["images"].shape == (1, 3, 640, 640)
            rows = np.zeros((1, 12, 3), dtype=np.float32)
            rows[0, :4, :] = np.array([320, 320, 160, 80])[:, None]
            rows[0, 7, :] = [0.95, 0.8, 0.1]
            return [rows]

    boxes = _detect(Session(), Image.new("RGB", (1280, 640)))
    assert len(boxes) == 1 and boxes[0]["bbox"] == [480, 240, 800, 400]
    assert grade([{"detections": boxes}])["label"] == "Defective"
    assert grade([{"detections": []}])["score"] == 100


@pytest.mark.skipif(not os.getenv("TEST_VISION_DIR"), reason="Needs exported weights")
def test_exported_models(monkeypatch, tmp_path):
    from app.core.storage import storage
    monkeypatch.setattr(settings, "vision_provider", "real")
    monkeypatch.setattr(settings, "ml_weights_dir", os.environ["TEST_VISION_DIR"])
    monkeypatch.setattr(storage, "base", tmp_path)
    Image.new("RGB", (640, 360), "gray").save(tmp_path / "image.jpg")
    photos, condition, auth = get_provider().analyze([{"image": "image.jpg", "image_id": "one"}])
    assert len(photos) == len(auth) == 1
    assert 0 <= auth[0]["ai_generated_prob"] <= 1
    assert all(row["simulated"] is False for row in [photos[0], condition, auth[0]])
