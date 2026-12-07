"""Fetch public benchmark clips (where directly reachable) and generate
the deterministic 3-clip synthetic scenario for offline M6a/M6b replay.
"""

from __future__ import annotations

import argparse
import csv
import json
import sys
import tempfile
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

import cv2
import numpy as np

# Allow execution both as `python inference/fetch_datasets.py` and `python -m inference.fetch_datasets`.
_REPO_INFERENCE_DIR = Path(__file__).resolve().parent
_COLAB_DIR = _REPO_INFERENCE_DIR / "colab"
if str(_COLAB_DIR) not in sys.path:
    sys.path.insert(0, str(_COLAB_DIR))

from vision_core import to_browser_mp4  # noqa: E402

AGH_PAGE_URL = "https://qoe.agh.edu.pl/parking-database/"
AGH_CSV_URL = "https://qoe.agh.edu.pl/wp-content/uploads/2021/04/VQ_KT_AGH_PARGING_LOT.csv"
AGH_CLIPS = [
    ("src1", "KMI77EV", "https://qoe.agh.edu.pl/wp-content/uploads/2021/02/agh_src1_hrc0.avi"),
    ("src4", "KR154GK", "https://qoe.agh.edu.pl/wp-content/uploads/2021/02/agh_src4_hrc0.avi"),
    ("src5", "KR439HA", "https://qoe.agh.edu.pl/wp-content/uploads/2021/02/agh_src5_hrc0.avi"),
    ("src6", "KR537CW", "https://qoe.agh.edu.pl/wp-content/uploads/2021/02/agh_src6_hrc0.avi"),
]

VEHICLE_REAR_README_URL = "https://raw.githubusercontent.com/icarofua/vehicle-rear/master/README.md"
VEHICLE_REAR_DATA_URL = "https://www.inf.ufpr.br/vri/databases/vehicle-reid/data.tgz"
VEHICLE_REAR_VIDEOS_URL = "https://www.inf.ufpr.br/vri/databases/vehicle-reid/videos.tgz"
PKLOT_URL = "https://universe.roboflow.com/moth-jc8nl/pklot-clwcd"

_USER_AGENT = "SmartParkingResearchFetcher/1.0 (+https://github.com/)"


def _head_url(url: str, timeout: int = 15) -> dict[str, Any]:
    req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": _USER_AGENT})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            length = resp.headers.get("Content-Length")
            return {
                "url": url,
                "reachable": True,
                "status": int(resp.status),
                "content_length": int(length) if length and length.isdigit() else None,
            }
    except Exception as exc:
        return {"url": url, "reachable": False, "error": str(exc)}


def _download_file(url: str, dst: Path, timeout: int = 60, force: bool = False) -> dict[str, Any]:
    dst.parent.mkdir(parents=True, exist_ok=True)
    if dst.exists() and dst.stat().st_size > 0 and not force:
        return {"path": str(dst), "bytes": dst.stat().st_size, "cached": True}
    tmp = dst.with_suffix(dst.suffix + ".part")
    req = urllib.request.Request(url, headers={"User-Agent": _USER_AGENT})
    total = 0
    with urllib.request.urlopen(req, timeout=timeout) as resp, open(tmp, "wb") as out_f:
        while chunk := resp.read(65536):
            out_f.write(chunk)
            total += len(chunk)
    tmp.replace(dst)
    return {"path": str(dst), "bytes": total, "cached": False}


