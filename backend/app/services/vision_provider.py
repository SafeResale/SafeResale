"""Configured vision providers. Real mode never silently substitutes synthetic results."""
from typing import List

class StubProvider:
    def simulated(self) -> bool:
        return True
    def detect_defects(self, images: List[dict]):
        return [{"image": im.get("image",""), "detections": [], "simulated": True} for im in images]
    def classify_condition(self, images: List[dict]):
        return {"label": "Good", "probabilities": {"Good": 1.0}, "simulated": True, "model_version": "stub-1.0"}


class WslVisionProvider:
    """Runs the trained YOLO (M1) + condition classifier (M2) inside WSL.

    The backend (Windows) sends the stored image paths to ml/bridge/analyze.py
    in the WSL ML venv, which loads the real checkpoint and returns detections.
    Both methods share one subprocess call per listing (cached).
    """
    def __init__(self, weights: str = ""):
        self.weights = weights
        self._cache = None

    def simulated(self) -> bool:
        return False

    def _run(self, images: List[dict]) -> dict:
        if self._cache is not None:
            return self._cache
        from app.services import wsl
        from app.core.storage import storage
        payload_images = []
        for im in images:
            key = im.get("image") or im.get("path") or im.get("source") or ""
            payload_images.append({
                "image": wsl.to_mnt((storage.base / key).resolve()),
                "image_id": im.get("image_id") or key,
            })
        res = wsl.run_bridge("analyze.py", {"images": payload_images, "weights": self.weights}, timeout=300)
        if not res.get("ok"):
            raise RuntimeError(res.get("error") or "WSL vision failed")
        self._cache = res
        return res

    def detect_defects(self, images: List[dict]) -> List[dict]:
        res = self._run(images)
        out = []
        for entry in res.get("detections", []):
            e = dict(entry)
            e["image"] = e.get("image_id") or entry.get("image", "")
            out.append(e)
        return out

    def classify_condition(self, images: List[dict]) -> dict:
        res = self._run(images)
        if not res.get("condition"):
            raise RuntimeError("No condition returned")
        return res["condition"]

    def model_versions(self):
        return (self._cache or {}).get("model_versions") or {}


def get_provider():
    from app.core.config import settings
    mode = settings.vision_provider.strip().lower()
    if mode == "stub":
        return StubProvider()
    if mode != "real":
        raise ValueError("Unknown vision provider")
    import os
    from pathlib import Path
    weights = settings.ml_weights_dir or os.getenv("M1_WEIGHTS", "")
    if weights and Path(weights).is_dir():
        from app.services.onnx_vision import OnnxVisionProvider
        return OnnxVisionProvider(weights)
    if weights and Path(weights).is_file():
        import sys
        scripts = Path(__file__).resolve().parents[3] / "ml" / "m1_defect_detection" / "scripts"
        if str(scripts) not in sys.path:
            sys.path.insert(0, str(scripts))
        from vision_provider import YoloClipNimProvider
        return YoloClipNimProvider(weights=weights)
    if os.name == "nt":
        return WslVisionProvider(weights=weights)
    raise RuntimeError("Set ML_WEIGHTS_DIR to the directory containing the exported models")
