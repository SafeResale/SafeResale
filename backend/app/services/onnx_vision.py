"""CPU inference for the SafeResale YOLO11n checkpoint and M3 ViT."""
import ast
import hashlib
from functools import lru_cache
from pathlib import Path
from threading import Lock

import numpy as np
from PIL import Image, ImageOps

from app.core.storage import storage
from app.services.m3_authenticity import AuthenticityResult, DEFAULT_THRESHOLD, _decide
from app.services.risk import SEVERITY

DETECTOR = "improved-yolo11n-4"
AUTH = "dima806/ai_vs_human_generated_image_detection-int8"
CLASSES = ("scratch", "crack", "dent", "screen_damage", "glass_damage", "rust", "corrosion", "water_damage")
_lock = Lock()


@lru_cache(maxsize=1)
def _sessions(directory):
    import onnxruntime as ort
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    options.inter_op_num_threads = 1
    options.enable_cpu_mem_arena = False
    options.enable_mem_pattern = False
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC

    def load(filename):
        expected = {
            "yolo11n-4.onnx": "b057105a42cf0373f491088a2247b006f5ab73b617a6e175adeb67c4d9253b36",
            "auth-linear.onnx": "03ec9374df76fea778ff207a8a437505c85d3c77b07e6cd3057e261150d70c5d",
        }
        checksum = hashlib.sha256()
        with (Path(directory) / filename).open("rb") as data:
            for chunk in iter(lambda: data.read(1024 * 1024), b""):
                checksum.update(chunk)
        if checksum.hexdigest() != expected[filename]:
            raise ValueError("Unexpected model checksum")
        return ort.InferenceSession(str(Path(directory) / filename), options, providers=["CPUExecutionProvider"])

    detector = load("yolo11n-4.onnx")
    names = ast.literal_eval(detector.get_modelmeta().custom_metadata_map["names"])
    if tuple(names[i] for i in range(len(names))) != CLASSES:
        raise ValueError("Wrong detector class map")
    return detector, load("auth-linear.onnx")


def _tensor(image):
    return np.asarray(image, dtype=np.float32).transpose(2, 0, 1)[None] / 255.0


def _detect(session, image):
    w, h = image.size
    scale = 640 / max(w, h)
    size = (max(1, round(w * scale)), max(1, round(h * scale)))
    x, y = ((640 - n) // 2 for n in size)
    padded = Image.new("RGB", (640, 640), (114, 114, 114))
    padded.paste(image.resize(size, Image.Resampling.BILINEAR), (x, y))
    rows = session.run(None, {"images": _tensor(padded)})[0][0].T
    scores = rows[:, 4:].max(axis=1)
    ids = np.flatnonzero(scores >= 0.25)
    ids = ids[scores[ids].argsort()[::-1]]
    labels = rows[:, 4:].argmax(axis=1)
    centers = rows[:, :2] - [x, y]
    half = rows[:, 2:4] / 2
    boxes = np.hstack((centers - half, centers + half)) / scale
    boxes = boxes.clip(0, [w, h, w, h])
    areas = np.prod(boxes[:, 2:] - boxes[:, :2], axis=1)
    out = []
    while ids.size and len(out) < 300:
        i, ids = ids[0], ids[1:]
        box = boxes[i]
        if areas[i] <= 0:
            continue
        conf = float(scores[i])
        out.append({"class": CLASSES[labels[i]], "conf": conf, "confidence": conf, "bbox": box.tolist()})
        overlap = np.minimum(box[2:], boxes[ids, 2:]) - np.maximum(box[:2], boxes[ids, :2])
        intersection = np.prod(overlap.clip(min=0), axis=1)
        iou = intersection / (areas[i] + areas[ids] - intersection)
        ids = ids[(labels[ids] != labels[i]) | (iou <= 0.7)]
    return out


def grade(detections):
    # Same worst-defect severity rule as YoloClipNimProvider.classify_condition.
    penalty = max((SEVERITY[d["class"]] * d["confidence"]
                   for photo in detections for d in photo["detections"]), default=0)
    score = max(0, 100 - penalty)
    label = "Good" if score >= 85 else "Moderate" if score >= 50 else "Defective"
    return {"label": label, "class": label.lower(), "score": round(score, 1),
            "model_version": DETECTOR + "-severity", "detector_version": DETECTOR, "simulated": False}


class OnnxVisionProvider:
    def __init__(self, directory):
        with _lock:
            self.detector, self.auth = _sessions(directory)

    def simulated(self):
        return False

    def name(self):
        return "real"

    def model_versions(self):
        return {"detector": DETECTOR, "classifier": DETECTOR + "-severity", "authenticity": AUTH}

    def analyze(self, images):
        if not images:
            raise ValueError("No photos to verify")
        photos, authenticity = [], []
        base = storage.base.resolve()
        with _lock:
            for entry in images:
                path = (base / entry["image"]).resolve()
                if not path.is_relative_to(base):
                    raise ValueError("Invalid photo path")
                with Image.open(path) as raw:
                    if raw.width * raw.height > 36000000:
                        raise ValueError("Photo exceeds pixel limit")
                    raw.draft("RGB", (1280, 1280))
                    image = ImageOps.exif_transpose(raw).convert("RGB")
                photos.append({"image": entry["image_id"], "detections": _detect(self.detector, image),
                               "simulated": False, "model_version": DETECTOR})
                pixels = _tensor(image.resize((224, 224), Image.Resampling.BILINEAR)) * 2 - 1
                logits = self.auth.run(None, {"pixel_values": pixels})[0][0]
                probs = np.exp(logits - logits.max())
                ai = float(probs[1] / probs.sum())
                authenticity.append(AuthenticityResult(path.name, ai, 1 - ai, _decide(ai, DEFAULT_THRESHOLD),
                                                       DEFAULT_THRESHOLD, AUTH).to_dict())
        return photos, grade(photos), authenticity
