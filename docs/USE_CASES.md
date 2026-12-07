# Use Case Specifications — Smart City Online Parking and Management System

**Course:** Software Construction, BESE-30 (Fall 2026)  
**Milestone:** M1 — Phase 2 Analysis & Design Specification  
**Source Alignment:** `IMPLEMENTATION_PLAN.md` (§5, §9.2, §10.1) & `V1__schema.sql`

---

## 1. Actor Catalog

Aligned with the Main Use Case Diagram (`docs/uml/01-use-case.puml`):

| Actor | Kind | Role / Responsibility |
|---|---|---|
| **Driver** | Primary (Human, `ROLE_DRIVER`) | Checks city-wide parking availability, books slots in advance, arrives/exits, pays fees digitally, views e-receipts and personal history. |
| **Guard** | Primary (Human, `ROLE_GUARD`) | Operates gate entry/exit screens, handles low-confidence or ambiguous plate reads, issues QR tickets, resolves ambiguous slot relocations, processes gate payments, acknowledges alerts. |
| **Administrator** | Primary (Human, `ROLE_ADMIN`) | Configures lots, sections, slots, tariffs, users, and flagged plates; views analytics, forecasts, and alerts; exports CSV reports; prepares/imports Vision Lab jobs and runs Replay. |
| **Plate Recognition Service** | Secondary (System / Port `PlateRecognizer`) | Supplies plate read(s) and confidence scores (`SimulatedPlateRecognizer`, `ReplayPlateRecognizer`, or optional `HttpPlateRecognizer`). |
| **Payment Gateway** | Secondary (System / Port `PaymentGateway`) | Processes simulated digital payments (`APPROVE`, `DECLINE`, `TIMEOUT`) with idempotency guarantees (`SimulatedPaymentGateway`). |
| **Scheduler** | Primary (System Timer / `@Scheduled`) | Expires no-show bookings 20 minutes after `start_at` and periodically checks active stays for `OVERSTAY` alerts. |

---

## 2. Core Feature Use Case Specifications (`UC-1` to `UC-5`)

### UC-1: Record Vehicle Entry and Exit (Feature F1)