def fetch_public_samples(
    out_dir: str | Path,
    agh_limit: int = 2,
    include_vehicle_rear: bool = False,
    transcode_agh_mp4: bool = True,
    force: bool = False,
    timeout: int = 60,
) -> dict[str, Any]:
    """Download directly reachable public clips (no login walls) into data/clips/public/."""
    root = Path(out_dir)
    agh_dir = root / "agh"
    vr_dir = root / "vehicle_rear"
    agh_dir.mkdir(parents=True, exist_ok=True)
    vr_dir.mkdir(parents=True, exist_ok=True)

    report: dict[str, Any] = {"agh": {"downloaded": [], "errors": []}, "vehicle_rear": {}, "pklot": {}}

    # 1. AGH Parking Database (Polish plates, direct .avi downloads + ground truth CSV)
    citation = (
        "AGH Parking Database (https://qoe.agh.edu.pl/parking-database/)\n"
        "Required citation: Mikolaj Leszczuk, Lucjan Janowski, Piotr Romaniak, Andrzej Glowacz, Ryszard Mirek,\n"
        "'Quality assessment for a licence plate recognition task based on a video streamed in limited networking conditions',\n"
        "MCSS 2011, Springer.\n"
    )
    (agh_dir / "ATTRIBUTION.txt").write_text(citation, encoding="utf-8", newline="\n")

    try:
        csv_meta = _download_file(AGH_CSV_URL, agh_dir / "VQ_KT_AGH_PARGING_LOT.csv", timeout=timeout, force=force)
        report["agh"]["ground_truth_csv"] = csv_meta
    except Exception as exc:
        report["agh"]["errors"].append(f"CSV download failed: {exc}")

    selected_agh = AGH_CLIPS[: max(0, agh_limit)]
    truth_rows: list[list[str]] = []
    for src_key, plate, url in selected_agh:
        avi_path = agh_dir / f"agh_{src_key}_hrc0.avi"
        try:
            dl = _download_file(url, avi_path, timeout=timeout, force=force)
            item: dict[str, Any] = {"clip": f"agh_{src_key}", "plate": plate, "avi": dl}
            if transcode_agh_mp4:
                mp4_path = agh_dir / f"agh_{src_key}_hrc0.mp4"
                if not mp4_path.exists() or mp4_path.stat().st_size == 0 or force:
                    to_browser_mp4(avi_path, mp4_path)
                item["mp4"] = {"path": str(mp4_path), "bytes": mp4_path.stat().st_size}
            report["agh"]["downloaded"].append(item)
            truth_rows.append([f"agh_{src_key}", "ENTRY", plate, ""])
        except Exception as exc:
            report["agh"]["errors"].append(f"{url}: {exc}")

    if truth_rows:
        with open(agh_dir / "truth.csv", "w", encoding="utf-8", newline="\n") as f:
            writer = csv.writer(f, lineterminator="\n")
            writer.writerow(["clip", "kind", "true_plate", "true_slot"])
            writer.writerows(truth_rows)

    # 2. Vehicle-Rear (Brazilian plates, multi-GB tarballs at ufpr.br)
    try:
        readme_meta = _download_file(VEHICLE_REAR_README_URL, vr_dir / "README.md", timeout=timeout, force=force)
        report["vehicle_rear"]["readme"] = readme_meta
    except Exception as exc:
        report["vehicle_rear"]["readme_error"] = str(exc)

    data_probe = _head_url(VEHICLE_REAR_DATA_URL, timeout=min(timeout, 15))
    videos_probe = _head_url(VEHICLE_REAR_VIDEOS_URL, timeout=min(timeout, 15))
    report["vehicle_rear"]["data_tgz"] = data_probe
    report["vehicle_rear"]["videos_tgz"] = videos_probe

    if include_vehicle_rear:
        for fname, url in (("data.tgz", VEHICLE_REAR_DATA_URL), ("videos.tgz", VEHICLE_REAR_VIDEOS_URL)):
            try:
                report["vehicle_rear"][f"downloaded_{fname}"] = _download_file(
                    url, vr_dir / fname, timeout=max(timeout, 600), force=force
                )
            except Exception as exc:
                report["vehicle_rear"][f"error_{fname}"] = str(exc)
    else:
        report["vehicle_rear"]["note"] = (
            "Tarballs are multi-GB (data.tgz ~6.45 GB, videos.tgz ~25.38 GB); "
            "pass --include-vehicle-rear to download full archives."
        )

    # 3. PKLot on Roboflow Universe (requires API key / account login for dataset archive export)
    report["pklot"] = {
        "url": PKLOT_URL,
        "status": "auth_required_for_dataset_export",
        "note": "Roboflow Universe dataset downloads require a Roboflow API key or browser sign-in.",
    }

    status_path = root / "sources_status.json"
    status_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    return report


