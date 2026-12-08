# Military College of Signals, NUST
## Department of Computer Software Engineering

| Course | Details |
|---|---|
| **Subject** | Software Construction, BESE-30 (Fall 2026) |
| **Submitted To** | Snr. Lec. Fawad Khan |
| **Class** | BESE 30 (A) |

# Smart City Online Parking and Management System
## PBL Phase 3: Final Implementation Report

**CLO 3 | 10 Marks | Fall 2026**

---

## 1. Overview

The **Smart City Online Parking and Management System** is implemented as a unified Java 21 / Spring Boot `4.1.3` application (`smart-parking.jar`) serving REST APIs, role-authorized STOMP WebSocket topics, an embedded React `19` + TypeScript + Vite web application (`/`), and a pure-Java Thymeleaf server-rendered UI shell (`/classic`).

All core business rules—plate normalization, positional OCR repair, multi-frame plate voting, fuzzy exit matching, pessimistic-locked slot allocation, 3-frame occupancy debouncing, cosine re-identification matching, half-open interval advance booking, integer paisa tariff billing, idempotent payment settlement, analytics, 8-week weighted occupancy forecasting, formula-safe CSV export, alert deduplication, and synchronized video replay—reside strictly in **Java** (`domain` and `application` packages). Python (`inference/`) performs offline GPU/CPU perception only and exchanges versioned archives (`job_<id>.zip` / `results_<id>.zip`, `schema_version: 1`) with Java.

The entire application runs fully offline with zero cameras, zero GPU, and zero internet access (OpenStreetMap map tiles excepted) using the `demo` Spring profile (`H2` in PostgreSQL mode + `SIMULATED` and `REPLAY` vision modes).

---

## 2. What Was Built vs. What Was Proposed

| Area | Phase 1 Proposal | Phase 3 Delivered System |
|---|---|---|
| **Core Backend** | Spring Boot + Spring Security + PostgreSQL + Spring Data JPA | Implemented on Java `21` + Spring Boot `4.1.3` (`web -> application -> domain <- infrastructure`), Flyway `V1`–`V3`, PostgreSQL `17`/`18` + H2 PostgreSQL mode (`demo`/tests), stateful session cookie + CSRF (`CookieCsrfTokenRepository`). |
| **Five Core Features (F1–F5)** | F1 ANPR, F2 live tracking & guidance, F3 city map & booking, F4 fee/payment/receipt, F5 analytics/forecast/alerts/CSV | All five features implemented end-to-end across Java services, REST/STOMP endpoints, React SPA, and `/classic` Thymeleaf UI. |
| **AI / Vision Pipeline** | Fine-tuned RF-DETR & PaddleOCR called live over FastAPI | Fine-tuning deferred; pretrained `RF-DETR` (`Small` COCO + `Porameht/thai-license-plate-rfdetr-nano`) + `PaddleOCR`/`RapidOCR` + OpenVINO `vehicle-reid-0001` run offline in Colab (`vision_batch.ipynb` / `vision_core.py`). Java imports `results_<id>.zip` securely and replays via `ReplayEngine` + `ScenarioClock`. Optional FastAPI local service (`inference/local_api/app.py`) also implemented behind `HttpPlateRecognizer`. |
| **Wrong-Slot Identity** | Overhead camera directly updates slot state | Added `OccupancyDebouncer` (3-frame streak) + `VehicleMatcher.Cosine(0.70, 0.10)` re-ID + Guard manual relocation fallback + `"Why?"` decision explanation trail (`decision_event`). |
| **Fallback Java UI** | React web frontend only | React 19 SPA (`frontend/`) embedded in JAR **plus** full `/classic/**` Thymeleaf pure-Java web UI (`ClassicJavaUiController`) sharing the exact same Spring services. |

---

## 3. Feature Walkthrough (`F1` to `F5`)

> **Captured Screenshots Inventory (`docs/screenshots/`):** Twenty-four live browser screenshots have been captured from the running unified JAR (`http://localhost:8080`, `demo` profile) across F1–F5, Vision Lab, Live Monitor, and the `/classic` Thymeleaf UI. Remaining IDE/CLI/Colab capture slots from `IMPLEMENTATION_PLAN.md` §11.2 (`13-payment-declined`, `20-ide-test-run`, `21-coverage-report`, `22-assertion-error`, `23-colab-detections`, `28-reid-guard`) remain pending manual capture from IntelliJ / Google Colab.

