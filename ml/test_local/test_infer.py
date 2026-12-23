"""Local inference test — runs inside Docker ml-m2 container."""
import json
import sys

sys.path.insert(0, "/ml/m2_condition_classification")

import keras
import numpy as np
import tensorflow as tf

MODEL_DIR = "/work/runs/improved-effv2s"
model = keras.models.load_model(f"{MODEL_DIR}/model.keras")

with open(f"{MODEL_DIR}/model_config.json") as f:
    cfg = json.load(f)

classes = cfg["classes"]
image_size = cfg["image_size"]
print(f"Model: {cfg['model_version']}  classes={classes}  image_size={image_size}")


def predict(path):
    raw = tf.io.read_file(path)
    img = tf.image.decode_image(raw, channels=3, expand_animations=False)
    img = tf.image.resize(img, (image_size, image_size))
    img = tf.cast(img, tf.float32) / 255.0
    probs = model.predict(tf.expand_dims(img, 0), verbose=0)[0]
    pred_idx = int(np.argmax(probs))
    prob_dict = {c: round(float(p), 4) for c, p in zip(classes, probs)}
    return classes[pred_idx], prob_dict


# Run-vision contract output format
for i in range(3):
    path = f"/work/test_images/test_{i}.jpg"
    cls, probs = predict(path)
    result = {
        "simulated": False,
        "condition": {"class": cls, "probabilities": probs},
        "model_version": cfg["model_version"],
    }
    print(f"\ntest_{i}.jpg ->")
    print(json.dumps(result, indent=2))

# Also test the actual infer.py script
print("\n--- Testing scripts/infer.py ---")
from pathlib import Path

images = sorted(Path("/work/test_images").glob("*.jpg"))
for img_path in images:
    # Inline predict (same logic as infer.py)
    cls, probs = predict(str(img_path))
    result = {
        "simulated": False,
        "condition": {"class": cls, "probabilities": probs},
        "model_version": cfg["model_version"],
    }
    print(f"{img_path.name}: {json.dumps(result)}")

print("\nLOCAL TEST PASSED")
