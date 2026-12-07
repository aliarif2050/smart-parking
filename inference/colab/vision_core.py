"""Pure perception core for Smart Parking (Schema Version 1).

Runs video frame sampling, vehicle/plate cropping, slot polygon overlap,
L2-normalized embedding aggregation, H.264 browser transcoding, and
SHA-256 manifest + results_<job_id>.zip packaging.
"""

from __future__ import annotations

import hashlib
import json
import math
import re
import subprocess
import tempfile
import zipfile
from pathlib import Path
from typing import Any, Callable, Iterable, Iterator

import cv2
import numpy as np

SCHEMA = 1
VEHICLES = {"car", "truck", "bus", "motorcycle"}

_JOB_ID_RE = re.compile(r"^[A-Za-z0-9_-]{1,32}$")
_CLIP_ID_RE = re.compile(r"^[a-z0-9_]{1,40}$")
_SLOT_LABEL_RE = re.compile(r"^[A-Z0-9]{1,16}-[0-9]{2}$")
_SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
_VALID_KINDS = {"ENTRY", "EXIT", "LOT"}
_MAX_ZIP_FILES = 5000
_MAX_ZIP_BYTES = 500 * 1024 * 1024


def frames(path: str | Path, per_second: float) -> Iterator[tuple[int, np.ndarray]]:
    """Yield (time_ms, BGR frame) at approximately per_second frames a second."""
    if per_second <= 0:
        raise ValueError(f"per_second must be positive, got {per_second}")
    cap = cv2.VideoCapture(str(path))
    if not cap.isOpened():
        cap.release()
        raise ValueError(f"cannot open {path}")
    try:
        raw_fps = cap.get(cv2.CAP_PROP_FPS)
        fps = float(raw_fps) if raw_fps and math.isfinite(raw_fps) and raw_fps > 0 else 25.0
        step = max(1, round(fps / per_second))
        i = 0
        while True:
            ok, img = cap.read()
            if not ok:
                break
            if i % step == 0:
                yield round(i * 1000 / fps), img
            i += 1
    finally:
        cap.release()


def crop(img: np.ndarray, box: Iterable[float], pad: float = 0.0) -> np.ndarray:
    """Crop BGR image around [x1, y1, x2, y2] with optional fractional padding."""
    x1, y1, x2, y2 = (float(v) for v in box)
    if x2 <= x1 or y2 <= y1:
        return img[0:0, 0:0]
    px, py = (x2 - x1) * pad, (y2 - y1) * pad
    h, w = img.shape[:2]
    y_start = max(0, int(y1 - py))
    y_end = min(h, int(y2 + py))
    x_start = max(0, int(x1 - px))
    x_end = min(w, int(x2 + px))
    if y_end <= y_start or x_end <= x_start:
        return img[0:0, 0:0]
    return img[y_start:y_end, x_start:x_end]


def _polygon_area_shoelace(pts: list[tuple[float, float]]) -> float:
    n = len(pts)
    if n < 3:
        return 0.0
    total = 0.0
    for idx in range(n):
        x1, y1 = pts[idx]
        x2, y2 = pts[(idx + 1) % n]
        total += x1 * y2 - x2 * y1
    return abs(total) * 0.5


def _is_convex_polygon(pts: list[tuple[float, float]]) -> bool:
    if len(pts) < 3:
        return False
    sign = 0
    n = len(pts)
    for idx in range(n):
        x0, y0 = pts[idx]
        x1, y1 = pts[(idx + 1) % n]
        x2, y2 = pts[(idx + 2) % n]
        cross = (x1 - x0) * (y2 - y1) - (y1 - y0) * (x2 - x1)
        if abs(cross) <= 1e-12:
            continue
        cur = 1 if cross > 0 else -1
        if sign == 0:
            sign = cur
        elif sign != cur:
            return False
    return sign != 0


