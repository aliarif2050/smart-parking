"""Contract and core perception tests for Vision Schema v1 (M6a)."""

from __future__ import annotations

import hashlib
import json
import math
import subprocess
import sys
import zipfile
from pathlib import Path
from typing import Any

import cv2
import nbformat
import numpy as np
import pytest
from fastapi.testclient import TestClient

INFERENCE_DIR = Path(__file__).resolve().parents[1]
REPO_ROOT = INFERENCE_DIR.parent
COLAB_DIR = INFERENCE_DIR / "colab"
SAMPLE_RESULTS_DIR = REPO_ROOT / "docs" / "contracts" / "sample_results"

if str(COLAB_DIR) not in sys.path:
    sys.path.insert(0, str(COLAB_DIR))
if str(INFERENCE_DIR) not in sys.path:
    sys.path.insert(0, str(INFERENCE_DIR))

import build_demo_bundle  # noqa: E402
import evaluate_accuracy  # noqa: E402
import fetch_datasets  # noqa: E402
import vision_core  # noqa: E402
from local_api.app import MAX_IMAGE_BYTES, create_app  # noqa: E402


class StandInModels:
    """Deterministic stand-in perception models for offline pytest validation."""

    def __init__(self, lot_occupied_after_ms: int = 1500, plate_text: str = "ABC-123") -> None:
        self.lot_occupied_after_ms = lot_occupied_after_ms
        self.plate_text = plate_text
        self.embed_calls: list[tuple[int, int]] = []

    def vehicles(self, bgr: np.ndarray) -> list[dict[str, Any]]:
        h, w = bgr.shape[:2]
        # Detect overhead lot view by dark top-banner text vs gate sky canopy, or blue car in S1-07 ROI.
        top_band_blue = float(np.mean(bgr[:60, :, 0]))
        if top_band_blue < 100.0:
            # Lot frame: inspect S1-07 bay center ([0.10..0.38, 0.45..0.72]) for painted car body (blue > 130).
            x1, y1 = int(0.10 * w), int(0.45 * h)
            x2, y2 = int(0.38 * w), int(0.72 * h)
            roi = bgr[y1 + 12 : y2 - 12, x1 + 14 : x2 - 14]
            if roi.size > 0 and float(np.mean(roi[:, :, 0])) > 120.0:
                return [{"name": "car", "box": (float(x1 + 8), float(y1 + 4), float(x2 - 8), float(y2 - 4))}]
            return []
        # Gate frame: return largest car plus a tiny distractor car + non-vehicle detection.
        return [
            {"name": "person", "box": (10.0, 10.0, 50.0, 90.0)},
            {"name": "car", "box": (15.0, 15.0, 75.0, 65.0)},
            {"name": "car", "box": (160.0, 120.0, 480.0, 320.0)},
        ]

    def plates(self, car_bgr: np.ndarray) -> list[dict[str, Any]]:
        ch, cw = car_bgr.shape[:2]
        if ch < 20 or cw < 20:
            return []
        return [{"box": (cw * 0.2, ch * 0.5, cw * 0.8, ch * 0.85)}]

    def read(self, plate_bgr: np.ndarray) -> tuple[str, float]:
        del plate_bgr
        return (self.plate_text, 0.93)

    def embed(self, car_bgr: np.ndarray) -> np.ndarray:
        self.embed_calls.append(car_bgr.shape[:2])
        mean_bgr = np.mean(car_bgr.astype(np.float64), axis=(0, 1))
        idx = np.arange(512, dtype=np.float64)
        vec = (
            np.sin(idx * 0.13 + mean_bgr[0] * 0.01)
            + np.cos(idx * 0.07 + mean_bgr[1] * 0.01)
            + 0.25 * np.sin(idx * 0.23 + mean_bgr[2] * 0.01)
        )
        return vec.astype(np.float32)


def _ffprobe_info(mp4_path: Path) -> dict[str, Any]:
    proc = subprocess.run(
        [
            "ffprobe",
            "-v",
            "error",
            "-show_streams",
            "-show_format",
            "-of",
            "json",
            str(mp4_path),
        ],
        capture_output=True,
        text=True,
        check=True,
    )
    return json.loads(proc.stdout)