### 3.1 F1 — Automated Entry and Exit by Number Plate
- **Entry (`EntryService`, `/guard`, `/display/:gateId`):** Captures simulated/uploaded/replayed reads via `PlateRecognizer`, runs `PlateVoter` + `PlateNormalizer` (repairing `O/0`, `I/1`, `B/8`, `S/5`, `Z/2` only if invalid for the lot's `PlateFormat`), accepts `confidence >= 0.80` (`TC-01`, `TC-03`), rejects `0.79` with a `MISREAD_PLATE` alert and manual/QR fallback (`TC-02`), blocks duplicate open sessions (`409 Conflict`, `TC-04`), flags watchlisted plates (`TC-23`), handles recognizer outages cleanly (`503`, `TC-08`), and pushes `S1 - Slot 07` + masked plate (`A**-123`) to `/topic/gates/{gateId}/display`.
- **Exit (`ExitService`, `PlateMatcher`):** Matches open sessions in the lot exactly, via unique Levenshtein distance `<= 1` (`TC-05`), or via QR `ticketCode` (`TC-07`). When `>= 2` open plates lie within distance `1`, returns `AMBIGUOUS` candidates for guard selection (`TC-06`) instead of guessing.
- **Screenshots:**
  - ![Login](file:///C:/dev/smart-parking/docs/screenshots/01-login.png)
  - ![Guard Entry](file:///C:/dev/smart-parking/docs/screenshots/03-guard-entry.png)
  - ![Low Confidence Manual Entry](file:///C:/dev/smart-parking/docs/screenshots/04-low-confidence-manual.png)
  - ![QR Ticket](file:///C:/dev/smart-parking/docs/screenshots/05-qr-ticket.png)
  - ![Entrance Display](file:///C:/dev/smart-parking/docs/screenshots/06-entrance-display.png)

### 3.2 F2 — Live Slot Tracking, Guidance, and Wrong-Slot Self-Correction
- **Allocation (`SlotService`, `NearestSlotAllocator`, `SlotRepository`):** Acquires `@Lock(LockModeType.PESSIMISTIC_WRITE)` on candidate rows, checks for active arrival-window bookings (`CHECKED_IN`, `TC-16`), otherwise picks the `FREE` slot with lowest `distance_rank` excluding slots with a `CONFIRMED` booking within 2 hours (`TC-09`), guaranteeing zero double allocation across 20 concurrent threads (`TC-10`).
- **Debouncing & Wrong-Slot Resolution (`OccupancyDebouncer`, `RelocationResolver`, `VehicleMatcher`):** Requires 3 consecutive identical observations before state change (`TC-11`). When a car parks in the wrong slot: (i) 1 unparked car auto-remaps and frees the assigned slot (`TC-12`); (ii) multiple waiting cars invoke `VehicleMatcher.Cosine(0.70, 0.10)` (`TC-37`), safely escalating look-alikes (`AskGuard`) to `/guard` (`TC-13`, `TC-38`); (iii) 0 waiting cars raise `UNKNOWN_VEHICLE`. Live slot grids and SVG video overlays update post-commit on `/topic/lots/{lotId}/slots`.
- **Screenshots:**
  - ![Live Slot Grid](file:///C:/dev/smart-parking/docs/screenshots/07-live-slot-grid.png)
  - ![Wrong Slot Correction](file:///C:/dev/smart-parking/docs/screenshots/08-wrong-slot.png)
  - ![Vision Lab Slot Outlines](file:///C:/dev/smart-parking/docs/screenshots/24-vision-lab-slots.png)
  - ![Import Validation](file:///C:/dev/smart-parking/docs/screenshots/25-import-validation.png)
  - ![Live Monitor Replay](file:///C:/dev/smart-parking/docs/screenshots/26-live-monitor-replay.png)
  - ![Why Panel](file:///C:/dev/smart-parking/docs/screenshots/27-why-panel.png)

### 3.3 F3 — City-Wide Availability and Advance Booking
- **Public Map & List (`/`, `LotController`):** Leaflet map with OpenStreetMap attribution + accessible plain lot cards displaying live free counts and tariffs without exposing plates/PII.
- **Bookings (`BookingService`, `/book/:lotId`, `/my/bookings`):** Validates `TimeWindow` (`start < end`, `<= 12h`, `<= 7 days` ahead), locks target slot (`PESSIMISTIC_WRITE`), enforces half-open `[start, end)` non-overlap (`TC-14` allowed, `TC-15` rejected `409`), enforces owner-only cancellation (`TC-18`), and expires no-shows `20 minutes` past `start_at` via `@Scheduled` (`TC-17`).
- **Screenshots:**
  - ![Public Map](file:///C:/dev/smart-parking/docs/screenshots/02-public-map.png)
  - ![Booking Form](file:///C:/dev/smart-parking/docs/screenshots/09-booking-form.png)
  - ![Booking Confirmed](file:///C:/dev/smart-parking/docs/screenshots/10-booking-confirmed.png)
  - ![Booking Conflict](file:///C:/dev/smart-parking/docs/screenshots/11-booking-conflict.png)

### 3.4 F4 — Automatic Fees, Idempotent Payment Simulation, and Receipts
- **Tariffs (`TariffPolicy`, `Money`):** Exact `long` paisa billing (`HourlyTariff`, `FlatTariff`, `PeakTariff` evaluated in `Asia/Karachi`, 10-minute grace period, `TC-19`, `TC-20`, `TC-39`).
- **Payments & Receipts (`BillingService`, `SimulatedPaymentGateway`, `/my/sessions`, `/receipt/:no`):** Supports `Approve`, `Decline`, and `Timeout` without collecting any card numbers (`TC-21`), deduplicates retries via `idempotencyKey` (`TC-22`), closes session and frees slot on `SUCCEEDED`, and renders a printable e-receipt (`GET /api/receipts/{no}`).
- **Screenshots:**
  - ![Exit and Fee](file:///C:/dev/smart-parking/docs/screenshots/12-exit-fee.png)
  - ![Official Receipt](file:///C:/dev/smart-parking/docs/screenshots/14-receipt.png)
  - *(Pending live UI capture for `13-payment-declined.png`; declined payment retry flow is verified in `M4BookingAndBillingIntegrationTest` and `m4.test.tsx`.)*

### 3.5 F5 — Analytics Dashboard, Forecasting, Alerts, and CSV Export
- **Analytics & Forecast (`AnalyticsService`, `HeatmapBuilder`, `OccupancyForecaster`, `/admin`):** Displays KPI cards, Recharts utilisation/revenue/forecast charts, 7×24 `Asia/Karachi` heatmap (`TC-25`), repeat visitors, `"Simulated history"` badge on seeded 60-day history (`Random(42L)`), and `"Reset Demo Data"` (`POST /api/demo/reset`).
- **Alerts & CSV (`AlertService`, `ReportService`, `CsvFormulaSanitizer`, `/admin/alerts`, `/admin/reports`):** Suppresses duplicate unacknowledged alerts (`TC-24`), pushes live `/topic/alerts` (`TC-23`), detects overstays via `@Scheduled`, and neutralizes CSV cells starting with `=`, `+`, `-`, `@` with a leading `'` (`TC-26`).
- **Screenshots:**
  - ![Admin Dashboard](file:///C:/dev/smart-parking/docs/screenshots/15-admin-dashboard.png)
  - ![Heatmap and Forecast](file:///C:/dev/smart-parking/docs/screenshots/16-heatmap-forecast.png)
  - ![Alerts](file:///C:/dev/smart-parking/docs/screenshots/18-alerts.png)
  - ![Report Export](file:///C:/dev/smart-parking/docs/screenshots/19-report-export.png)
  - ![Admin Setup](file:///C:/dev/smart-parking/docs/screenshots/20-admin-setup.png)
  - ![Classic Java UI](file:///C:/dev/smart-parking/docs/screenshots/28-classic-java-ui.png)
  - ![Classic Java Admin](file:///C:/dev/smart-parking/docs/screenshots/29-classic-java-admin.png)

---

## 4. Java and Software Construction Concepts

[`ConceptIndexer.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/tools/ConceptIndexer.java) scanned `backend/src/main/java` and indexed **223 `// SC:` occurrences covering 30 / 30 required §6.2 tags** into [`docs/JAVA_CONCEPTS.md`](file:///C:/dev/smart-parking/docs/JAVA_CONCEPTS.md). `ConceptTagsTest` enforces at build time that every §6.2 tag exists in main sources and matches the generated index.

### 4.1 Core Principles at Work (§6.0)

| Principle | Where It Shows | Concrete Verification |
|---|---|---|
| **Minimise complexity** | Small domain classes + vetted libraries (`PlateMatcher` is 84 lines) | `PlateDomainTest` verifies `PlateMatcher` against a recursive reference edit-distance implementation. |
| **Anticipate change** | `TariffPolicy` (sealed), `VehicleMatcher`, `PlateFormat`, `PlateRecognizer` | Changing a lot's tariff (`HOURLY`/`FLAT`/`PEAK`) or vision mode (`simulated`/`replay`/`http`) requires zero service edits. |
| **Construct for verification** | Assertions (`-ea`), `checkRep()`, injected `Clock`, pure `domain/` | 47 domain unit tests run in milliseconds without Spring or a database; `TC-30` fires `AssertionError` under `-ea`. |
| **Reuse** | `LevenshteinDistance`, `RealVector.cosine`, `Mean.evaluate`, Commons CSV, ZXing, `BCryptPasswordEncoder` | `10` indexed `SC:REUSE` sites wrapped behind domain/app classes. |
| **Standards** | Java naming, `requires:`/`effects:` Javadoc (`25` `SC:SPEC` sites), REST + RFC 9457 `ProblemDetail`, UML | Every public domain method documents preconditions and postconditions. |
| **Information hiding** | Private fields, `List.copyOf`, array cloning (`VehicleFingerprint`, `HeatmapBuilder`, `CapturedFrame`) | `11` `SC:REP-EXPOSURE` defenses verified by mutating input/output arrays in unit tests. |
| **Defensive programming** | Public preconditions (`SC:PRECOND`), `ResultsArchive` zip-slip checks, SHA-256 manifest checks | `TC-33` (zip-slip), `TC-34` (1-byte tamper), and `TC-35` (wrong schema/job) abort cleanly. |
| **High cohesion, low coupling** | `web -> application -> domain <- infrastructure` | `DomainArchitectureAndExceptionsTest#domainLayerHasNoSpringJpaHttpOrLombokImports` checks every `.java` file in `domain/`. |

### 4.2 Seven Annotated Code Extracts (Verified File Paths & Line Numbers)

#### Extract 1 — Immutability, Integer Paisa, Safe Widening & Value Equality (`Money.java`)
[`Money.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java#L10-L50) (lines 10–50, 99–104):
```java
// SC:AF-RI - documents abstraction function, rep invariant, and rep-exposure safety
// SC:IMMUTABLE - final class, private final primitive field, arithmetic returns new instances
public final class Money implements Comparable<Money> {
    private final long paisa;
    // SC:CHECKREP - every construction path verifies the rep invariant
    private void checkRep() {
        // SC:ASSERT - public factories already reject negatives, so failure indicates an internal bug
        assert paisa >= 0 : "negative money: " + paisa;
    }
    public static Money ofRupees(int rupees) {
        // SC:CAST-WIDEN - int is widened to long before multiplying so large rupee amounts cannot overflow
        return ofPaisa((long) rupees * 100);
    }
    // SC:EQUALS - value equality consistent with hashCode and compareTo
    @Override public boolean equals(Object obj) {
        // SC:CAST-DOWN - pattern instanceof tests and casts safely in one step
        return obj instanceof Money other && paisa == other.paisa;
    }
}
```

#### Extract 2 — Sealed Polymorphism, Exhaustive Switch & Checked Narrowing (`TariffPolicy.java`)
[`TariffPolicy.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/TariffPolicy.java#L10-L52) (lines 10–52, 75–86):
```java
// SC:SEALED - only these three tariff policies can exist, enabling exhaustive switches
public sealed interface TariffPolicy permits HourlyTariff, FlatTariff, PeakTariff {
    // SC:SPEC - behavioral contract implemented polymorphically by each tariff strategy
    Money feeFor(Instant entry, Instant exit);
    ...
        // SC:CAST-NARROW - Math.toIntExact throws on overflow rather than silently truncating
        int result = Math.toIntExact(hours);
        // SC:ASSERT - postcondition: billed hours always cover the entire stay
        assert Duration.ofHours(result).compareTo(stay) >= 0 : "billed hours undercount stay";
```
Exhaustive pattern switch at lines 75–86 ensures the compiler rejects any missing tariff subtype.

#### Extract 3 — Library Reuse, Defensive Copying & Unboxing Guard (`PlateMatcher.java`)
[`PlateMatcher.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateMatcher.java#L13-L83) (lines 13–83):
```java
// SC:REUSE - tested library algorithm; threshold 1 returns -1 when strings are further apart
private static final LevenshteinDistance AT_MOST_ONE = new LevenshteinDistance(1);
...
public record Ambiguous(List<PlateNumber> candidates) implements Result {
    // SC:REP-EXPOSURE - copy prevents later mutations to caller's list from leaking in
    public Ambiguous { candidates = List.copyOf(candidates); }
}
...
// SC:BOXING - LevenshteinDistance.apply returns Integer, unboxed to int here
int d = AT_MOST_ONE.apply(a.value(), b.value());
// SC:ASSERT - verifies library contract: bounded LevenshteinDistance(1) yields -1, 0, or 1
assert d >= -1 && d <= 1 : "unexpected distance " + d;
```

#### Extract 4 — Rep Invariant & `-ea` Live Failure Demo (`ParkingSession.java`)
[`ParkingSession.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/ParkingSession.java#L166-L178) (lines 166–178):
```java
// SC:CHECKREP - verifies internal state consistency after construction and every mutation
protected final void checkRep() {
    // SC:ASSERT - detects impossible/corrupted internal session invariants under -ea (TC-30)
    assert lotId > 0 : "lotId must be positive: " + lotId;
    ...
    assert exitAt == null || !exitAt.isBefore(entryAt) : "exitAt before entryAt";
}
```
Tested by `ParkingSessionTest#brokenInvariantInSubclassThrowsAssertionErrorUnderEa_TC30` (`TC-30`), proving `AssertionError` fires when `-ea` is active and is bypassed without `-ea`.

#### Extract 5 — Defensive Array Copying & Widening (`VehicleFingerprint.java`)
[`VehicleFingerprint.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java#L23-L84) (lines 23–40, 72–84):
```java
for (int i = 0; i < raw.length; i++) {
    // SC:CAST-WIDEN - each float widens to double implicitly without precision loss
    copy[i] = raw[i];
}
// SC:REP-EXPOSURE - ArrayRealVector owns its own copy so mutating caller's array has no effect
this.v = new ArrayRealVector(copy, false);
...
// SC:REUSE - Apache Commons Math RealVector.cosine performs dot-product and norm division
double cos = v.cosine(other.v);
```

#### Extract 6 — Generics, Synchronization & Checked Casting (`EventLog.java`)
[`EventLog.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/EventLog.java#L11-L47) (lines 11–47):
```java
// SC:GENERICS - parameterized container class with bounded query method
public final class EventLog<E> {
    // SC:CONCURRENCY - monitor lock serializes concurrent appends and reads
    public synchronized void add(E event) { ... }

    // SC:GENERICS - bounded type parameter ensures T is a subtype of E
    public synchronized <T extends E> List<T> eventsOfType(Class<T> type) {
        // SC:CAST-CHECKED - Class.cast converts dynamically with zero unchecked warnings
        return events.stream().filter(type::isInstance).map(type::cast).toList();
    }
}
```

#### Extract 7 — Try-with-Resources Zip Security & Concurrency (`ResultsArchive.java`, `SlotRepository.java`, `ScenarioClock.java`)
- [`ResultsArchive.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/vision/ResultsArchive.java#L46-L77) (lines 46–77): `SC:TRY-RES` (L46) ensures `ZipInputStream` closes even when path-traversal entries abort unpacking; `SC:CAST-WIDEN` (L68) accumulates uncompressed bytes in `long`.
- [`SlotRepository.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/persistence/SlotRepository.java#L33-L41) (lines 33–41): `SC:CONCURRENCY` (`@Lock(LockModeType.PESSIMISTIC_WRITE)`) serializes concurrent slot allocation (`TC-10`).
- [`ScenarioClock.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/application/replay/ScenarioClock.java#L15-L31) (lines 15–31): `SC:INHERIT` (`extends Clock`) + `SC:CONCURRENCY` (`AtomicReference<Instant>`).

---

## 5. User Manual

Full installation, PostgreSQL vs. zero-install `demo` setup, IntelliJ `-ea` configuration, CLI unified JAR commands (`build-all.ps1`), Vision Lab + Colab instructions, test commands, and troubleshooting are documented in [`docs/USER_MANUAL.md`](file:///C:/dev/smart-parking/docs/USER_MANUAL.md).

---

## 6. Testing and Results

All three automated test suites were executed directly against the final codebase (`0` failures, `0` errors, `0` skipped tests). Full per-case traceability for `TC-01` through `TC-41` is recorded in [`docs/TEST_CASES.md`](file:///C:/dev/smart-parking/docs/TEST_CASES.md).

| Test Suite | Observed Result | Duration |
|---|---|---|
| **Java Backend (`.\mvnw.cmd -B test jacoco:report`)** | **103 / 103 passed** (`0` failures, `0` errors, `0` skipped) | `02:28 min` |
| **React Frontend (`npm test` — Vitest)** | **20 / 20 passed** across 5 files (`fetch`/STOMP mocked) | `18.45 s` |
| **Python Vision Core (`pytest -v`)** | **11 / 11 passed** (`1` Starlette `httpx` deprecation warning) | `132.07 s` |

### JaCoCo Coverage (`backend/target/site/jacoco/jacoco.xml` & `jacoco.csv`)

- **Overall Line Coverage (`jacoco.xml`):** **`84.81%`** (`4,845 / 5,713` lines covered across `258` analyzed classes; target `>= 70%`)
- **Overall Instruction / Branch / Method Coverage:** `83.99%` instructions (`24,160 / 28,766`), `63.85%` branches (`1,597 / 2,501`), `86.68%` methods (`996 / 1,149`)
- **Pure Domain Layer (`domain.*`):** **`93.82%`** line coverage (`911 / 971` lines; target `>= 90%`), with `100%` line coverage in `domain.alert`, `domain.booking`, `domain.error`, `domain.money`, `domain.session`, and `domain.user`.

---

## 7. Vision Accuracy and Re-ID Calibration

Measured directly by [`evaluate_accuracy.py`](file:///C:/dev/smart-parking/inference/evaluate_accuracy.py) using `rapidocr-onnxruntime` (PP-OCR ONNX) and OpenVINO `vehicle-reid-0001` (`osnet_ain_x1_0_vehicle_reid.onnx`), recorded in [`docs/VISION_ACCURACY.md`](file:///C:/dev/smart-parking/docs/VISION_ACCURACY.md):

| Dataset / Clip | Type | OCR / Debouncer Result | Re-ID Cosine Observation |
|---|---|---|---|
| **Synthetic (`entry_01`, `exit_01`, `lot_01`)** | Offline synthetic (`ABC123`, `S1-07`) | Entry `ABC123` (`15` reads, avg `0.9996`); Exit `ABC123` (`15` reads, avg `0.9993`); Debounced slot accuracy `12/12` (`100.0%`, `S1-07` confirms `OCCUPIED` at `4000 ms`) | `entry vs exit = 0.9552`; `entry vs lot overhead = 0.6789` |
| **AGH Public (`agh_src1`)** | Real Polish CCTV (`KMI77EV`) | `21` frames @ 1 fps: voted `KM177EV` (avg `0.9676`, `I->1` confusion); resolved automatically by Java `PlateMatcher` (`d = 1`) | Same car shift `0.6633`; cross-car vs `agh_src4 = -0.0061` |
| **AGH Public (`agh_src4`)** | Real Polish CCTV (`KR154GK`) | `21` frames @ 1 fps (`19` reads): best single `0.9970`, voted `KR154GK` (avg `0.9909`, `d = 0`) | Same car parked shift `0.9666` |
| **Re-ID Calibration Sweep (`10` trials)** | `VehicleMatcher.Cosine` | Defaults **`minScore = 0.70, minMargin = 0.10`** achieved **`0` wrong automatic matches**, `3` auto-matches, and `7` guard escalations (blocking `2/2` look-alike white-sedan pairs with scores `0.7872` vs `0.7770` and `0.7744` vs `0.7646`). Lowering thresholds (`0.55/0.05` or `0.70/0.01`) caused `1` wrong auto-match. | |

> **Honest Scope Note (§8.11):** These measurements form a calibration and demonstration baseline rather than a statistical benchmark. **Two-camera Pakistani campus footage** (4–5 local vehicles including two look-alike cars) remains pending live filming before the final demo defense.

---

## 8. Limitations and Future Work

1. **Recorded Batch Vision Instead of Live CCTV Hardware:** Physical cameras are not installed; Colab processes recorded video offline into `results_<id>.zip`, which `ReplayEngine` replays deterministically. In production, an on-site GPU service would stream live detections through the same `PlateRecognizer` / `OccupancySource` ports.
2. **Pending Campus Pakistani Footage & Fine-Tuning:** Two-camera campus clips with Pakistani plates (including Urdu/province headers) remain pending filming; pretrained Thai/English detectors should be fine-tuned on Pakistani plate datasets (`license-plate-yf8bv`) before commercial deployment.
3. **Simulated Payment Gateway & Native PostgreSQL Concurrency Run:** Payments use `SimulatedPaymentGateway` without card numbers or PCI-DSS integration. Automated tests ran on H2 PostgreSQL mode; executing `SlotAllocationConcurrencyTest` against a live PostgreSQL 17/18 instance is recommended prior to production rollout.
4. **Java-Native Re-ID (`OnnxFingerprinter`) & Google Drive Inbox:** Optional enhancements from §8.8–§8.9 (running `vehicle-reid-0001` directly inside Java via ONNX Runtime and polling a Drive-mirrored inbox) remain clean future extensions behind existing interfaces.

---

## 9. Individual Contributions

| Member | CMS ID | Primary Contributions |
|---|---|---|
| **NC M. Abdullah** | `505231` | Requirements & use-case specs (`USE_CASES.md`), frozen REST/STOMP/Classic contract (`API_CONTRACT.md`), `vision_schema_v1.md` + canonical fixtures, Phase 2 & 3 reports |
| **ASC Maaz** | `[CMS ID pending]` | Clean architecture & 14 PlantUML/PNG UML diagrams (`docs/uml/`), React 19 + TypeScript SPA (Leaflet map, Recharts analytics, Vision Lab 4-step wizard, Live Monitor video/SVG overlay, `"Why?"` drawer) |
| **NC Ibrahim Muhammad Abbas** | `[CMS ID pending]` | Spring Boot backend (`V1`–`V3` migrations, Spring Security + STOMP authorization, `EntryService`, `ExitService`, `SlotService`, `BookingService`, `BillingService`, `AnalyticsService`, `ReportService`, `VisionImportService`, `ReplayEngine`, `ScenarioClock`, `/classic` Thymeleaf UI, `ConceptIndexer`) |
| **NC Ali Arif** | `[CMS ID pending]` | Colab GPU pipeline (`vision_batch.ipynb`, `vision_core.py`), optional FastAPI plate API, public AGH + synthetic clip builder, `evaluate_accuracy.py`, re-ID threshold calibration (`VISION_ACCURACY.md`), demo results bundle |
| **NC Sheeraz** | `[CMS ID pending]` | Pure-Java `domain/` verification, `TC-01`..`TC-41` test matrix & boundary/partition tests (`TEST_CASES.md`), Vitest/Pytest/JaCoCo quality checks, `USER_MANUAL.md` |

---

## 10. References

1. D. C. Shoup, *"Cruising for parking,"* Transport Policy, vol. 13, no. 6, pp. 479–486, 2006.
2. Spring Boot 4.1 System Requirements: `https://docs.spring.io/spring-boot/4.1/system-requirements.html`
3. Apache Commons Text (`1.15.0`): `https://commons.apache.org/proper/commons-text/`
4. Apache Commons Math (`3.6.1`): `https://commons.apache.org/proper/commons-math/`
5. Apache Commons CSV (`1.14.1`): `https://commons.apache.org/proper/commons-csv/`
6. ZXing (`3.5.4`): `https://github.com/zxing/zxing`
7. Roboflow `RF-DETR` (`1.13.0`, Apache-2.0): `https://github.com/roboflow/rf-detr`
8. PaddlePaddle `PaddleOCR` (`3.8.0`, Apache-2.0): `https://github.com/PaddlePaddle/PaddleOCR`
9. Pretrained Plate Detector: `https://huggingface.co/Porameht/thai-license-plate-rfdetr-nano`
10. OpenVINO `vehicle-reid-0001`: `https://docs.openvino.ai/2023.3/omz_models_model_vehicle_reid_0001.html`
11. AGH Parking Database: `https://qoe.agh.edu.pl/parking-database/`
12. Vehicle-Rear Dataset: `https://github.com/icarofua/vehicle-rear`
13. PKLot Dataset (CC BY 4.0): `https://universe.roboflow.com/moth-jc8nl/pklot-clwcd`
14. Roboflow Pakistan License Plate Detection: `https://universe.roboflow.com/license-plate-yf8bv/pakistan-license-plate-detection`