def coverage(box: Iterable[float], polygon: Iterable[Iterable[float]]) -> float:
    """Share of the slot polygon that the vehicle box covers, clamped to [0.0, 1.0]."""
    x1, y1, x2, y2 = (float(v) for v in box)
    pts = [(float(px), float(py)) for px, py in polygon]
    if x2 <= x1 or y2 <= y1 or len(pts) < 3:
        return 0.0
    rect = np.array([[x1, y1], [x2, y1], [x2, y2], [x1, y2]], np.float32)
    poly = np.array(pts, np.float32)
    area = float(cv2.contourArea(poly))
    if area <= 0.0:
        return 0.0
    inter, _ = cv2.intersectConvexConvex(rect, poly)
    ratio = float(inter / area)
    if not math.isfinite(ratio):
        return 0.0
    return max(0.0, min(1.0, ratio))


def unit(vec: Any) -> list[float] | None:
    """Return L2-normalized embedding as 6-decimal floats, or None if unusable."""
    if vec is None:
        return None
    arr = np.asarray(vec, dtype=np.float64).ravel()
    if arr.size == 0 or not np.all(np.isfinite(arr)):
        return None
    n = float(np.linalg.norm(arr))
    if not math.isfinite(n) or n < 1e-6:
        return None
    return [round(float(v) / n, 6) for v in arr]


def process_gate(
    clip: dict[str, Any],
    src: str | Path,
    out: str | Path,
    models: Any,
) -> tuple[list[dict[str, Any]], list[float] | None]:
    """Process an ENTRY or EXIT clip at ~5 fps, returning OCR reads and mean vehicle fingerprint."""
    out_path = Path(out)
    (out_path / "crops").mkdir(parents=True, exist_ok=True)
    reads: list[dict[str, Any]] = []
    best: list[tuple[int, np.ndarray]] = []
    for t, img in frames(src, 5):
        cars = [d for d in models.vehicles(img) if d.get("name") in VEHICLES]
        if not cars:
            continue
        box = max((d["box"] for d in cars), key=lambda b: max(0.0, b[2] - b[0]) * max(0.0, b[3] - b[1]))
        car = crop(img, box)
        if car.size == 0:
            continue
        best.append((int(car.shape[0] * car.shape[1]), car))
        for idx, p in enumerate(models.plates(car)):
            plate = crop(car, p["box"], 0.08)
            if plate.size == 0:
                continue
            upscaled = cv2.resize(plate, None, fx=3, fy=3, interpolation=cv2.INTER_CUBIC)
            raw_val, conf_val = models.read(upscaled)
            raw = str(raw_val or "").strip()
            if not raw:
                continue
            conf = float(conf_val)
            if not math.isfinite(conf):
                continue
            conf = max(0.0, min(1.0, conf))
            suffix = f"_{idx}" if idx > 0 else ""
            name = f"crops/{clip['id']}_{t}{suffix}.jpg"
            cv2.imwrite(str(out_path / name), plate)
            reads.append(
                {
                    "clip": clip["id"],
                    "t_ms": int(t),
                    "raw": raw[:64],
                    "confidence": round(conf, 4),
                    "crop": name,
                }
            )
    best.sort(key=lambda x: -x[0])
    embs = []
    for _, c in best[:5]:
        emb = models.embed(c)
        if emb is not None:
            arr = np.asarray(emb, dtype=np.float64).ravel()
            if arr.size > 0 and np.all(np.isfinite(arr)):
                embs.append(arr)
    vec = np.mean(embs, axis=0) if embs else None
    return reads, unit(vec)


