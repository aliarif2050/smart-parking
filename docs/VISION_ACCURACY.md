# Vision Accuracy & Re-ID Calibration Report (Milestone M6c)

**Generated:** 2026-12-07T20:20:39Z  
**OCR Engine Evaluated Locally:** `rapidocr-onnxruntime` (PP-OCR ONNX CPU models)  
**Re-ID Model Evaluated Locally:** OpenVINO `vehicle-reid-0001` (`osnet_ain_x1_0_vehicle_reid.onnx`, 512-dim L2-normalized)  
**Java Matcher Defaults:** `VehicleMatcher.Cosine(minScore = 0.70, minMargin = 0.10)`

> [!IMPORTANT]
> With a handful of clips, these numbers form a **demonstration and calibration baseline**, not a statistical benchmark (§8.11). Full **Pakistani two-camera team footage** (4–5 local cars passing gate phone + overhead parking phone, including two look-alike cars per §8.10) remains pending campus filming.

---

## 1. Synthetic 3-Clip Offline Scenario (`data/clips/synthetic/` — SYNTHETIC)

### Gate Plate OCR & Voting (`entry_01.mp4`, `exit_01.mp4` @ 5 fps)

| Clip | Kind | Truth | Reads | Best Single Raw (Conf) | Best Single Exact | Voted Plate (Avg Conf) | Accepted (`>= 0.80`) | Guard Queue |
|---|---|---|---|---|---|---|---|---|
| `entry_01` | ENTRY | `ABC123` | 15 | `ABC-123` (0.9998) | Yes | `ABC123` (0.9996) | Yes | No |
| `exit_01` | EXIT | `ABC123` | 15 | `ABC-123` (0.9997) | Yes | `ABC123` (0.9993) | Yes | No |

### Overhead Slot Occupancy & 3-Frame Debouncing (`lot_01.mp4` @ 1 fps)

- **True parked slot (`truth.csv`):** `S1-07`
- **`S1-07` raw occupied flags (`t=0..5000 ms`):** `[False, False, True, True, True, True]` (coverages: `[0.0, 0.0, 0.734, 0.734, 0.734, 0.734]`)
- **`S1-07` debounced (`OccupancyDebouncer`, 3 consecutive):** `[False, False, False, False, True, True]` (confirms `OCCUPIED` on 3rd consecutive occupied observation at `t = 4000 ms`)
- **`S1-02` debounced:** `[False, False, False, False, False, False]`
- **Debounced slot observation accuracy:** `12/12` (`100.0%`)
- **Synthetic `vehicle-reid-0001` cosine similarities:** `entry_01 vs exit_01 = 0.9552`, `entry_01 vs lot_01 (overhead angle) = 0.6789`

---

## 2. Public Footage — AGH Parking Database (`data/clips/public/agh/` — REAL POLISH PLATES)

Evaluated using `PlateFormat.POLAND` (`[A-Z]{2,3}[A-Z0-9]{4,5}`) at 1 fps across real 1280×720 parking CCTV clips.

| Clip | Truth | Frames (1 fps) | Reads | Best Single Raw (Conf) | Best Single Exact | Voted Plate (Avg Conf) | Exit Fuzzy (`d <= 1`) | Guard Queue |
|---|---|---|---|---|---|---|---|---|
| `agh_src1` | `KMI77EV` | 21 | 21 | `KM177EV` (0.9968) | No | `KM177EV` (0.9676) | Yes (`d=1`) | No |
| `agh_src4` | `KR154GK` | 21 | 19 | `KR154GK` (0.9970) | Yes | `KR154GK` (0.9909) | Yes (`d=0`) | No |

**Real AGH `vehicle-reid-0001` observations:**
- Same car (`agh_src1` scale/position shift): `0.6633`
- Same car (`agh_src4` parked shift): `0.9666`
- Different cars (`agh_src1` vs `agh_src4`): `-0.0061`
- Notice on `agh_src1`: OCR voted `KM177EV` instead of `KMI77EV` (1-character `I -> 1` confusion). Because both strings match Polish plate syntax, Java `PlateNormalizer` preserves the read at entry while Java `PlateMatcher` (`LevenshteinDistance(1)`) resolves it automatically at exit (`d = 1`).

---

## 3. Re-ID Calibration (`VehicleMatcher.Cosine(minScore, minMargin)`)

### Trial Cosine Scores (`vehicle-reid-0001` ONNX)

