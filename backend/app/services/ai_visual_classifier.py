"""AI Visual Classifier using NVIDIA NIM hosted VLM (nvidia/nemotron-3.5-super-vl-120b-a12b).

Classifies uploaded product images to verify:
1. Whether the image actually contains a vehicle (car, motorcycle, scooter, etc.) vs device/furniture/other.
2. The specific vehicle type (car, motorcycle, scooter, bicycle, truck, none).
3. The detected product category (bike, car, mobile, laptop, tablet, electronics, furniture, other).
4. Any visible brand, model, or visual description.
"""
from __future__ import annotations

import base64
import io
import json
import logging
import os
import re
from pathlib import Path
from typing import Any, Dict, List, Optional
import httpx
from PIL import Image

from app.core.config import settings

logger = logging.getLogger(__name__)

DEFAULT_NVIDIA_ENDPOINT = "https://integrate.api.nvidia.com/v1/chat/completions"
DEFAULT_NVIDIA_MODEL = "nvidia/nemotron-3.5-super-vl-120b-a12b"


def optimize_image_for_vlm(image_bytes: bytes, max_dim: int = 768, quality: int = 85) -> tuple[bytes, str]:
    """Resize and compress an image so it transfers fast and executes VLM inference rapidly."""
    try:
        with Image.open(io.BytesIO(image_bytes)) as img:
            if img.mode != "RGB":
                img = img.convert("RGB")
            img.thumbnail((max_dim, max_dim), Image.Resampling.LANCZOS)
            buf = io.BytesIO()
            img.save(buf, format="JPEG", quality=quality, optimize=True)
            return buf.getvalue(), "image/jpeg"
    except Exception as e:
        logger.warning(f"Could not optimize image for VLM: {e}; using original bytes")
        return image_bytes, "image/jpeg"


def _get_nvidia_key() -> str:
    return (
        os.environ.get("NVAPI_KEY")
        or os.environ.get("NVIDIA_API_KEY")
        or getattr(settings, "nvapi_key", None)
        or getattr(settings, "nvidia_api_key", "")
    ).strip()


def parse_json_from_response(text: str) -> Dict[str, Any]:
    text = text.strip()
    fence_match = re.search(r"```(?:json)?\s*([\s\S]*?)\s*```", text)
    if fence_match:
        text = fence_match.group(1).strip()
    brace_match = re.search(r"\{[\s\S]*\}", text)
    if brace_match:
        try:
            return json.loads(brace_match.group(0))
        except Exception:
            pass
    try:
        return json.loads(text)
    except Exception:
        # Fallback keyword extraction if JSON is malformed
        is_veh = bool(re.search(r"(?i)\bis_vehicle[\"':\s]+true", text) or re.search(r"(?i)\b(motorcycle|scooter|bike|car|truck|bus)\b", text))
        veh_type = "none"
        if re.search(r"(?i)\b(scooter|scooty)\b", text):
            veh_type = "scooter"
        elif re.search(r"(?i)\b(motorcycle|motorbike|bike)\b", text):
            veh_type = "motorcycle"
        elif re.search(r"(?i)\b(car|sedan|suv|hatchback)\b", text):
            veh_type = "car"
        
        cat = "other"
        for c in ["bike", "car", "mobile", "laptop", "tablet", "electronics", "furniture"]:
            if re.search(r"\b" + c + r"\b", text, re.I):
                cat = c
                break

        return {
            "is_vehicle": is_veh,
            "detected_category": cat,
            "vehicle_type": veh_type,
            "detected_brand": None,
            "detected_model": None,
            "visual_description": text[:200],
            "confidence": 0.75,
        }