def process_lot(
    clip: dict[str, Any],
    src: str | Path,
    out: str | Path,
    models: Any,
) -> list[dict[str, Any]]:
    """Report every declared slot once per second; cap per-slot embeddings to 5 consecutive occupied frames."""
    del out  # Unused directly here; preserved in signature for contract alignment.
    rows: list[dict[str, Any]] = []
    run: dict[str, int] = {}
    for t, img in frames(src, 1):
        h, w = img.shape[:2]
        cars = [d["box"] for d in models.vehicles(img) if d.get("name") in VEHICLES]
        polys = {
            s["slot"]: [(float(x) * w, float(y) * h) for x, y in s["polygon"]]
            for s in clip["slots"]
        }
        owner: dict[str, tuple[float, Any]] = {}
        if polys:
            for box in cars:  # A vehicle claims at most its single highest-overlap slot.
                cov, slot = max((coverage(box, p), s) for s, p in polys.items())
                if cov >= 0.5 and cov > owner.get(slot, (0.0, None))[0]:
                    owner[slot] = (cov, box)
        for slot in polys:
            hit = owner.get(slot)
            run[slot] = run.get(slot, 0) + 1 if hit else 0
            row: dict[str, Any] = {
                "clip": clip["id"],
                "t_ms": int(t),
                "slot": slot,
                "occupied": bool(hit),
                "coverage": round(hit[0], 3) if hit else 0.0,
            }
            if hit and run[slot] <= 5:  # First 5 consecutive occupied frames carry appearance embedding.
                car_crop = crop(img, hit[1])
                if car_crop.size > 0:
                    emb = unit(models.embed(car_crop))
                    if emb is not None:
                        row["embedding"] = emb
            rows.append(row)
    return rows


def to_browser_mp4(src: str | Path, dst: str | Path) -> Path:
    """Transcode source video to muted H.264/yuv420p MP4 with faststart for browser playback."""
    dst_path = Path(dst)
    dst_path.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(
        [
            "ffmpeg",
            "-y",
            "-loglevel",
            "error",
            "-i",
            str(src),
            "-an",
            "-c:v",
            "libx264",
            "-pix_fmt",
            "yuv420p",
            "-vf",
            "scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p",
            "-color_range",
            "tv",
            "-movflags",
            "+faststart",
            str(dst_path),
        ],
        check=True,
    )
    return dst_path


def _is_safe_rel_posix(rel: str) -> bool:
    if not isinstance(rel, str) or not rel or rel.startswith("/") or "\\" in rel:
        return False
    if ":" in rel.split("/")[0]:
        return False
    parts = rel.split("/")
    return all(part not in ("", ".", "..") for part in parts)


def validate_job_spec(job: dict[str, Any]) -> None:
    """Validate job.json strictly against Vision Schema v1."""
    if not isinstance(job, dict):
        raise ValueError("job.json root must be a JSON object")
    if job.get("schema_version") != SCHEMA:
        raise ValueError(
            f"Unsupported schema_version: {job.get('schema_version')!r}; expected {SCHEMA}"
        )
    job_id = job.get("job_id")
    if not isinstance(job_id, str) or not _JOB_ID_RE.match(job_id):
        raise ValueError(f"Invalid job_id: {job_id!r}")
    clips = job.get("clips")
    if not isinstance(clips, list) or not clips:
        raise ValueError("job.json clips must be a non-empty list")

    seen_ids: set[str] = set()
    for clip in clips:
        if not isinstance(clip, dict):
            raise ValueError("Each clip entry must be an object")
        cid = clip.get("id")
        if not isinstance(cid, str) or not _CLIP_ID_RE.match(cid):
            raise ValueError(f"Invalid clip id: {cid!r}")
        if cid in seen_ids:
            raise ValueError(f"Duplicate clip id: {cid!r}")
        seen_ids.add(cid)

        kind = clip.get("kind")
        if kind not in _VALID_KINDS:
            raise ValueError(f"Invalid clip kind for {cid}: {kind!r}")

        rel_file = clip.get("file")
        if not _is_safe_rel_posix(rel_file):
            raise ValueError(f"Unsafe or invalid clip file path for {cid}: {rel_file!r}")

        slots = clip.get("slots")
        if kind == "LOT":
            if not isinstance(slots, list) or not slots:
                raise ValueError(f"LOT clip {cid} requires non-empty slots")
            seen_slots: set[str] = set()
            for slot_obj in slots:
                if not isinstance(slot_obj, dict):
                    raise ValueError(f"Slot entry in {cid} must be an object")
                label = slot_obj.get("slot")
                if not isinstance(label, str) or not _SLOT_LABEL_RE.match(label):
                    raise ValueError(f"Invalid slot label in {cid}: {label!r}")
                if label in seen_slots:
                    raise ValueError(f"Duplicate slot {label} in {cid}")
                seen_slots.add(label)
                poly = slot_obj.get("polygon")
                if not isinstance(poly, list) or len(poly) < 3:
                    raise ValueError(f"Slot {label} polygon must have at least 3 vertices")
                pts: list[tuple[float, float]] = []
                for pair in poly:
                    if not isinstance(pair, list) or len(pair) != 2:
                        raise ValueError(f"Invalid polygon vertex in {label}: {pair!r}")
                    x, y = float(pair[0]), float(pair[1])
                    if not (math.isfinite(x) and math.isfinite(y) and 0.0 <= x <= 1.0 and 0.0 <= y <= 1.0):
                        raise ValueError(f"Polygon vertex out of [0,1] bounds in {label}: {pair!r}")
                    pts.append((x, y))
                if _polygon_area_shoelace(pts) <= 0.0 or not _is_convex_polygon(pts):
                    raise ValueError(f"Polygon for {label} must be convex with positive area")