| Field | Specification |
|---|---|
| **ID** | `UC-1` |
| **Name** | Record Vehicle Entry and Exit |
| **Feature** | **F1** — Automated entry/exit via number-plate recognition |
| **Actors** | **Primary:** Guard, Driver (physical vehicle at gate) <br>**Secondary:** Plate Recognition Service (`PlateRecognizer`), Payment Gateway (via `UC-4` on exit) |
| **Trigger** | A vehicle arrives at an entrance or exit gate (live simulated trigger, guard photo upload, or `ReplayEngine` gate clip). |
| **Preconditions** | 1. Parking lot is `active = true` and configured with a `PlateFormat` (`PAKISTAN`, `BRAZIL`, `POLAND`, or `ANY`). <br>2. Guard is authenticated (`ROLE_GUARD`) for manual/gate endpoints, or `ReplayEngine` is driving a verified `READY` vision job. <br>3. At least one `FREE` or matching `CONFIRMED` booked slot exists for entry; an open `ACTIVE` session (or valid QR `ticket_code`) exists for exit. |
| **Main Flow — Entry** | 1. Gate captures one or more frames/reads and invokes `EntryService` -> `PlateRecognizer`. <br>2. `PlateVoter` aggregates multiple reads of the visit by summing confidences per normalized plate and selects the clear winner (average confidence in `[0.0, 1.0]`). <br>3. `PlateNormalizer` uppercases and strips non-alphanumeric separators (`abc-123` → `ABC123`). If the normalized text fails the lot's `PlateFormat`, positional OCR corrections (`O/0`, `I/1`, `B/8`, `S/5`, `Z/2`) are attempted once. <br>4. System verifies accepted read (`confidence >= 0.80` and `PlateFormat.accepts(plate)` is true). <br>5. System checks `flagged_plate` (`active = true`); if matched, raises a high-severity `FLAGGED_PLATE` alert (linked to `UC-5`). <br>6. System verifies no `ACTIVE` / `AWAITING_PAYMENT` session already exists for that plate. <br>7. System invokes `UC-2` (`SlotService`) to match a valid booking (`CONFIRMED` within arrival window → `CHECKED_IN`) or allocate the nearest eligible `FREE` slot (`SlotStatus = RESERVED`). <br>8. `EntryService` creates `parking_session` (`status = ACTIVE`, unique QR `ticket_code` via `QrTicketGenerator`), persists `plate_read` (`outcome = ACCEPTED`), commits, and publishes slot + entrance display updates (`/topic/lots/{lotId}/slots`, `/topic/gates/{gateId}/display`). |
| **Main Flow — Exit** | 9. Vehicle arrives at exit gate; `ExitService` receives exit plate read(s) (`confidence >= 0.80` after `PlateVoter` and `PlateNormalizer`). <br>10. `PlateMatcher` searches open `ACTIVE` sessions **in that lot**: first exact normalized plate match; otherwise fuzzy match with Levenshtein edit distance `<= 1` and **strictly one** candidate. <br>11. `ExitService` delegates to `UC-4` (`BillingService`) to compute `fee_paisa` using the lot's `TariffPolicy` and transitions the session `ACTIVE -> AWAITING_PAYMENT`. <br>12. Barrier remains closed until `UC-4` payment succeeds (or `fee_paisa == 0` within grace period); once settled (`CLOSED`), barrier opens, assigned/actual slot transitions to `FREE`, and display/slot WebSocket topics update. |
| **Alternative & Exception Flows** | **A1 — Low Confidence or Invalid Format (`confidence < 0.80` or invalid `PlateFormat` at Step 4/9):** System creates a `plate_read` (`outcome = REJECTED_LOW_CONFIDENCE`), raises a `MISREAD_PLATE` alert, does **not** open a session, and returns `outcome = MANUAL_REQUIRED` to the Guard console. Guard enters the plate manually (`POST /api/gates/{gateId}/entry/manual`) or requests a QR ticket (`plate = null`, `issueTicket = true`). <br>**A2 — Plate Recognition Service Unavailable / Timeout (`PlateRecognitionException` at Step 1/9):** System returns HTTP `503 ProblemDetail`, keeps the application healthy, and prompts the Guard to use manual plate entry or QR ticket fallback (`TC-08`). <br>**A3 — Duplicate Active Session (Step 6):** If the normalized plate already has an open session (`ACTIVE` or `AWAITING_PAYMENT`), `EntryService` throws `DuplicateResourceException` (HTTP `409 Conflict`), leaving the existing session untouched (`TC-04`). <br>**A4 — Lot Full (Step 7):** If no eligible `FREE` slot (and no matching booking) exists, `EntryService` refuses entry with HTTP `409` (`LotFullException`) and triggers `UC-5` (`LOT_FULL` alert if unacknowledged alert absent). <br>**A5 — Ambiguous Fuzzy Exit Match (`>= 2` candidates at distance `<= 1` at Step 10):** `PlateMatcher` returns `Ambiguous(candidates)`. System never guesses (`TC-06`); returns `outcome = AMBIGUOUS` with candidate sessions so the Guard picks the right vehicle manually (`POST /api/gates/{gateId}/exit/manual`). <br>**A6 — Exit by QR Ticket Code (Step 9/10):** Guard submits `ticketCode` via `/exit/manual`; `ExitService` looks up the unique `parking_session.ticket_code` directly (`TC-07`). <br>**A7 — Illegal State Transition (Step 11/12):** Any attempt to transition a `CLOSED` or `CANCELLED` session back to `ACTIVE` throws `IllegalTransitionException` (`TC-29`). |
| **Postconditions** | **Success (Entry):** One `parking_session` in `ACTIVE` state with a unique `ticket_code`, reserved slot locked and updated, entrance display updated. <br>**Success (Exit):** Session moved to `CLOSED`, payment recorded (if `fee_paisa > 0`), slot released to `FREE`. <br>**Failure / Fallback:** No duplicate or corrupt session created; alert or manual guard task recorded. |
| **Related Test IDs** | `TC-01`, `TC-02`, `TC-03`, `TC-04`, `TC-05`, `TC-06`, `TC-07`, `TC-08`, `TC-23`, `TC-29`, `TC-36` |

---

### UC-2: Guide Vehicle and Track Slot (Feature F2)