def _write_synthetic_lot_clip(path: Path, occupied_frames: list[bool], fps: float = 1.0) -> None:
    """Create a synthetic LOT clip with explicit per-second occupancy flags."""
    w, h = 640, 360
    frames_list: list[np.ndarray] = []
    s1_07 = (int(0.10 * w), int(0.45 * h), int(0.38 * w), int(0.72 * h))
    for occupied in occupied_frames:
        img = np.full((h, w, 3), (62, 66, 70), dtype=np.uint8)
        cv2.rectangle(img, (s1_07[0], s1_07[1]), (s1_07[2], s1_07[3]), (225, 225, 225), 2)
        if occupied:
            fetch_datasets._draw_car_with_plate(
                img,
                s1_07[0] + 10,
                s1_07[1] + 6,
                s1_07[2] - 10,
                s1_07[3] - 6,
                plate_text="ABC-123",
            )
        frames_list.append(img)
    fetch_datasets._write_h264_clip(frames_list, path, fps=fps)


def test_unit_normalization_and_rejections() -> None:
    assert vision_core.unit([3.0, 4.0]) == [0.6, 0.8]
    assert vision_core.unit(None) is None
    assert vision_core.unit([]) is None
    assert vision_core.unit([0.0, 0.0]) is None
    assert vision_core.unit([1e-8, 0.0]) is None
    assert vision_core.unit([float("nan"), 1.0]) is None
    assert vision_core.unit([float("inf"), 1.0]) is None


def test_crop_and_coverage_boundaries() -> None:
    img = np.zeros((100, 200, 3), dtype=np.uint8)
    assert vision_core.crop(img, (50, 50, 40, 60)).size == 0
    cropped = vision_core.crop(img, (-5, -5, 10, 20), pad=0.1)
    assert cropped.shape[:2] == (22, 11)

    poly = [(10.0, 10.0), (110.0, 10.0), (110.0, 110.0), (10.0, 110.0)]
    assert vision_core.coverage((10, 10, 110, 110), poly) == pytest.approx(1.0)
    assert vision_core.coverage((200, 200, 300, 300), poly) == 0.0
    assert vision_core.coverage((10, 10, 60, 110), poly) == pytest.approx(0.5)
    assert vision_core.coverage((60, 10, 10, 110), poly) == 0.0


def test_run_job_synthetic_clips_manifest_hashes_and_h264(tmp_path: Path) -> None:
    synth_dir = tmp_path / "synthetic"
    fetch_datasets.generate_synthetic_scenario(synth_dir, overwrite=True)

    job_dir = tmp_path / "job"
    (job_dir / "clips").mkdir(parents=True)
    for fname in ("entry_01.mp4", "lot_01.mp4", "exit_01.mp4"):
        (job_dir / "clips" / fname).write_bytes((synth_dir / fname).read_bytes())

    job = {
        "schema_version": 1,
        "job_id": "test_7f3c2a",
        "clips": [
            {"id": "entry_01", "kind": "ENTRY", "file": "clips/entry_01.mp4"},
            {
                "id": "lot_01",
                "kind": "LOT",
                "file": "clips/lot_01.mp4",
                "slots": [
                    {"slot": "S1-02", "polygon": [[0.42, 0.45], [0.68, 0.45], [0.68, 0.72], [0.42, 0.72]]},
                    {"slot": "S1-07", "polygon": [[0.10, 0.45], [0.38, 0.45], [0.38, 0.72], [0.10, 0.72]]},
                ],
            },
            {"id": "exit_01", "kind": "EXIT", "file": "clips/exit_01.mp4"},
        ],
    }
    (job_dir / "job.json").write_text(json.dumps(job), encoding="utf-8", newline="\n")

    out_dir = tmp_path / "out"
    versions = {
        "rfdetr": "1.13.0",
        "paddleocr": "3.8.0",
        "paddlepaddle": "3.3.1",
        "onnxruntime": "1.32.0",
        "reid_model": "vehicle-reid-0001",
    }
    models = StandInModels()
    results_zip = vision_core.run_job(job_dir, out_dir, models, versions)

    assert results_zip.name == "results_test_7f3c2a.zip"
    assert results_zip.is_file()

    validated = vision_core.validate_results_dir(out_dir, job=job, require_media=True)
    vision_core.validate_results_zip(results_zip, job=job, require_media=True)

    manifest = validated["manifest"]
    assert manifest["schema_version"] == 1
    assert manifest["job_id"] == "test_7f3c2a"
    assert manifest["versions"] == versions
    assert manifest["counts"]["plate_reads"] == len(validated["plate_reads"]) > 0
    assert manifest["counts"]["fingerprints"] == 2
    assert manifest["counts"]["occupancy"] == len(validated["occupancy"]) == 12  # 6 seconds * 2 slots
    assert "manifest.json" not in manifest["sha256"]

    # Check LF line endings and absence of BOM on all JSON / JSONL outputs
    for rel in ("manifest.json", "plate_reads.jsonl", "fingerprints.jsonl", "occupancy.jsonl"):
        raw_bytes = (out_dir / rel).read_bytes()
        assert not raw_bytes.startswith(b"\xef\xbb\xbf")
        assert b"\r\n" not in raw_bytes

    # Check browser-playable H.264 / yuv420p / muted / faststart MP4 output via ffprobe
    for cid in ("entry_01", "lot_01", "exit_01"):
        mp4_path = out_dir / "video" / f"{cid}.mp4"
        probe = _ffprobe_info(mp4_path)
        streams = probe["streams"]
        assert len(streams) == 1
        assert streams[0]["codec_name"] == "h264"
        assert streams[0]["pix_fmt"] == "yuv420p"
        raw_mp4 = mp4_path.read_bytes()
        assert raw_mp4.index(b"moov") < raw_mp4.index(b"mdat")