def _write_jsonl(path: Path, rows: list[dict[str, Any]]) -> None:
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        for row in rows:
            f.write(json.dumps(row, separators=(",", ":")) + "\n")


def _write_outputs(
    out_path: Path,
    job_id: str,
    versions: dict[str, str],
    reads: list[dict[str, Any]],
    prints: list[dict[str, Any]],
    occ: list[dict[str, Any]],
) -> tuple[list[Path], Path]:
    for name, rows in (("plate_reads", reads), ("fingerprints", prints), ("occupancy", occ)):
        _write_jsonl(out_path / f"{name}.jsonl", rows)

    files = sorted(
        (p for p in out_path.rglob("*") if p.is_file() and p.name != "manifest.json"),
        key=lambda p: p.relative_to(out_path).as_posix(),
    )
    manifest = {
        "schema_version": SCHEMA,
        "job_id": job_id,
        "versions": {str(k): str(v) for k, v in versions.items()},
        "counts": {
            "plate_reads": len(reads),
            "fingerprints": len(prints),
            "occupancy": len(occ),
        },
        "sha256": {
            p.relative_to(out_path).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
            for p in files
        },
    }
    manifest_path = out_path / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8", newline="\n")
    return files, manifest_path


def run_job(
    job_dir: str | Path,
    out: str | Path,
    models: Any,
    versions: dict[str, str],
    on_clip_done: Callable[[str, int, int], None] | None = None,
) -> Path:
    """Execute perception over all clips in job.json and build results_<job_id>.zip."""
    job_root = Path(job_dir).resolve()
    out_path = Path(out).resolve()
    job = json.loads((job_root / "job.json").read_text("utf-8"))
    validate_job_spec(job)

    for d in ("crops", "video"):
        (out_path / d).mkdir(parents=True, exist_ok=True)

    reads: list[dict[str, Any]] = []
    prints: list[dict[str, Any]] = []
    occ: list[dict[str, Any]] = []
    clips = job["clips"]
    total = len(clips)

    for idx, clip in enumerate(clips, start=1):
        src = (job_root / clip["file"]).resolve()
        if not src.is_relative_to(job_root):
            raise ValueError(f"Clip path escapes job directory: {clip['file']}")
        if not src.is_file():
            raise FileNotFoundError(f"Missing clip file: {src}")

        if clip["kind"] in ("ENTRY", "EXIT"):
            r, v = process_gate(clip, src, out_path, models)
            reads.extend(r)
            if v is not None:
                prints.append({"clip": clip["id"], "embedding": v})
        else:
            occ.extend(process_lot(clip, src, out_path, models))

        to_browser_mp4(src, out_path / "video" / f"{clip['id']}.mp4")
        # Save incremental progress after each clip so Colab disconnects never lose completed work.
        _write_outputs(out_path, job["job_id"], versions, reads, prints, occ)
        if on_clip_done is not None:
            on_clip_done(clip["id"], idx, total)
        else:
            print(f"[{idx}/{total}] {clip['id']} done")

    files, manifest_path = _write_outputs(out_path, job["job_id"], versions, reads, prints, occ)
    target = out_path.parent / f"results_{job['job_id']}.zip"
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as z:
        for p in [manifest_path, *files]:
            z.write(p, p.relative_to(out_path).as_posix())
    return target