| Field | Specification |
|---|---|
| **ID** | `UC-2` |
| **Name** | Guide Vehicle and Track Slot |
| **Feature** | **F2** — Real-time slot tracking, guidance, and wrong-slot self-correction |
| **Actors** | **Primary:** Guard, Driver (guided by entrance display) <br>**Secondary:** Administrator (live monitoring / replay), Plate Recognition Service / Vision Occupancy Source (`OccupancySource`) |
| **Trigger** | `EntryService` requests a slot during `UC-1`, or `SlotService` receives a slot occupancy observation (`POST /api/slots/{id}/observations` or `ReplayEngine` reading `occupancy.jsonl`). |
| **Preconditions** | 1. Lot sections (`S1`, `S2`, `L1`, `L2`) and slots (`distance_rank`, `status`, optimistic `version`) exist in DB. <br>2. For re-ID matching, `vehicle_fingerprint` contains 512-dim appearance vectors for waiting (`parked_at IS NULL`) sessions. |
| **Main Flow — Allocation & Guidance** | 1. Inside a database transaction, `SlotService` acquires a pessimistic write lock (`@Lock(PESSIMISTIC_WRITE)`) on candidate slots in the lot. <br>2. If an active `CONFIRMED` booking matches the entering plate in the active arrival window, `NearestSlotAllocator` / `SlotService` selects the booked slot and marks the booking `CHECKED_IN`. <br>3. Otherwise, `SlotService` filters slots with `status == FREE` and **no** `CONFIRMED` booking starting within the next 2 hours (configurable), and selects the slot with the lowest `distance_rank`. <br>4. Chosen slot transitions to `RESERVED` and is bound to `parking_session.assigned_slot_id`. <br>5. **After** transaction commit (`TransactionSynchronization` / post-commit publisher), `EventPublisher` broadcasts the slot grid update to `/topic/lots/{lotId}/slots` and entrance guidance (`"S1 - Slot 07"` with partly masked plate) to `/topic/gates/{gateId}/display`. |
| **Main Flow — Occupancy Tracking & Confirmation** | 6. Overhead vision / simulator sends `(slotId, occupied, coverage, embedding)` observations to `SlotService`. <br>7. `OccupancyDebouncer` requires **3 identical consecutive observations** (`occupied == true` x3 or `occupied == false` x3) before reporting a confirmed state transition, filtering transient pedestrian or noise flicker (`TC-11`). <br>8. When a slot transitions to confirmed `OCCUPIED`: if an `ACTIVE` session was assigned to that slot and has `parked_at == null`, `SlotService` sets `actual_slot_id = assigned_slot_id`, stamps `parked_at`, sets `slot.status = OCCUPIED`, and publishes to `/topic/lots/{lotId}/slots`. |
| **Alternative & Exception Flows** | **A1 — Concurrent Entry Requests for Last Free Slot (Step 1–4):** Pessimistic locking serializes allocation; under 20 concurrent threads requesting the last slot, exactly 1 succeeds and 19 receive `409 Conflict` (`LotFullException`, `TC-10`). <br>**A2 — Wrong-Slot Parking with Exactly 1 Waiting Car (Step 8):** Observed slot differs from `assigned_slot_id`, and exactly 1 `ACTIVE` session in the lot has `parked_at == null`. `RelocationResolver` automatically remaps `actual_slot_id` to the observed slot, sets the originally assigned slot back to `FREE` (unless reserved by a separate upcoming booking), marks `parked_at`, raises a `WRONG_SLOT` alert (`UC-5`), and publishes updated state (`TC-12`). <br>**A3 — Wrong-Slot Parking with Multiple Waiting Cars & Clear Re-ID Winner (Step 8):** `VehicleMatcher.Cosine(minScore=0.70, minMargin=0.10)` compares the slot observation's `VehicleFingerprint` against all unparked sessions in the lot. If best similarity `>= minScore` and `(best - secondBest) >= minMargin`, `RelocationResolver` remaps the winning session automatically, frees its old assigned slot, records the match scores for the "Why?" panel, and raises `WRONG_SLOT` (`TC-37`). <br>**A4 — Ambiguous Re-ID or Look-Alike Cars (Step 8):** If `VehicleMatcher` returns `AskGuard` (no car `>= minScore`, or margin `< minMargin` between top two candidates), system performs **no** automatic remap (`TC-13`, `TC-38`), raises a `WRONG_SLOT` / guard-decision alert, and waits for Guard resolution via `POST /api/sessions/{id}/relocate`. <br>**A5 — Unknown Vehicle in Unassigned Slot (Step 8):** If **zero** unparked `ACTIVE` sessions exist in the lot when a slot becomes confirmed `OCCUPIED`, `SlotService` marks the slot `OCCUPIED` and raises an `UNKNOWN_VEHICLE` alert (`UC-5`). <br>**A6 — Flickering Observations (Step 7):** Pattern `occupied, free, occupied` never reaches 3 consecutive identical reads; `OccupancyDebouncer` suppresses transition (`TC-11`). |
| **Postconditions** | **Success:** Every entering vehicle has at most one locked slot; observed slot state reflects physical reality; wrong-slot remappings are auditable via `/api/events/{id}/explanation`. <br>**Failure:** No double allocation; ambiguous relocations await explicit Guard confirmation. |
| **Related Test IDs** | `TC-09`, `TC-10`, `TC-11`, `TC-12`, `TC-13`, `TC-16`, `TC-24`, `TC-37`, `TC-38` |