def test_lot_five_frame_embedding_cap_and_reset(tmp_path: Path) -> None:
    # 9 frames @ 1 fps: 6 consecutive occupied, 1 empty, 2 occupied
    clip_path = tmp_path / "lot_cap.mp4"
    _write_synthetic_lot_clip(clip_path, [True, True, True, True, True, True, False, True, True], fps=1.0)
    clip = {
        "id": "lot_cap",
        "kind": "LOT",
        "slots": [
            {"slot": "S1-07", "polygon": [[0.10, 0.45], [0.38, 0.45], [0.38, 0.72], [0.10, 0.72]]},
        ],
    }
    rows = vision_core.process_lot(clip, clip_path, tmp_path, StandInModels())
    assert len(rows) == 9
    has_emb = ["embedding" in r for r in rows]
    # Consecutive frames 1..5 include embedding; 6th omits; 7th empty omits; 8th & 9th emit again!
    assert has_emb == [True, True, True, True, True, False, False, True, True]
    assert rows[5]["occupied"] is True and rows[5]["coverage"] >= 0.5
    assert rows[6]["occupied"] is False and rows[6]["coverage"] == 0.0


def test_process_gate_averages_top_5_largest_crops_and_skips_blank_reads(tmp_path: Path) -> None:
    clip_path = tmp_path / "gate_top5.mp4"
    frames_list = [np.full((360, 640, 3), (60, 60, 60), dtype=np.uint8) for _ in range(7)]
    fetch_datasets._write_h264_clip(frames_list, clip_path, fps=5.0)

    sizes = [(60, 60), (100, 100), (80, 80), (200, 180), (150, 150), (40, 40), (120, 120)]
    seen_embed_areas: list[int] = []

    class VariableGateModels:
        def __init__(self) -> None:
            self.idx = 0

        def vehicles(self, bgr: np.ndarray) -> list[dict[str, Any]]:
            del bgr
            w, h = sizes[min(self.idx, len(sizes) - 1)]
            self.idx += 1
            return [{"name": "car", "box": (10.0, 10.0, 10.0 + w, 10.0 + h)}]

        def plates(self, car_bgr: np.ndarray) -> list[dict[str, Any]]:
            del car_bgr
            return [{"box": (5.0, 5.0, 30.0, 25.0)}]

        def read(self, plate_bgr: np.ndarray) -> tuple[str, float]:
            del plate_bgr
            # Alternate empty read to confirm blank reads are never emitted
            return ("", 0.0) if self.idx % 2 == 0 else ("ABC-123", 0.91)

        def embed(self, car_bgr: np.ndarray) -> np.ndarray:
            seen_embed_areas.append(int(car_bgr.shape[0] * car_bgr.shape[1]))
            return np.ones(512, dtype=np.float32)

    clip = {"id": "entry_var", "kind": "ENTRY"}
    reads, fp = vision_core.process_gate(clip, clip_path, tmp_path, VariableGateModels())
    assert len(reads) > 0
    assert all(r["raw"] != "" for r in reads)
    assert fp is not None and len(fp) == 512
    assert len(seen_embed_areas) == 5
    # Verify the 5 largest areas were selected (200*180, 150*150, 120*120, 100*100, 80*80)
    assert sorted(seen_embed_areas, reverse=True) == [36000, 22500, 14400, 10000, 6400]