def _draw_car_with_plate(
    canvas: np.ndarray,
    x1: int,
    y1: int,
    x2: int,
    y2: int,
    plate_text: str | None = None,
    body_bgr: tuple[int, int, int] = (175, 110, 45),
) -> None:
    """Draw a deterministic vehicle silhouette with distinctive features and optional crisp plate."""
    cv2.rectangle(canvas, (x1, y1), (x2, y2), body_bgr, -1)
    cv2.rectangle(canvas, (x1, y1), (x2, y2), (40, 40, 40), 2)
    w = x2 - x1
    h = y2 - y1
    # Windshield & roof accent so re-ID embeddings see consistent car appearance
    cv2.rectangle(
        canvas,
        (x1 + int(w * 0.14), y1 + int(h * 0.10)),
        (x2 - int(w * 0.14), y1 + int(h * 0.42)),
        (210, 225, 235),
        -1,
    )
    # Headlights
    cv2.rectangle(
        canvas,
        (x1 + int(w * 0.08), y1 + int(h * 0.50)),
        (x1 + int(w * 0.22), y1 + int(h * 0.62)),
        (225, 245, 255),
        -1,
    )
    cv2.rectangle(
        canvas,
        (x2 - int(w * 0.22), y1 + int(h * 0.50)),
        (x2 - int(w * 0.08), y1 + int(h * 0.62)),
        (225, 245, 255),
        -1,
    )
    # Bumper stripe
    cv2.rectangle(
        canvas,
        (x1 + 4, y2 - int(h * 0.18)),
        (x2 - 4, y2 - 4),
        (70, 70, 75),
        -1,
    )
    if plate_text:
        pw = max(110, int(w * 0.52))
        ph = max(32, int(h * 0.22))
        px1 = x1 + (w - pw) // 2
        py1 = y1 + int(h * 0.56)
        cv2.rectangle(canvas, (px1, py1), (px1 + pw, py1 + ph), (248, 248, 248), -1)
        cv2.rectangle(canvas, (px1, py1), (px1 + pw, py1 + ph), (20, 20, 20), 2)
        font = cv2.FONT_HERSHEY_SIMPLEX
        scale = 0.72
        thickness = 2
        (tw, th), _ = cv2.getTextSize(plate_text, font, scale, thickness)
        tx = px1 + max(4, (pw - tw) // 2)
        ty = py1 + (ph + th) // 2
        cv2.putText(canvas, plate_text, (tx, ty), font, scale, (15, 15, 15), thickness, cv2.LINE_AA)


def _write_h264_clip(frames_list: list[np.ndarray], dst: Path, fps: float = 25.0) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    h, w = frames_list[0].shape[:2]
    with tempfile.TemporaryDirectory() as tmp:
        raw_avi = Path(tmp) / f"{dst.stem}_raw.avi"
        writer = cv2.VideoWriter(str(raw_avi), cv2.VideoWriter_fourcc(*"MJPG"), fps, (w, h))
        if not writer.isOpened():
            raise RuntimeError(f"Failed to open OpenCV VideoWriter for {raw_avi}")
        try:
            for frame in frames_list:
                writer.write(frame)
        finally:
            writer.release()
        to_browser_mp4(raw_avi, dst)


def generate_synthetic_scenario(out_dir: str | Path, overwrite: bool = True) -> dict[str, Any]:
    """Create deterministic 3-clip synthetic scenario (entry_01.mp4, lot_01.mp4, exit_01.mp4, truth.csv, job.json)."""
    root = Path(out_dir)
    root.mkdir(parents=True, exist_ok=True)
    w, h, fps = 640, 360, 25.0

    entry_path = root / "entry_01.mp4"
    lot_path = root / "lot_01.mp4"
    exit_path = root / "exit_01.mp4"
    truth_path = root / "truth.csv"
    job_path = root / "job.json"

    if overwrite or not entry_path.exists():
        entry_frames: list[np.ndarray] = []
        for idx in range(75):  # 3.0s @ 25fps
            img = np.full((h, w, 3), (58, 62, 66), dtype=np.uint8)
            cv2.rectangle(img, (0, 0), (w, 120), (145, 165, 185), -1)  # sky/canopy
            cv2.putText(img, "SADDAR LOT - ENTRY GATE", (24, 42), cv2.FONT_HERSHEY_SIMPLEX, 0.8, (25, 25, 25), 2)
            cv2.putText(img, f"t={idx * 40}ms", (24, 74), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (40, 40, 40), 1)
            # Gate barrier arm rising after 1s
            arm_angle = min(1.0, max(0.0, (idx - 25) / 25.0))
            end_x = int(520 - 160 * arm_angle)
            end_y = int(165 - 120 * arm_angle)
            cv2.line(img, (520, 165), (end_x, end_y), (40, 40, 230), 6)
            # Car approaching smoothly (deterministic shift)
            dx = int((idx - 37) * 0.6)
            _draw_car_with_plate(img, 180 + dx, 130, 460 + dx, 315, plate_text="ABC-123")
            entry_frames.append(img)
        _write_h264_clip(entry_frames, entry_path, fps=fps)

    if overwrite or not lot_path.exists():
        lot_frames: list[np.ndarray] = []
        # Slot polygons matching docs/contracts/sample_results/job.json
        s1_07 = (int(0.10 * w), int(0.45 * h), int(0.38 * w), int(0.72 * h))
        s1_02 = (int(0.42 * w), int(0.45 * h), int(0.68 * w), int(0.72 * h))
        for idx in range(150):  # 6.0s @ 25fps -> t_ms samples 0, 1000, 2000, 3000, 4000, 5000
            img = np.full((h, w, 3), (62, 66, 70), dtype=np.uint8)
            cv2.putText(img, "SADDAR LOT - OVERHEAD CAM", (20, 36), cv2.FONT_HERSHEY_SIMPLEX, 0.75, (230, 230, 230), 2)
            # Driving lane markings
            cv2.line(img, (20, 115), (w - 20, 115), (210, 210, 210), 2)
            # Painted parking bays
            for label, (sx1, sy1, sx2, sy2) in (("S1-07", s1_07), ("S1-02", s1_02)):
                cv2.rectangle(img, (sx1, sy1), (sx2, sy2), (225, 225, 225), 2)
                cv2.putText(img, label, (sx1 + 8, sy2 + 24), cv2.FONT_HERSHEY_SIMPLEX, 0.65, (230, 230, 180), 2)
            t_ms = idx * 40
            if t_ms >= 1500:
                # Car parks cleanly inside S1-07 (>80% coverage) for t >= 1500ms
                _draw_car_with_plate(
                    img,
                    s1_07[0] + 10,
                    s1_07[1] + 6,
                    s1_07[2] - 10,
                    s1_07[3] - 6,
                    plate_text="ABC-123",
                )
            else:
                # Car still driving in upper lane before entering S1-07
                lane_x = 40 + idx * 3
                _draw_car_with_plate(img, lane_x, 38, lane_x + 150, 110, plate_text=None)
            lot_frames.append(img)
        _write_h264_clip(lot_frames, lot_path, fps=fps)

    if overwrite or not exit_path.exists():
        exit_frames: list[np.ndarray] = []
        for idx in range(75):  # 3.0s @ 25fps
            img = np.full((h, w, 3), (58, 62, 66), dtype=np.uint8)
            cv2.rectangle(img, (0, 0), (w, 120), (150, 170, 190), -1)
            cv2.putText(img, "SADDAR LOT - EXIT GATE", (24, 42), cv2.FONT_HERSHEY_SIMPLEX, 0.8, (25, 25, 25), 2)
            cv2.putText(img, f"t={idx * 40}ms", (24, 74), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (40, 40, 40), 1)
            dx = int((idx - 37) * 0.5)
            _draw_car_with_plate(img, 180 + dx, 130, 460 + dx, 315, plate_text="ABC-123")
            exit_frames.append(img)
        _write_h264_clip(exit_frames, exit_path, fps=fps)

    if overwrite or not truth_path.exists():
        with open(truth_path, "w", encoding="utf-8", newline="\n") as f:
            writer = csv.writer(f, lineterminator="\n")
            writer.writerow(["clip", "kind", "true_plate", "true_slot"])
            writer.writerow(["entry_01", "ENTRY", "ABC123", ""])
            writer.writerow(["lot_01", "LOT", "", "S1-07"])
            writer.writerow(["exit_01", "EXIT", "ABC123", ""])

    if overwrite or not job_path.exists():
        job_spec = {
            "schema_version": 1,
            "job_id": "synthetic_7f3c2a",
            "clips": [
                {"id": "entry_01", "kind": "ENTRY", "file": "entry_01.mp4"},
                {
                    "id": "lot_01",
                    "kind": "LOT",
                    "file": "lot_01.mp4",
                    "slots": [
                        {
                            "slot": "S1-02",
                            "polygon": [[0.42, 0.45], [0.68, 0.45], [0.68, 0.72], [0.42, 0.72]],
                        },
                        {
                            "slot": "S1-07",
                            "polygon": [[0.10, 0.45], [0.38, 0.45], [0.38, 0.72], [0.10, 0.72]],
                        },
                    ],
                },
                {"id": "exit_01", "kind": "EXIT", "file": "exit_01.mp4"},
            ],
        }
        job_path.write_text(json.dumps(job_spec, indent=2) + "\n", encoding="utf-8", newline="\n")

    return {
        "dir": str(root),
        "files": {
            "entry_01.mp4": entry_path.stat().st_size,
            "lot_01.mp4": lot_path.stat().st_size,
            "exit_01.mp4": exit_path.stat().st_size,
            "truth.csv": truth_path.stat().st_size,
            "job.json": job_path.stat().st_size,
        },
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Fetch public parking clips and generate offline synthetic clips.")
    default_data_root = _REPO_INFERENCE_DIR.parent / "data" / "clips"
    parser.add_argument("--public-dir", type=Path, default=default_data_root / "public")
    parser.add_argument("--synthetic-dir", type=Path, default=default_data_root / "synthetic")
    parser.add_argument("--agh-limit", type=int, default=2, help="Number of AGH clips to download (default: 2)")
    parser.add_argument("--include-vehicle-rear", action="store_true", help="Download multi-GB Vehicle-Rear tarballs")
    parser.add_argument("--synthetic-only", action="store_true", help="Skip network downloads; generate synthetic clips only")
    parser.add_argument("--public-only", action="store_true", help="Skip synthetic clip generation")
    parser.add_argument("--force", action="store_true", help="Re-download existing files")
    args = parser.parse_args(argv)

    summary: dict[str, Any] = {}
    if not args.synthetic_only:
        summary["public"] = fetch_public_samples(
            args.public_dir,
            agh_limit=args.agh_limit,
            include_vehicle_rear=args.include_vehicle_rear,
            force=args.force,
        )
    if not args.public_only:
        summary["synthetic"] = generate_synthetic_scenario(args.synthetic_dir, overwrite=True)

    print(json.dumps(summary, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