def _read_utf8_lf_bytes(path: Path) -> str:
    raw = path.read_bytes()
    if raw.startswith(b"\xef\xbb\xbf"):
        raise ValueError(f"{path.name} must not contain a UTF-8 BOM")
    if b"\r\n" in raw:
        raise ValueError(f"{path.name} must use LF line endings, found CRLF")
    return raw.decode("utf-8")


def _parse_jsonl(path: Path) -> list[dict[str, Any]]:
    text = _read_utf8_lf_bytes(path)
    records: list[dict[str, Any]] = []
    for lineno, line in enumerate(text.splitlines(), start=1):
        if not line.strip():
            continue
        try:
            obj = json.loads(line)
        except json.JSONDecodeError as exc:
            raise ValueError(f"{path.name}:{lineno}: malformed JSON ({exc})") from exc
        if not isinstance(obj, dict):
            raise ValueError(f"{path.name}:{lineno}: JSONL row must be an object")
        records.append(obj)
    return records


def _validate_embedding(
    vec: Any,
    location: str,
    expected_dim: int | None,
) -> int:
    if not isinstance(vec, list) or not vec:
        raise ValueError(f"{location}: embedding must be a non-empty list")
    floats: list[float] = []
    for val in vec:
        if isinstance(val, bool) or not isinstance(val, (int, float)):
            raise ValueError(f"{location}: embedding values must be numbers")
        fval = float(val)
        if not math.isfinite(fval):
            raise ValueError(f"{location}: embedding contains non-finite value")
        floats.append(fval)
    norm = math.sqrt(sum(x * x for x in floats))
    if norm < 1e-6:
        raise ValueError(f"{location}: embedding norm {norm} < 1e-6")
    if expected_dim is not None and len(floats) != expected_dim:
        raise ValueError(
            f"{location}: embedding dim {len(floats)} differs from expected {expected_dim}"
        )
    return len(floats)