def test_schema_version_checksum_and_zip_slip_enforcement(tmp_path: Path) -> None:
    synth_dir = tmp_path / "synth"
    fetch_datasets.generate_synthetic_scenario(synth_dir, overwrite=True)

    # 1. schema_version != 1 must be rejected
    bad_job_dir = tmp_path / "bad_job"
    bad_job_dir.mkdir()
    bad_job = json.loads((synth_dir / "job.json").read_text("utf-8"))
    bad_job["schema_version"] = 2
    (bad_job_dir / "job.json").write_text(json.dumps(bad_job), encoding="utf-8", newline="\n")
    with pytest.raises(ValueError, match="schema_version"):
        vision_core.run_job(bad_job_dir, tmp_path / "bad_out", StandInModels(), {"rfdetr": "1.13.0"})

    # 2. Missing schema_version must be rejected
    del bad_job["schema_version"]
    (bad_job_dir / "job.json").write_text(json.dumps(bad_job), encoding="utf-8", newline="\n")
    with pytest.raises(ValueError, match="schema_version"):
        vision_core.run_job(bad_job_dir, tmp_path / "bad_out2", StandInModels(), {"rfdetr": "1.13.0"})

    # 3. Zip Slip archive must be rejected
    evil_zip = tmp_path / "evil.zip"
    with zipfile.ZipFile(evil_zip, "w") as z:
        z.writestr("../evil.txt", "pwned")
    with pytest.raises(ValueError, match="unsafe path"):
        vision_core.validate_results_zip(evil_zip)

    # 4. Tampered byte causes SHA-256 mismatch naming the file
    job_dir = tmp_path / "good_job"
    job_dir.mkdir()
    for fname in ("entry_01.mp4", "lot_01.mp4", "exit_01.mp4", "job.json"):
        (job_dir / fname).write_bytes((synth_dir / fname).read_bytes())
    out_dir = tmp_path / "good_out"
    vision_core.run_job(job_dir, out_dir, StandInModels(), {"rfdetr": "1.13.0"})
    reads_path = out_dir / "plate_reads.jsonl"
    reads_path.write_bytes(reads_path.read_bytes() + b" ")
    with pytest.raises(ValueError, match="plate_reads.jsonl"):
        vision_core.validate_results_dir(out_dir)

    # 5. Unlisted file fails validation
    (reads_path).write_bytes(reads_path.read_bytes()[:-1])
    (out_dir / "unlisted.txt").write_text("sneaky", encoding="utf-8")
    with pytest.raises(ValueError, match="Unlisted"):
        vision_core.validate_results_dir(out_dir)