| Trial | Category | Expected | Ranked `(sessionId, cosine)` | Decision @ `(0.70, 0.10)` |
|---|---|---|---|---|
| `blue_vs_mixed` | distinct | `101` | `[(101, 0.8722), (102, 0.7351), (103, 0.6739)]` | `MATCH` (clear cosine winner; score=0.8722, margin=0.1371) |
| `red_vs_mixed` | distinct | `201` | `[(201, 0.8558), (202, 0.7573), (203, 0.7281)]` | `ASK_GUARD` (two cars look too alike; score=0.8558, margin=0.0985) |
| `dark_vs_mixed` | distinct | `301` | `[(301, 0.8238), (303, 0.8092), (302, 0.7858)]` | `ASK_GUARD` (two cars look too alike; score=0.8238, margin=0.0146) |
| `synth_entry_vs_exit` | distinct | `401` | `[(401, 0.963), (402, 0.6653)]` | `MATCH` (clear cosine winner; score=0.963, margin=0.2977) |
| `synth_entry_vs_lot_overhead` | distinct_hard_angle | `501` | `[(501, 0.6932), (502, 0.598)]` | `ASK_GUARD` (no car looks similar enough; score=0.6932, margin=0.0953) |
| `lookalike_white_A` | lookalike | `None` | `[(801, 0.7872), (802, 0.777)]` | `ASK_GUARD` (two cars look too alike; score=0.7872, margin=0.0102) |
| `lookalike_white_B` | lookalike | `None` | `[(901, 0.7744), (902, 0.7646)]` | `ASK_GUARD` (two cars look too alike; score=0.7744, margin=0.0098) |
| `unassociated_silver_distractor` | negative | `None` | `[(1002, 0.6933), (1001, 0.6185)]` | `ASK_GUARD` (no car looks similar enough; score=0.6933, margin=0.0748) |
| `agh_src4_parked_shift` | distinct | `601` | `[(601, 0.9745), (602, -0.0017)]` | `MATCH` (clear cosine winner; score=0.9745, margin=0.9762) |
| `agh_src1_moving_scale` | distinct_hard_angle | `701` | `[(701, 0.6724), (702, -0.0003)]` | `ASK_GUARD` (no car looks similar enough; score=0.6724, margin=0.6727) |

### Threshold Sweep Summary (10 Calibration Trials)

| `minScore` | `minMargin` | Correct Auto-Matches | Wrong Auto-Matches | Guard Escalations | Look-Alikes Escalated |
|---|---|---|---|---|---|
| 0.55 | 0.05 | 6 | **1** | 3 | 2/2 |
| 0.60 | 0.08 | 6 | **0** | 4 | 2/2 |
| 0.65 | 0.10 | 4 | **0** | 6 | 2/2 |
| 0.70 | 0.01 | 5 | **1** | 4 | 1/2 |
| 0.70 | 0.05 | 4 | **0** | 6 | 2/2 |
| 0.70 | 0.10 | 3 | **0** | 7 | 2/2 |
| 0.75 | 0.10 | 3 | **0** | 7 | 2/2 |
| 0.80 | 0.10 | 3 | **0** | 7 | 2/2 |
| 0.80 | 0.15 | 2 | **0** | 8 | 2/2 |

### Calibration Conclusion (§8.6 & §8.11)

- **Safety first (`wrong_auto_matches == 0`):** Keeping `minScore = 0.70, minMargin = 0.10` achieves **0 wrong automatic matches** across all 10 calibration trials.
- **Look-alike white-sedan protection:** Both white sedans score closely (`[(801, 0.7872), (802, 0.777)]`, margin `0.0102`), so lowering `minMargin` below that margin risks misassignment. With `minMargin = 0.10`, `2/2` look-alike trials safely escalate to the guard (`two cars look too alike`).
- **Perspective shift behavior:** Steep gate-vs-overhead or fast vehicle-scale shifts (`synth_entry_vs_lot_overhead` score=`0.6932`, `agh_src1_moving_scale` score=`0.6724`) defer conservatively to the guard rather than risking misassignment.
- **Recommendation:** Keep `(minScore = 0.70, minMargin = 0.10)` as the safe default until the team films and calibrates on two-camera Pakistani campus footage per §8.10.

---

## 4. Pending Team Data Collection (§8.10)

- **Required before final demo defense:** Two synchronized phone cameras on campus with 4–5 Pakistani cars (including two similar-looking cars), one deliberate wrong-slot parking event, and one poor-quality gate clip for the guard manual-entry fallback path.
