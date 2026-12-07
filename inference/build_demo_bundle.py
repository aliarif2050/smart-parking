"""Build a ready-to-import demo results bundle (`data/results_7f3c2a_demo.zip`).

Combines the canonical fixture payloads in `docs/contracts/sample_results/`
(`fingerprints.jsonl`, `occupancy.jsonl`, `plate_reads.jsonl` for job `7f3c2a`)
with plate JPEG crops and H.264/yuv420p browser videos generated from
`data/clips/synthetic/`, recomputes SHA-256 checksums, and validates the zip.
"""

from __future__ import annotations

import hashlib
import json
import sys
import tempfile
import zipfile
from pathlib import Path
from typing import Any

import cv2

_INFERENCE_DIR = Path(__file__).resolve().parent
_REPO_ROOT = _INFERENCE_DIR.parent
_COLAB_DIR = _INFERENCE_DIR / "colab"
if str(_COLAB_DIR) not in sys.path:
    sys.path.insert(0, str(_COLAB_DIR))
if str(_INFERENCE_DIR) not in sys.path:
    sys.path.insert(0, str(_INFERENCE_DIR))

import fetch_datasets  # noqa: E402
import vision_core  # noqa: E402


def _extract_plate_crop(video_path: Path, t_ms: int, dst_jpg: Path) -> None:
    cap = cv2.VideoCapture(str(video_path))
    if not cap.isOpened():
        cap.release()
        raise ValueError(f"Cannot open video {video_path}")
    try:
        fps = float(cap.get(cv2.CAP_PROP_FPS) or 25.0)
        frame_idx = max(0, round((t_ms / 1000.0) * fps))
        cap.set(cv2.CAP_PROP_POS_FRAMES, frame_idx)
        ok, img = cap.read()
        if not ok or img is None:
            cap.set(cv2.CAP_PROP_POS_FRAMES, 0)
            ok, img = cap.read()
        if not ok or img is None:
            raise ValueError(f"Failed to read frame at {t_ms}ms from {video_path}")
        # Crop tightly around the rendered synthetic plate area inside the sedan
        h, w = img.shape[:2]
        x1, y1 = max(0, int(w * 0.36)), max(0, int(h * 0.61))
        x2, y2 = min(w, int(w * 0.64)), min(h, int(h * 0.78))
        plate_crop = img[y1:y2, x1:x2]
        dst_jpg.parent.mkdir(parents=True, exist_ok=True)
        if not cv2.imwrite(str(dst_jpg), plate_crop):
            raise ValueError(f"Failed to write plate crop {dst_jpg}")
    finally:
        cap.release()


def build_demo_bundle(
    output_zip: str | Path | None = None,
    synthetic_dir: str | Path | None = None,
    sample_dir: str | Path | None = None,
) -> Path:
    """Create `results_7f3c2a_demo.zip` and verify it via `vision_core.validate_results_zip`."""
    synth_root = Path(synthetic_dir) if synthetic_dir else _REPO_ROOT / "data" / "clips" / "synthetic"
    sample_root = Path(sample_dir) if sample_dir else _REPO_ROOT / "docs" / "contracts" / "sample_results"
    target_zip = Path(output_zip) if output_zip else _REPO_ROOT / "data" / "results_7f3c2a_demo.zip"
    target_zip.parent.mkdir(parents=True, exist_ok=True)

    # Ensure deterministic synthetic clips exist
    if not all((synth_root / f).is_file() for f in ("entry_01.mp4", "lot_01.mp4", "exit_01.mp4")):
        fetch_datasets.generate_synthetic_scenario(synth_root, overwrite=True)

    sample_job: dict[str, Any] = json.loads((sample_root / "job.json").read_text("utf-8"))
    sample_manifest: dict[str, Any] = json.loads((sample_root / "manifest.json").read_text("utf-8"))

    with tempfile.TemporaryDirectory() as tmp:
        stage = Path(tmp) / "results_7f3c2a"
        (stage / "crops").mkdir(parents=True, exist_ok=True)
        (stage / "video").mkdir(parents=True, exist_ok=True)

        # Copy canonical fingerprints and occupancy unchanged (exact LF bytes)
        for unchanged in ("fingerprints.jsonl", "occupancy.jsonl"):
            (stage / unchanged).write_bytes((sample_root / unchanged).read_bytes())

        # Populate crop paths on canonical plate_reads and extract matching JPEG crops
        reads_out: list[str] = []
        for line in (sample_root / "plate_reads.jsonl").read_text("utf-8").splitlines():
            if not line.strip():
                continue
            row = json.loads(line)
            crop_rel = f"crops/{row['clip']}_{row['t_ms']}.jpg"
            _extract_plate_crop(synth_root / f"{row['clip']}.mp4", int(row["t_ms"]), stage / crop_rel)
            row["crop"] = crop_rel
            reads_out.append(json.dumps(row, separators=(",", ":")))
        with open(stage / "plate_reads.jsonl", "w", encoding="utf-8", newline="\n") as f:
            for item in reads_out:
                f.write(item + "\n")

        # Transcode/verify browser-playable H.264/yuv420p MP4s under video/
        for clip in sample_job["clips"]:
            cid = clip["id"]
            vision_core.to_browser_mp4(synth_root / f"{cid}.mp4", stage / "video" / f"{cid}.mp4")

        files = sorted(
            (p for p in stage.rglob("*") if p.is_file() and p.name != "manifest.json"),
            key=lambda p: p.relative_to(stage).as_posix(),
        )
        manifest = {
            "schema_version": vision_core.SCHEMA,
            "job_id": sample_job["job_id"],
            "versions": dict(sample_manifest["versions"]),
            "counts": dict(sample_manifest["counts"]),
            "sha256": {
                p.relative_to(stage).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
                for p in files
            },
        }
        manifest_path = stage / "manifest.json"
        manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8", newline="\n")

        with zipfile.ZipFile(target_zip, "w", zipfile.ZIP_DEFLATED) as zf:
            for p in [manifest_path, *files]:
                zf.write(p, p.relative_to(stage).as_posix())

    # Strict schema + media + SHA-256 validation
    vision_core.validate_results_zip(target_zip, job=sample_job, require_media=True)
    return target_zip


if __name__ == "__main__":
    out = build_demo_bundle()
    print(f"Built and validated demo bundle: {out} ({out.stat().st_size} bytes)")