def test_canonical_sample_results_contract_fixture(tmp_path: Path) -> None:
    """Validate docs/contracts/sample_results/ so Python and Java strictly share one contract."""
    assert SAMPLE_RESULTS_DIR.is_dir(), f"Missing fixture directory: {SAMPLE_RESULTS_DIR}"
    sample_job = json.loads((SAMPLE_RESULTS_DIR / "job.json").read_text("utf-8"))

    validated = vision_core.validate_results_dir(
        SAMPLE_RESULTS_DIR, job=sample_job, require_media=False, ignore_files={"job.json"}
    )
    manifest = validated["manifest"]
    assert manifest["schema_version"] == 1
    assert manifest["job_id"] == "7f3c2a"
    assert manifest["counts"] == {"plate_reads": 5, "fingerprints": 2, "occupancy": 10}
    assert manifest["sha256"] == {
        "fingerprints.jsonl": "e777b18e01a3404dec06c64148102aa2f672570853b8f316c5944d0ed3a51b90",
        "occupancy.jsonl": "62c01d2ecdbd521ca334e82f58e4827775525b2d72008fae77e6dc7aa95d5d3f",
        "plate_reads.jsonl": "923080916b05556d1128819f045c968088f8d11d7ba8dcadad63d81b27c182a1",
    }
    assert validated["embedding_dim"] == 512

    # Check cosine similarities: all 3 S1-07 occupied frames exceed minScore=0.70 and
    # the debounced confirmation frame (t_ms=4000) achieves > 0.95 (~0.952355) vs entry_01.
    entry_fp = np.array(validated["fingerprints"][0]["embedding"], dtype=np.float64)
    exit_fp = np.array(validated["fingerprints"][1]["embedding"], dtype=np.float64)
    assert math.isclose(float(np.linalg.norm(entry_fp)), 1.0, abs_tol=1e-3)
    s107_occ = [r for r in validated["occupancy"] if r["slot"] == "S1-07" and r["occupied"]]
    assert [r["t_ms"] for r in s107_occ] == [2000, 3000, 4000]
    for r in s107_occ:
        occ_fp = np.array(r["embedding"], dtype=np.float64)
        cos_entry = float(np.dot(entry_fp, occ_fp) / (np.linalg.norm(entry_fp) * np.linalg.norm(occ_fp)))
        cos_exit = float(np.dot(exit_fp, occ_fp) / (np.linalg.norm(exit_fp) * np.linalg.norm(occ_fp)))
        assert cos_entry > 0.70
        assert cos_entry > cos_exit
        if r["t_ms"] == 4000:
            assert cos_entry > 0.95

    # Zip the canonical fixture files and verify validate_results_zip passes
    fixture_zip = tmp_path / "results_7f3c2a.zip"
    with zipfile.ZipFile(fixture_zip, "w", zipfile.ZIP_DEFLATED) as z:
        for fname in ("manifest.json", "plate_reads.jsonl", "fingerprints.jsonl", "occupancy.jsonl"):
            z.write(SAMPLE_RESULTS_DIR / fname, fname)
    vision_core.validate_results_zip(fixture_zip, job=sample_job, require_media=False)


def test_notebook_structure_and_cell4_parity() -> None:
    nb_path = COLAB_DIR / "vision_batch.ipynb"
    nb = nbformat.read(nb_path, as_version=4)
    nbformat.validate(nb)

    assert len(nb.cells) == 9
    assert nb.cells[0].cell_type == "markdown"
    assert "Runtime > Change runtime type > GPU" in nb.cells[0].source

    cell2 = nb.cells[1].source
    for pkg in ("rfdetr==1.13.0", "paddleocr==3.8.0", "paddlepaddle==3.3.1", "onnxruntime==1.32.0", "huggingface_hub"):
        assert pkg in cell2

    cell5 = nb.cells[4].source
    assert "class Models" in cell5
    assert "revision=" in cell5
    assert "b65582564cf3becb9537da24071e09f8d0644c78" in cell5
    assert "0515ce72f653c39780d5b87dfed7255d396dd2b1e8b6e91fbaacdfad1da189166343157273c02f3b0fede3050ef7abb7" in cell5

    assert "matplotlib" in nb.cells[5].source
    assert "run_job" in nb.cells[6].source
    assert "truth.csv" in nb.cells[7].source
    assert "files.download" in nb.cells[8].source

    # Execute Cell 4 into an isolated dict to verify it defines valid Python matching vision_core
    ns: dict[str, Any] = {}
    exec(nb.cells[3].source, ns)  # noqa: S102
    assert ns["SCHEMA"] == 1
    for fn in ("frames", "crop", "coverage", "process_gate", "process_lot", "unit", "to_browser_mp4", "run_job"):
        assert callable(ns[fn])