---

### UC-3: View Availability and Book (Feature F3)

| Field | Specification |
|---|---|
| **ID** | `UC-3` |
| **Name** | View Availability and Book |
| **Feature** | **F3** — Online city-wide availability map and advance slot reservation |
| **Actors** | **Primary:** Driver (`ROLE_DRIVER` for booking/cancellation; anonymous/public for viewing availability), Scheduler (`@Scheduled` expiry job) <br>**Secondary:** None |
| **Trigger** | Driver opens the public city map (`/`), checks slot availability for a lot, submits a booking request (`POST /api/bookings`), or cancels an existing booking (`DELETE /api/bookings/{id}`); or Scheduler triggers its periodic expiry check. |
| **Preconditions** | 1. Lots (`Saddar`, `Blue Area`, `F-7 Markaz`) and slots exist in DB. <br>2. For creating/viewing/cancelling bookings, Driver is authenticated (`ROLE_DRIVER`) with a valid CSRF token (`X-XSRF-TOKEN`). |
| **Main Flow — Browse & Book** | 1. Driver views city-wide lots on the Leaflet map and accessible list (`GET /api/lots`), showing live free-slot counts and lot tariffs. <br>2. Driver selects a lot and optional `[startAt, endAt)` time window (`GET /api/lots/{id}/availability`) to view eligible slots (no plates or private session data exposed). <br>3. Driver submits `POST /api/bookings` with `{slotId, plate, startAt, endAt}`. <br>4. `BookingService` normalizes `plate` via `PlateNumber.of`, validates `TimeWindow` (`startAt < endAt`, duration `<= 12 hours`, `startAt` not in the past and `<= 7 days` ahead), and verifies the lot's `PlateFormat` accepts the plate. <br>5. Inside a transaction, `BookingService` acquires a `PESSIMISTIC_WRITE` lock on the target `slot`, verifies `slot.status != OUT_OF_SERVICE`, and checks for overlapping `CONFIRMED` or `CHECKED_IN` bookings using half-open intervals `[startAt, endAt)` (so `10:00–11:00` and `11:00–12:00` do **not** overlap, `TC-14`). <br>6. System saves `booking` (`status = CONFIRMED`) and returns HTTP `201 Created`. |
| **Main Flow — Arrival & Expiry** | 7. When the booked plate arrives within its booking window (`UC-1`), `SlotService` assigns the booked slot and sets `booking.status = CHECKED_IN` (`TC-16`). <br>8. Periodically, `Scheduler` executes the no-show sweep: any `CONFIRMED` booking where `clock.instant() > startAt.plusMinutes(20)` transitions to `EXPIRED`, releasing the slot for walk-ins (`TC-17`). |
| **Alternative & Exception Flows** | **A1 — Invalid Time Window or Plate (Step 4):** If `startAt >= endAt`, duration `> 12h`, `startAt > now + 7 days`, `startAt < now`, or plate invalid, system rejects with HTTP `400 ProblemDetail`. <br>**A2 — Overlapping Booking or Out-of-Service Slot (Step 5):** If `[startAt, endAt)` overlaps an existing `CONFIRMED`/`CHECKED_IN` booking on that slot (e.g., `10:00–11:00` vs `10:59–12:00`), system throws `DuplicateResourceException` / conflict and returns HTTP `409 Conflict` (`TC-15`). <br>**A3 — Driver Views or Cancels Own Booking:** Driver calls `GET /api/bookings/mine` or `DELETE /api/bookings/{id}`. If `booking.status == CONFIRMED` and `booking.user_id == caller.id`, status transitions to `CANCELLED` (HTTP `204`). <br>**A4 — Unauthorized Cancellation by Another Driver (Step A3):** If Driver A attempts to cancel Driver B's booking (`booking.user_id != caller.id`), system refuses with HTTP `403 Forbidden` and leaves the booking unchanged (`TC-18`). |
| **Postconditions** | **Success:** Confirmed booking persisted in UTC (`Instant`), half-open overlap invariant preserved, slot protected from conflicting bookings and nearby walk-in allocation within 2 hours of `startAt`. <br>**Expiry/Cancel:** Booking marked `EXPIRED` or `CANCELLED`; slot becomes eligible again. |
| **Related Test IDs** | `TC-14`, `TC-15`, `TC-16`, `TC-17`, `TC-18` |

---

### UC-4: Pay Fee and Receive Receipt (Feature F4)

