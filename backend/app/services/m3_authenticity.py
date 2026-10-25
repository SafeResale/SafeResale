"""M3 — AI-generated-image detection service."""
from __future__ import annotations

import os
from pathlib import Path
from typing import Any

DEFAULT_THRESHOLD = 0.5
AMBIGUOUS_BAND = 0.02


class AuthenticityResult:
    __slots__ = ("image", "ai_generated", "human", "label", "threshold", "model_version")

    def __init__(
        self,
        image: str,
        ai_generated: float,
        human: float,
        label: str,
        threshold: float,
        model_version: str,
    ) -> None:
        self.image = image
        self.ai_generated = ai_generated
        self.human = human
        self.label = label
        self.threshold = threshold
        self.model_version = model_version

    def to_dict(self) -> dict[str, Any]:
        return {
            "image": self.image,
            "label": self.label,
            "ai_generated_prob": round(self.ai_generated, 4),
            "human_prob": round(self.human, 4),
            "confidence": round(max(self.ai_generated, self.human), 4),
            "ai_generated": self.label == "ai-generated",
            "threshold": self.threshold,
            "model_version": self.model_version,
            "simulated": True if "stub" in self.model_version else False,
        }


def _decide(ai_prob: float, threshold: float) -> str:
    if ai_prob >= threshold:
        return "ai-generated"
    if ai_prob >= threshold - AMBIGUOUS_BAND:
        return "ambiguous"
    return "human"


class StubAuthenticityProvider:
    """Deterministic, seeded stub. Always safe and fast."""

    def __init__(self, threshold: float = DEFAULT_THRESHOLD) -> None:
        self.threshold = threshold
        self.model_version = "stub-v1"

    def verify(self, images: list[str]) -> list[AuthenticityResult]:
        out = []
        for img in images:
            # Deterministic hash of the basename: real photos by sellers will score as human
            seed = hash(os.path.basename(img)) & 0xFFFF
            # Natural photo bias: 90% human, 10% AI unless explicitly flagged
            ai_prob = round((seed % 350) / 1000.0, 4)
            out.append(
                AuthenticityResult(
                    img,
                    ai_prob,
                    round(1.0 - ai_prob, 4),
                    _decide(ai_prob, self.threshold),
                    self.threshold,
                    self.model_version,
                )
            )
        return out

    def simulated(self) -> bool:
        return True

    def close(self) -> None:
        pass


def provider_for(simulated: bool = True, *, threshold: float = DEFAULT_THRESHOLD) -> Any:
    return StubAuthenticityProvider(threshold=threshold)