def test_local_api_endpoints(monkeypatch: pytest.MonkeyPatch) -> None:
    img = np.full((64, 160, 3), 240, dtype=np.uint8)
    ok, encoded = cv2.imencode(".jpg", img)
    assert ok
    jpg_bytes = encoded.tobytes()

    client = TestClient(create_app(reader=lambda bgr: ("ABC-123", 0.92)))
    health_resp = client.get("/health")
    assert health_resp.status_code == 200
    assert health_resp.json()["ready"] is True

    read_resp = client.post("/v1/plates/read", files={"file": ("plate.jpg", jpg_bytes, "image/jpeg")})
    assert read_resp.status_code == 200
    assert read_resp.json() == {"raw": "ABC-123", "confidence": 0.92}

    # Oversized upload (> 5 MB) rejected with 413
    oversized = b"x" * (MAX_IMAGE_BYTES + 1)
    too_big = client.post("/v1/plates/read", files={"file": ("big.jpg", oversized, "image/jpeg")})
    assert too_big.status_code == 413

    # Corrupt image rejected with 400
    bad_img = client.post("/v1/plates/read", files={"file": ("bad.jpg", b"not-an-image", "image/jpeg")})
    assert bad_img.status_code == 400

    # Unavailable backend returns 503
    monkeypatch.setenv("LOCAL_API_BACKEND", "disabled")
    unavailable_client = TestClient(create_app())
    assert unavailable_client.get("/health").json()["ready"] is False
    unavail = unavailable_client.post("/v1/plates/read", files={"file": ("plate.jpg", jpg_bytes, "image/jpeg")})
    assert unavail.status_code == 503


def test_demo_results_bundle_validates_with_media_and_crops(tmp_path: Path) -> None:
    sample_job = json.loads((SAMPLE_RESULTS_DIR / "job.json").read_text("utf-8"))
    built_zip = build_demo_bundle.build_demo_bundle(output_zip=tmp_path / "results_7f3c2a_demo.zip")
    assert built_zip.is_file()

    validated = vision_core.validate_results_zip(built_zip, job=sample_job, require_media=True)
    assert validated["manifest"]["job_id"] == "7f3c2a"
    assert validated["manifest"]["counts"] == {"plate_reads": 5, "fingerprints": 2, "occupancy": 10}
    assert all(r["crop"] and r["crop"].startswith("crops/") for r in validated["plate_reads"])

    # Also verify pre-generated bundle under data/results_7f3c2a_demo.zip when present
    repo_demo_zip = REPO_ROOT / "data" / "results_7f3c2a_demo.zip"
    assert repo_demo_zip.is_file(), f"Missing demo zip: {repo_demo_zip}"
    vision_core.validate_results_zip(repo_demo_zip, job=sample_job, require_media=True)


def test_evaluate_accuracy_outputs_and_reid_calibration(tmp_path: Path) -> None:
    json_out = tmp_path / "accuracy_report.json"
    md_out = tmp_path / "VISION_ACCURACY.md"
    report = evaluate_accuracy.run_evaluation(report_json_path=json_out, report_md_path=md_out)

    assert json_out.is_file()
    assert md_out.is_file()
    md_text = md_out.read_text("utf-8")
    assert "SYNTHETIC" in md_text
    assert "REAL POLISH PLATES" in md_text
    assert "pending" in md_text.lower()

    # Synthetic 3-clip scenario expectations
    syn = report["synthetic"]
    assert all(g["voted_exact_accepted"] for g in syn["gate_clips"])
    assert syn["lot_clip"]["debounced_slot_accuracy"] == 1.0
    assert syn["lot_clip"]["debounced_states"]["S1-07"] == [False, False, False, False, True, True]

    # Re-ID calibration must safely block look-alike white sedans at default (0.70, 0.10)
    sweep = report["reid_calibration"]["threshold_sweep"]
    default_row = next(r for r in sweep if math.isclose(r["minScore"], 0.70) and math.isclose(r["minMargin"], 0.10))
    assert default_row["wrong_auto_matches"] == 0
    assert default_row["lookalike_safely_escalated"] == 2