| Field | Specification |
|---|---|
| **ID** | `UC-4` |
| **Name** | Pay Fee and Receive Receipt |
| **Feature** | **F4** — Automatic tariff-based fee calculation, idempotent digital payment, and e-receipt generation |
| **Actors** | **Primary:** Driver (`ROLE_DRIVER`, session owner) or Guard (`ROLE_GUARD` at exit booth) <br>**Secondary:** Payment Gateway (`PaymentGateway` / `SimulatedPaymentGateway`) |
| **Trigger** | `ExitService` initiates exit settlement (`UC-1`), or Driver/Guard submits payment via `POST /api/sessions/{id}/payments` or retrieves receipt via `GET /api/receipts/{no}`. |
| **Preconditions** | 1. A `parking_session` exists with `entry_at` and `exit_at` (`exit_at >= entry_at`). <br>2. Lot has a configured `TariffPolicy` (`HourlyTariff`, `FlatTariff`, or `PeakTariff`) in `long` paisa with `grace_minutes` (default `10`). <br>3. Caller is `ROLE_GUARD` or the owning `ROLE_DRIVER` (verified against session's vehicle/booking/user). |
| **Main Flow** | 1. `BillingService` calculates `Money` fee (`long` paisa, never `double`) via polymorphic `TariffPolicy.feeFor(entryAt, exitAt)`: <br>   - If stay `<= grace` (`10 min 00 s`), fee is `Money.ZERO` (`Rs 0`). <br>   - `HourlyTariff`: `rate * startedHours(entry, exit)` (e.g., `10 min 01 s` → `1` hr = `Rs 50`; `60 min 00 s` → `Rs 50`; `60 min 01 s` → `Rs 100`). <br>   - `FlatTariff`: fixed `price` regardless of hours beyond grace (`Rs 100`). <br>   - `PeakTariff`: each started hour `i` is evaluated in `Asia/Karachi` local time at `entry + i hours`; hours starting in `[peakStart, peakEnd)` (e.g., `17:00–21:00`) charge `peak` (`Rs 80`), otherwise `offPeak` (`Rs 50`), so `16:30–18:30` charges `50 + 80 = Rs 130` (`13000` paisa, `TC-19`, `TC-39`). <br>2. Session moves to `AWAITING_PAYMENT` with `fee_paisa` persisted; barrier remains closed while `fee_paisa > 0`. <br>3. Driver or Guard submits `POST /api/sessions/{id}/payments` with `{method, outcome, idempotencyKey}` (no card numbers collected). <br>4. `BillingService` checks `payment.idempotency_key`; if not yet processed, invokes `PaymentGateway`. <br>5. On `SUCCEEDED`, system records `payment` (`amount_paisa`, `method`, `gateway_ref`, `paid_at`), generates unique `receipt` (`receipt_no`), transitions session `AWAITING_PAYMENT -> CLOSED` (and linked booking to `COMPLETED`), frees the slot to `FREE`, opens the barrier, and returns payment + `receiptNo`. <br>6. Driver or Guard opens `GET /api/receipts/{no}` (`/receipt/:no` printable view) showing receipt number, plate, lot, slot, entry/exit timestamps, duration, tariff type, and amount in Rs/paisa. |
| **Alternative & Exception Flows** | **A1 — Zero-Fee Stay Within Grace Period (Step 1–2):** If `fee_paisa == 0` (`<= 10 min`), session settles automatically to `CLOSED`, slot is freed, and barrier opens without gateway charge. <br>**A2 — Exit Before Entry (`exitAt.isBefore(entryAt)` at Step 1):** `TariffPolicy` throws `IllegalArgumentException` (`TC-20`), mapped to HTTP `400 ProblemDetail`. <br>**A3 — Payment Declined or Gateway Timeout (Step 4–5):** `SimulatedPaymentGateway` returns `DECLINED` or `TIMEOUT`. System records failed attempt (or rejects without closing session), keeps barrier closed (`barrierOpen = false`), leaves session in `AWAITING_PAYMENT`, and allows retry with a fresh `idempotencyKey` (`TC-21`). <br>**A4 — Duplicate Payment Request / Double Click (Step 4):** Repeating the same `idempotencyKey` returns the existing `SUCCEEDED` payment and `receiptNo` without creating a second payment or receipt row (`TC-22`). <br>**A5 — Unauthorized Driver Access (Step 3/6):** If Driver A requests payment or receipt for Driver B's session, system returns HTTP `403 Forbidden`. <br>**A6 — Replay Already-Closed Session (Step 3):** Submitting a *new* `idempotencyKey` for a `CLOSED` session fails with HTTP `409 Conflict` (`IllegalTransitionException`). |
| **Postconditions** | **Success:** Exactly one `SUCCEEDED` payment and one `receipt` per paid session; session `CLOSED`; slot `FREE`; barrier open. <br>**Declined/Timeout:** Barrier stays closed; session remains `AWAITING_PAYMENT`; zero duplicate charges. |
| **Related Test IDs** | `TC-19`, `TC-20`, `TC-21`, `TC-22`, `TC-29`, `TC-39` |

---

### UC-5: Monitor Analytics and Alerts (Feature F5)

| Field | Specification |
|---|---|
| **ID** | `UC-5` |
| **Name** | Monitor Analytics and Alerts |
| **Feature** | **F5** — Management analytics dashboard, occupancy forecasting, live alerts, and safe CSV export |
| **Actors** | **Primary:** Administrator (`ROLE_ADMIN` for analytics, forecast, CSV reports, alerts), Guard (`ROLE_GUARD` for viewing & acknowledging live alerts), Scheduler (periodic overstay detector) <br>**Secondary:** Domain Event Publisher (`EventPublisher` reacting to `ParkingEvent`s from `UC-1`/`UC-2`) |
| **Trigger** | Domain events occur (`FLAGGED_PLATE`, `LOT_FULL`, `MISREAD_PLATE`, `WRONG_SLOT`, `UNKNOWN_VEHICLE`), Scheduler detects an overstay (`OVERSTAY`), Guard/Admin acknowledges an alert (`POST /api/alerts/{id}/ack`), or Administrator requests analytics/forecast/CSV endpoints. |
| **Preconditions** | 1. Caller is authenticated as `ROLE_ADMIN` for `/api/admin/**` analytics/reports, or `ROLE_GUARD` / `ROLE_ADMIN` for `/api/alerts/**` and `/topic/alerts`. <br>2. Historical closed sessions (including seeded 60-day reproducible history tagged `simulatedHistory: true`) exist for analytics/forecasting. |
| **Main Flow — Live Alerts** | 1. Domain event listeners (`AlertService`) evaluate events published after transaction commit: <br>   - `FLAGGED_PLATE` (`HIGH` severity) when an active `flagged_plate` enters (`TC-23`). <br>   - `LOT_FULL` (`HIGH` / `MEDIUM`) when the last eligible free slot in a lot is taken (`TC-24`). <br>   - `MISREAD_PLATE`, `WRONG_SLOT`, `UNKNOWN_VEHICLE` from `UC-1`/`UC-2`. <br>   - `OVERSTAY` raised by `Scheduler` for sessions exceeding configurable stay limit. <br>2. Before inserting a new `alert`, `AlertService` checks whether an unacknowledged alert (`acknowledged_at IS NULL`) with the same `(lot_id, type, session_id)` — or `(lot_id, type)` for `LOT_FULL` — already exists; if so, it suppresses the duplicate (`TC-24`). <br>3. New alerts persist to `alert` and push over STOMP `/topic/alerts` within 2 seconds (`TC-23`). <br>4. Guard or Admin reviews alerts (`GET /api/alerts`) and acknowledges via `POST /api/alerts/{id}/ack`, recording `acknowledged_at` and `acknowledged_by`. |
| **Main Flow — Analytics, Forecast & Reports** | 5. Administrator opens `/admin` dashboard: <br>   - `HeatmapBuilder` computes 7x24 day-by-hour average occupancy percentages in `Asia/Karachi` (`GET /api/admin/analytics/heatmap`, `TC-25`). <br>   - `AnalyticsService` computes per-section utilisation, dwell-time statistics, daily revenue trend, and repeat-visitor stats. <br>   - `OccupancyForecaster` computes weighted mean occupancy over the same `(dayOfWeek, hour)` across the last 8 weeks using Commons Math `Mean.evaluate(values, weights)` (more recent weeks weighted higher) and reports held-out MAE%. <br>6. Administrator exports session history via `GET /api/admin/reports/sessions.csv`; `ReportService` writes CSV via Apache Commons CSV and prefixes any cell starting with `=`, `+`, `-`, or `@` with a leading apostrophe `'` to neutralize spreadsheet formula injection (`TC-26`). |
| **Alternative & Exception Flows** | **A1 — Unauthorized Access to Admin Analytics/Media:** If a `DRIVER` (or `GUARD` for `/api/admin/**`) accesses admin analytics/reports (`TC-27`) or a `DRIVER` requests `/media/**` (`TC-41`) or subscribes to `/topic/alerts`, Spring Security / WebSocket security rejects with HTTP `403 Forbidden` / STOMP access denied. <br>**A2 — Duplicate Alert Suppressed (Step 2):** If a `LOT_FULL` alert is already unacknowledged for a lot, subsequent triggers do not create another alert row until the active one is acknowledged (`TC-24`). <br>**A3 — Insufficient Historical Data (Step 5):** If fewer than 8 weeks exist for a `(dayOfWeek, hour)` bucket, `OccupancyForecaster` evaluates over available weeks (or returns `0` with `sampleCount: 0` if none). |
| **Postconditions** | **Success:** Unacknowledged alerts are visible live without duplicates; analytics and forecasts match underlying closed sessions with `"Simulated history"` badge where seeded; exported CSV is formula-safe. |
| **Related Test IDs** | `TC-02`, `TC-12`, `TC-23`, `TC-24`, `TC-25`, `TC-26`, `TC-27`, `TC-41` |

---

## 3. Supporting Administrator Use Cases (Not a 6th Feature)

Per `IMPLEMENTATION_PLAN.md` §10.1, the main Use Case diagram includes the following supporting Administrator operations that feed `UC-1`, `UC-2`, `UC-4`, and `UC-5`:

| ID | Supporting Use Case | Primary Actor | Summary & Related Test IDs |
|---|---|---|---|
| **UC-S1** | **Import Vision Results** | Administrator | Uploads `results_<jobKey>.zip` (`POST /api/vision/jobs/{id}/results`). `ResultsArchive` blocks path traversal (`TC-33`) and oversized archives; `VisionImportService` validates `schema_version == 1`, `job_id` (`TC-35`), exact `counts` (`TC-31`), SHA-256 checksums (`TC-34`), no unlisted files, and idempotency (`TC-32`), transitioning `vision_job` to `READY` (or `FAILED` on validation error). |
| **UC-S2** | **Replay Footage** | Administrator (watched by Guard/Admin in Live Monitor) | Starts, pauses, resumes, restarts, or stops a `ReplayRun` (`POST /api/replay-runs/**`). `ReplayEngine` sorts clips by `scenario_start`, advances `ScenarioClock` (`scenarioStart + t_ms`) so short clips yield realistic fees (`TC-39` Rs 130 peak tariff), routes reads/occupancy through the **exact same** `EntryService`/`SlotService`/`ExitService`, and emits 500 ms sync ticks on `/topic/replay/{runId}` keeping video and events aligned without duplicate sessions on restart (`TC-40`). |
| **UC-S3** | **Manage Inventory, Security & Auth** | Administrator / All Users | Role-protected CRUD for lots, sections, slots, tariffs, users, flagged plates (`/api/admin/**`, `TC-27`); login/register/logout/CSRF (`TC-28` non-enumerating 401); and protected media access (`/media/**`, `TC-41`). |

---

## 4. Complete Test-Case Traceability Matrix (`TC-01` to `TC-41`)

Every test ID defined in `IMPLEMENTATION_PLAN.md` §9.2 mapped to its Use Case and Feature:

| Test ID | Feature / Area | Primary Use Case | Secondary / Related UC | Verification Summary |
|---|---|---|---|---|
| `TC-01` | F1 | `UC-1` | `UC-2` | Entry read `abc-123` (`0.95`) opens `ACTIVE` session for `ABC123`, slot shown |
| `TC-02` | F1 | `UC-1` | `UC-5` | Confidence `0.79` rejected; no session; `MISREAD_PLATE` alert; manual form |
| `TC-03` | F1 | `UC-1` | — | Boundary confidence `0.80` accepted |
| `TC-04` | F1 | `UC-1` | — | Duplicate plate entry rejected with `409 Conflict`; only 1 active session |
| `TC-05` | F1 | `UC-1` | — | Exit read `ABC128` fuzzy-matches sole open session `ABC123` (distance 1) |
| `TC-06` | F1 | `UC-1` | — | Exit read `ABC128` with `ABC123` & `ABC127` open returns `Ambiguous`; guard decides |
| `TC-07` | F1 | `UC-1` | — | Exit with QR `ticket_code` locates exact open session |
| `TC-08` | F1 | `UC-1` | — | Recognizer timeout throws `PlateRecognitionException` (`503`); manual fallback active |
| `TC-09` | F2 | `UC-2` | — | Free slots with ranks `3, 1, 2` allocate lowest rank `1` |
| `TC-10` | F2 | `UC-2` | — | 20 threads contend for last free slot: 1 succeeds, 19 get `409` ("lot full") |
| `TC-11` | F2 | `UC-2` | — | `OccupancyDebouncer` ignores `occupied, free, occupied` flicker (needs 3 identical) |
| `TC-12` | F2 | `UC-2` | `UC-5` | 1 unparked session, different slot occupied → auto-remapped, old freed, `WRONG_SLOT` alert |
| `TC-13` | F2 | `UC-2` | — | 2 unparked sessions, unassigned slot occupied (no clear winner) → guard decides |
| `TC-14` | F3 | `UC-3` | — | Half-open `[10:00, 11:00)` and `[11:00, 12:00)` on same slot both accepted |
| `TC-15` | F3 | `UC-3` | — | Overlapping `10:00–11:00` and `10:59–12:00` on same slot returns `409` |
| `TC-16` | F3 | `UC-3` | `UC-1`, `UC-2` | Booked plate arrives within window → booked slot assigned, `CHECKED_IN` |
| `TC-17` | F3 | `UC-3` | — | No arrival 20 min after `start_at` → Scheduler expires booking (`EXPIRED`), slot released |
| `TC-18` | F3 | `UC-3` | — | Driver A attempts to cancel Driver B's booking → `403` refused, booking unchanged |
| `TC-19` | F4 | `UC-4` | — | All worked tariff rows (grace `0`, `10:01` Rs `50`, `60:00` Rs `50`, `60:01` Rs `100`, peak `16:30–18:30` Rs `130`, flat Rs `100`) exact |
| `TC-20` | F4 | `UC-4` | — | `exitAt < entryAt` throws `IllegalArgumentException` |
| `TC-21` | F4 | `UC-4` | — | Declined payment leaves barrier closed and allows retry |
| `TC-22` | F4 | `UC-4` | — | Repeated request with same `idempotencyKey` yields 1 payment and 1 receipt |
| `TC-23` | F5 | `UC-5` | `UC-1` | Flagged plate entry triggers high-severity `FLAGGED_PLATE` alert within 2 s |
| `TC-24` | F5 | `UC-5` | `UC-2` | Filling last slot creates exactly one unacknowledged `LOT_FULL` alert |
| `TC-25` | F5 | `UC-5` | — | `HeatmapBuilder` produces exact values on hand-calculated dataset |
| `TC-26` | F5 | `UC-5` | — | CSV export prefixes `=1+1` (and `+`, `-`, `@`) with leading `'` |
| `TC-27` | Security | `UC-5` | `UC-S3` | `DRIVER` requesting `/api/admin/**` receives `403 Forbidden` |
| `TC-28` | Security | `UC-S3` | `UC-3`, `UC-5` | Wrong password and unknown email return identical generic `401` message |
| `TC-29` | SC | `UC-1` | `UC-4` | Moving `CLOSED` session to `ACTIVE` throws `IllegalTransitionException` |
| `TC-30` | SC | `UC-S3` | All | Broken rep invariant in test fixture triggers `AssertionError` under `-ea` |
| `TC-31` | Vision | `UC-S1` | `UC-1`, `UC-2` | Valid `results_<id>.zip` import transitions job to `READY` with matching manifest counts |
| `TC-32` | Vision | `UC-S1` | — | Re-importing identical results zip is idempotent (no duplicate rows) |
| `TC-33` | Vision | `UC-S1` | — | Zip entry `../evil.txt` rejected; zero files written outside target folder |
| `TC-34` | Vision | `UC-S1` | — | Single-byte file modification fails SHA-256 verification naming the corrupted file |
| `TC-35` | Vision | `UC-S1` | — | Mismatched `job_id` or `schema_version != 1` rejected with clear error |
| `TC-36` | F1 | `UC-1` | — | `PlateVoter` elects `ABC123` from `[ABC123(0.9), ABC123(0.8), A8C123(0.6)]` |
| `TC-37` | F2 | `UC-2` | — | `VehicleMatcher` auto-remaps when 1 of 2 waiting cars clearly wins cosine score + margin |
| `TC-38` | F2 | `UC-2` | — | `VehicleMatcher` returns `AskGuard` when 2 waiting cars look alike |
| `TC-39` | F4 | `UC-4` | `UC-S2` | Replay with `entry_01` at `16:30` and `exit_01` at `18:30` (peak tariff) bills `Rs 130` (`13000` paisa) |
| `TC-40` | GUI | `UC-S2` | `UC-1`, `UC-2` | Pause, resume, and restart during replay keep video/events synchronized without duplicate sessions |
| `TC-41` | Security | `UC-5` | `UC-S3` | `DRIVER` requesting `/media/**` receives `403 Forbidden` |