def validate_results_dir(
    results_dir: str | Path,
    job: dict[str, Any] | None = None,
    require_media: bool = False,
    ignore_files: Iterable[str] | None = None,
) -> dict[str, Any]:
    """Validate an unpacked results directory against Vision Schema v1.

    Checks manifest schema/job_id/versions/counts, exact SHA-256 digests without
    unlisted or missing files, UTF-8/LF JSONL syntax, value domains, embedding
    dimensional consistency, and optional job.json cross-references.
    """
    root = Path(results_dir).resolve()
    manifest_path = root / "manifest.json"
    if not manifest_path.is_file():
        raise ValueError("Missing manifest.json at results root")

    manifest = json.loads(_read_utf8_lf_bytes(manifest_path))
    if not isinstance(manifest, dict):
        raise ValueError("manifest.json must be a JSON object")
    if manifest.get("schema_version") != SCHEMA:
        raise ValueError(
            f"manifest.json schema_version={manifest.get('schema_version')!r}; expected {SCHEMA}"
        )
    job_id = manifest.get("job_id")
    if not isinstance(job_id, str) or not _JOB_ID_RE.match(job_id):
        raise ValueError(f"Invalid manifest job_id: {job_id!r}")

    if job is not None:
        validate_job_spec(job)
        if job["job_id"] != job_id:
            raise ValueError(f"manifest job_id {job_id!r} != job.json {job['job_id']!r}")

    versions = manifest.get("versions")
    if not isinstance(versions, dict) or not all(
        isinstance(k, str) and isinstance(v, str) for k, v in versions.items()
    ):
        raise ValueError("manifest.json versions must be object<string, string>")

    for required_jsonl in ("plate_reads.jsonl", "fingerprints.jsonl", "occupancy.jsonl"):
        if not (root / required_jsonl).is_file():
            raise ValueError(f"Missing required file: {required_jsonl}")

    sha_map = manifest.get("sha256")
    if not isinstance(sha_map, dict):
        raise ValueError("manifest.json sha256 must be an object")

    ignored = set(ignore_files or ())
    actual_files = {
        p.relative_to(root).as_posix(): p
        for p in root.rglob("*")
        if p.is_file() and p.name != "manifest.json" and p.relative_to(root).as_posix() not in ignored
    }
    declared_keys = set(sha_map.keys())
    actual_keys = set(actual_files.keys())

    unlisted = sorted(actual_keys - declared_keys)
    if unlisted:
        raise ValueError(f"Unlisted files not present in manifest sha256: {unlisted}")
    missing = sorted(declared_keys - actual_keys)
    if missing:
        raise ValueError(f"Files declared in manifest sha256 missing on disk: {missing}")

    for rel, expected_hex in sha_map.items():
        if not isinstance(expected_hex, str) or not _SHA256_RE.match(expected_hex):
            raise ValueError(f"Invalid SHA-256 hex digest format for {rel}: {expected_hex!r}")
        actual_hex = hashlib.sha256(actual_files[rel].read_bytes()).hexdigest()
        if actual_hex != expected_hex:
            raise ValueError(f"SHA-256 mismatch for {rel}: expected {expected_hex}, got {actual_hex}")

    plate_reads = _parse_jsonl(root / "plate_reads.jsonl")
    fingerprints = _parse_jsonl(root / "fingerprints.jsonl")
    occupancy = _parse_jsonl(root / "occupancy.jsonl")

    counts = manifest.get("counts")
    if not isinstance(counts, dict):
        raise ValueError("manifest.json counts must be an object")
    expected_counts = {
        "plate_reads": len(plate_reads),
        "fingerprints": len(fingerprints),
        "occupancy": len(occupancy),
    }
    for key, actual_cnt in expected_counts.items():
        if counts.get(key) != actual_cnt:
            raise ValueError(
                f"manifest counts.{key}={counts.get(key)!r} != actual {actual_cnt}"
            )

    clip_by_id: dict[str, dict[str, Any]] = {}
    slots_by_clip: dict[str, set[str]] = {}
    if job is not None:
        for c in job["clips"]:
            clip_by_id[c["id"]] = c
            if c["kind"] == "LOT":
                slots_by_clip[c["id"]] = {s["slot"] for s in c["slots"]}
        if require_media:
            for cid in clip_by_id:
                vid_rel = f"video/{cid}.mp4"
                if vid_rel not in actual_files:
                    raise ValueError(f"Missing transcoded browser video {vid_rel}")

    for idx, row in enumerate(plate_reads, start=1):
        loc = f"plate_reads.jsonl:{idx}"
        clip_id = row.get("clip")
        if not isinstance(clip_id, str) or not _CLIP_ID_RE.match(clip_id):
            raise ValueError(f"{loc}: invalid clip {clip_id!r}")
        if clip_by_id and (clip_id not in clip_by_id or clip_by_id[clip_id]["kind"] not in ("ENTRY", "EXIT")):
            raise ValueError(f"{loc}: clip {clip_id!r} is not an ENTRY/EXIT clip in job")
        t_ms = row.get("t_ms")
        if isinstance(t_ms, bool) or not isinstance(t_ms, int) or t_ms < 0:
            raise ValueError(f"{loc}: invalid t_ms {t_ms!r}")
        raw = row.get("raw")
        if not isinstance(raw, str) or not raw.strip() or len(raw) > 64:
            raise ValueError(f"{loc}: invalid raw OCR text {raw!r}")
        conf = row.get("confidence")
        if isinstance(conf, bool) or not isinstance(conf, (int, float)) or not (0.0 <= float(conf) <= 1.0):
            raise ValueError(f"{loc}: invalid confidence {conf!r}")
        if "crop" not in row:
            raise ValueError(f"{loc}: missing required crop field (may be null)")
        crop_rel = row["crop"]
        if crop_rel is not None:
            if not isinstance(crop_rel, str) or not crop_rel.startswith("crops/") or crop_rel not in actual_files:
                raise ValueError(f"{loc}: invalid or missing crop path {crop_rel!r}")

    emb_dim: int | None = None
    for idx, row in enumerate(fingerprints, start=1):
        loc = f"fingerprints.jsonl:{idx}"
        clip_id = row.get("clip")
        if not isinstance(clip_id, str) or not _CLIP_ID_RE.match(clip_id):
            raise ValueError(f"{loc}: invalid clip {clip_id!r}")
        if clip_by_id and (clip_id not in clip_by_id or clip_by_id[clip_id]["kind"] not in ("ENTRY", "EXIT")):
            raise ValueError(f"{loc}: clip {clip_id!r} is not an ENTRY/EXIT clip in job")
        emb_dim = _validate_embedding(row.get("embedding"), loc, emb_dim)

    for idx, row in enumerate(occupancy, start=1):
        loc = f"occupancy.jsonl:{idx}"
        clip_id = row.get("clip")
        if not isinstance(clip_id, str) or not _CLIP_ID_RE.match(clip_id):
            raise ValueError(f"{loc}: invalid clip {clip_id!r}")
        if clip_by_id and (clip_id not in clip_by_id or clip_by_id[clip_id]["kind"] != "LOT"):
            raise ValueError(f"{loc}: clip {clip_id!r} is not a LOT clip in job")
        t_ms = row.get("t_ms")
        if isinstance(t_ms, bool) or not isinstance(t_ms, int) or t_ms < 0:
            raise ValueError(f"{loc}: invalid t_ms {t_ms!r}")
        slot = row.get("slot")
        if not isinstance(slot, str) or not _SLOT_LABEL_RE.match(slot):
            raise ValueError(f"{loc}: invalid slot {slot!r}")
        if slots_by_clip and slot not in slots_by_clip.get(clip_id, set()):
            raise ValueError(f"{loc}: slot {slot!r} not declared on clip {clip_id!r}")
        if not isinstance(row.get("occupied"), bool):
            raise ValueError(f"{loc}: occupied must be boolean")
        cov = row.get("coverage")
        if isinstance(cov, bool) or not isinstance(cov, (int, float)) or not (0.0 <= float(cov) <= 1.0):
            raise ValueError(f"{loc}: invalid coverage {cov!r}")
        emb = row.get("embedding")
        if emb is not None:
            emb_dim = _validate_embedding(emb, loc, emb_dim)

    return {
        "manifest": manifest,
        "plate_reads": plate_reads,
        "fingerprints": fingerprints,
        "occupancy": occupancy,
        "embedding_dim": emb_dim,
    }


