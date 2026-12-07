"""Optional lightweight FastAPI plate-reading service for local HTTP mode (§8.9).

Endpoints:
- GET /health
- POST /v1/plates/read  (multipart image <= 5 MB -> {"raw": str, "confidence": float})
"""

from __future__ import annotations

import logging
import math
import os
from typing import Any, Callable, Protocol

import cv2
import numpy as np
from fastapi import FastAPI, File, HTTPException, Request, UploadFile

MAX_IMAGE_BYTES = 5 * 1024 * 1024  # 5 MB limit per §8.9 and API_CONTRACT.md

logger = logging.getLogger(__name__)


class PlateReader(Protocol):
    """Callable image -> (raw_text, confidence) interface."""

    def __call__(self, image_bgr: np.ndarray) -> tuple[str, float]: ...


class PaddlePlateReader:
    """Lazy wrapper around PaddleOCR for CPU single-image plate reads."""

    def __init__(self) -> None:
        from paddleocr import PaddleOCR  # type: ignore[import-not-found]

        try:
            self._ocr = PaddleOCR(
                lang="en",
                device="cpu",
                enable_mkldnn=False,
                use_doc_orientation_classify=False,
                use_doc_unwarping=False,
                use_textline_orientation=False,
            )
        except TypeError:
            self._ocr = PaddleOCR(
                lang="en",
                device="cpu",
                use_doc_orientation_classify=False,
                use_doc_unwarping=False,
                use_textline_orientation=False,
            )

    def __call__(self, image_bgr: np.ndarray) -> tuple[str, float]:
        res = self._ocr.predict(image_bgr)[0]
        texts = list(res.get("rec_texts", []))
        scores = [float(s) for s in res.get("rec_scores", [])]
        if not texts or not scores:
            return ("", 0.0)
        return ("".join(texts), min(scores))


class RapidPlateReader:
    """Lightweight CPU ONNX OCR backend via rapidocr-onnxruntime."""

    def __init__(self) -> None:
        from rapidocr_onnxruntime import RapidOCR  # type: ignore[import-not-found]

        self._ocr = RapidOCR()

    def __call__(self, image_bgr: np.ndarray) -> tuple[str, float]:
        res, _ = self._ocr(image_bgr)
        if not res:
            return ("", 0.0)
        texts = [str(item[1]) for item in res if len(item) >= 3 and item[1]]
        scores = [float(item[2]) for item in res if len(item) >= 3 and item[1]]
        if not texts or not scores:
            return ("", 0.0)
        return ("".join(texts), min(scores))


def _load_default_reader() -> tuple[PlateReader | None, str]:
    mode = os.environ.get("LOCAL_API_BACKEND", "auto").strip().lower()
    if mode == "disabled":
        return None, "disabled"
    if mode in ("auto", "rapidocr"):
        try:
            return RapidPlateReader(), "rapidocr"
        except Exception as exc:  # pragma: no cover - optional dependency
            if mode == "rapidocr":
                logger.info("RapidOCR backend unavailable (%s)", exc)
                return None, "unavailable"
    if mode in ("auto", "paddle", "paddleocr"):
        try:
            return PaddlePlateReader(), "paddleocr"
        except Exception as exc:  # pragma: no cover - optional heavy dependency
            logger.info("PaddleOCR backend unavailable (%s); /v1/plates/read will return 503 unless injected", exc)
    return None, "unavailable"


def create_app(reader: PlateReader | Callable[[np.ndarray], tuple[str, float]] | None = None) -> FastAPI:
    """Create the FastAPI app, optionally injecting a custom reader (for testing)."""
    app = FastAPI(title="Smart Parking Local Plate API", version="1.0.0")
    if reader is not None:
        app.state.reader = reader
        app.state.backend = "custom"
    else:
        loaded, backend_name = _load_default_reader()
        app.state.reader = loaded
        app.state.backend = backend_name

    @app.get("/health")
    def health(request: Request) -> dict[str, Any]:
        active_reader = getattr(request.app.state, "reader", None)
        backend = getattr(request.app.state, "backend", "unavailable")
        return {
            "status": "ok",
            "ready": active_reader is not None,
            "backend": backend,
            "max_bytes": MAX_IMAGE_BYTES,
        }

    @app.post("/v1/plates/read")
    async def read_plate(request: Request, file: UploadFile = File(...)) -> dict[str, Any]:
        active_reader = getattr(request.app.state, "reader", None)
        chunks: list[bytes] = []
        total = 0
        while chunk := await file.read(65536):
            total += len(chunk)
            if total > MAX_IMAGE_BYTES:
                raise HTTPException(status_code=413, detail="Image exceeds 5 MB limit")
            chunks.append(chunk)

        if total == 0:
            raise HTTPException(status_code=400, detail="Uploaded image is empty")

        payload = b"".join(chunks)
        arr = np.frombuffer(payload, dtype=np.uint8)
        img = cv2.imdecode(arr, cv2.IMREAD_COLOR)
        if img is None or img.size == 0:
            raise HTTPException(status_code=400, detail="Unsupported or corrupt image")

        if active_reader is None:
            raise HTTPException(
                status_code=503,
                detail="Local OCR model backend is not loaded (install paddleocr/paddlepaddle or inject reader)",
            )

        raw_val, conf_val = active_reader(img)
        raw = str(raw_val or "").strip()[:64]
        conf = float(conf_val)
        if not math.isfinite(conf):
            conf = 0.0
        conf = max(0.0, min(1.0, conf))
        if not raw:
            conf = 0.0
        return {"raw": raw, "confidence": round(conf, 4)}

    return app


app = create_app()