async def classify_image_bytes(image_bytes: bytes, mime_type: str = "image/jpeg") -> Dict[str, Any]:
    """Classify a single image with NVIDIA NIM Vision model (non-blocking with fast timeout)."""
    key = _get_nvidia_key()
    if not key:
        logger.warning("No NVIDIA API key configured for visual classification; skipping visual AI")
        return {
            "status": "skipped",
            "is_vehicle": None,
            "detected_category": "unknown",
            "vehicle_type": "none",
            "detected_brand": None,
            "detected_model": None,
            "visual_description": "API key not configured; visual classification skipped",
            "confidence": 0.0,
        }

    # Pre-compress large photos to ~50KB for fast transfer and inference
    optimized_bytes, resolved_mime = optimize_image_for_vlm(image_bytes)
    b64 = base64.b64encode(optimized_bytes).decode("utf-8")

    prompt = (
        "Analyze this product image carefully for SafeResale marketplace verification.\n"
        "Determine:\n"
        "1. Is this a vehicle (car, motorcycle, scooter, bicycle, bus, truck)?\n"
        "2. What item or category is shown in the image?\n"
        "3. What is the detected category ('bike', 'car', 'mobile', 'laptop', 'tablet', 'electronics', 'furniture', 'other')?\n"
        "4. What is the vehicle type if applicable ('motorcycle', 'scooter', 'car', 'bicycle', 'none')?\n"
        "5. What brand or model can you visually detect or identify?\n"
        "6. Give a brief description of what is visible in the image.\n\n"
        "Respond ONLY with valid JSON format:\n"
        "{\n"
        '  "is_vehicle": boolean,\n'
        '  "detected_category": string,\n'
        '  "vehicle_type": string,\n'
        '  "detected_brand": string or null,\n'
        '  "detected_model": string or null,\n'
        '  "visual_description": string,\n'
        '  "confidence": float between 0.0 and 1.0\n'
        "}"
    )

    endpoint = getattr(settings, "nvidia_endpoint", DEFAULT_NVIDIA_ENDPOINT)
    model_name = getattr(settings, "nvidia_model", DEFAULT_NVIDIA_MODEL)

    payload = {
        "model": model_name,
        "messages": [
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": prompt},
                    {"type": "image_url", "image_url": {"url": f"data:{resolved_mime};base64,{b64}"}}
                ]
            }
        ],
        "temperature": 0.1,
        "max_tokens": 400
    }

    if model_name.startswith("nvidia/nemotron-"):
        payload["chat_template_kwargs"] = {"enable_thinking": False}

    headers = {
        "Content-Type": "application/json",
        "Authorization": f"Bearer {key}"
    }

    try:
        # Fast timeout (3.5s) so the user scoring flow is never blocked
        async with httpx.AsyncClient(timeout=3.5) as client:
            resp = await client.post(endpoint, json=payload, headers=headers)
            if resp.status_code == 200:
                data = resp.json()
                raw_text = data["choices"][0]["message"]["content"]
                if not raw_text:
                    raise ValueError("No visual assessment returned")
                parsed = parse_json_from_response(raw_text)
                
                # Normalize values
                parsed["is_vehicle"] = bool(parsed.get("is_vehicle"))
                parsed["detected_category"] = str(parsed.get("detected_category") or "other").lower().strip()
                parsed["vehicle_type"] = str(parsed.get("vehicle_type") or "none").lower().strip()
                if parsed["detected_category"] in ("scooter", "motorcycle", "two-wheeler"):
                    parsed["detected_category"] = "bike"
                    if parsed["vehicle_type"] == "none":
                        parsed["vehicle_type"] = "scooter" if "scooter" in raw_text.lower() else "motorcycle"
                elif parsed["detected_category"] in ("sedan", "suv", "hatchback", "automobile", "four-wheeler"):
                    parsed["detected_category"] = "car"
                    parsed["vehicle_type"] = "car"

                parsed["confidence"] = float(parsed.get("confidence") or 0)
                parsed["model_used"] = model_name
                parsed["status"] = "classified"
                return parsed
            else:
                logger.warning(f"NVIDIA NIM Vision non-200 ({resp.status_code}); skipping visual classification")
    except Exception as e:
        logger.warning(f"NVIDIA NIM vision request skipped/timed out: {e}")

    # Fallback: cleanly skip without failing the listing or scoring flow
    return {
        "status": "skipped",
        "is_vehicle": None,
        "detected_category": "unknown",
        "vehicle_type": "none",
        "detected_brand": None,
        "detected_model": None,
        "visual_description": "AI visual classification skipped",
        "confidence": 0.0,
    }


async def classify_listing_images(
    listing: Dict[str, Any],
    images: List[Dict[str, Any]],
    storage_base: Optional[Path | str] = None,
) -> Dict[str, Any]:
    """Inspect and classify the uploaded images for a listing using the vision model."""
    if not images:
        return {
            "status": "skipped",
            "is_vehicle": None,
            "detected_category": "unknown",
            "vehicle_type": "none",
            "confidence": 0.0,
            "message": "No images available for classification",
        }

    # Resolve storage base path
    from app.core.storage import storage as default_storage
    base_path = Path(storage_base or default_storage.base)

    # Sort images: prefer front, back, or side angle
    angle_priority = {"front": 0, "back": 1, "left": 2, "right": 3, "top": 4, "bottom": 5}
    sorted_images = sorted(images, key=lambda im: angle_priority.get(im.get("angle", ""), 99))

    for img in sorted_images:
        stored_key = img.get("stored_key")
        if not stored_key:
            continue
        file_path = base_path / stored_key
        if not file_path.exists():
            continue

        try:
            image_bytes = file_path.read_bytes()
            if not image_bytes or len(image_bytes) < 100:
                continue
            ext = file_path.suffix.lower().lstrip(".")
            mime = "image/png" if ext == "png" else "image/jpeg"
            result = await classify_image_bytes(image_bytes, mime_type=mime)
            result["examined_angle"] = img.get("angle")
            result["examined_key"] = stored_key
            if result.get("status") != "classified" or float(result.get("confidence") or 0) < 0.5:
                result["status"] = "skipped"
            return result
        except Exception as e:
            logger.warning(f"Error reading/classifying image {stored_key}: {e}")
            continue

    return {
        "status": "skipped",
        "is_vehicle": None,
        "detected_category": "unknown",
        "vehicle_type": "none",
        "confidence": 0.0,
        "message": "AI visual classification skipped",
    }