def validate_results_zip(
    zip_path: str | Path,
    job: dict[str, Any] | None = None,
    require_media: bool = False,
) -> dict[str, Any]:
    """Safely unpack results_<job_id>.zip into a temp dir (blocking Zip Slip/bombs) and validate."""
    zp = Path(zip_path)
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp).resolve()
        total_bytes = 0
        file_count = 0
        with zipfile.ZipFile(zp, "r") as z:
            for info in z.infolist():
                if "\\" in info.filename or info.filename.startswith("/") or ":" in info.filename.split("/")[0]:
                    raise ValueError(f"unsafe path in zip: {info.filename}")
                target = (root / info.filename).resolve()
                if not target.is_relative_to(root):
                    raise ValueError(f"unsafe path in zip: {info.filename}")
                if info.is_dir():
                    target.mkdir(parents=True, exist_ok=True)
                    continue
                file_count += 1
                if file_count > _MAX_ZIP_FILES:
                    raise ValueError("too many files in zip")
                target.parent.mkdir(parents=True, exist_ok=True)
                with z.open(info, "r") as src_f, open(target, "wb") as dst_f:
                    while chunk := src_f.read(8192):
                        total_bytes += len(chunk)
                        if total_bytes > _MAX_ZIP_BYTES:
                            raise ValueError("zip is too large")
                        dst_f.write(chunk)
        return validate_results_dir(root, job=job, require_media=require_media)
