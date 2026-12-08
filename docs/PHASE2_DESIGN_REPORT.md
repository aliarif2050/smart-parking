# Military College of Signals, NUST
## Department of Computer Software Engineering

| Course | Details |
|---|---|
| **Subject** | Software Construction, BESE-30 (Fall 2026) |
| **Submitted To** | Snr. Lec. Fawad Khan |
| **Class** | BESE 30 (A) |

### Submitted By

| Member Name | CMS ID | Primary Role |
|---|---|---|
| NC M. Abdullah | `505231` | Team Lead, Requirements, Contracts & Python–Java Integration |
| ASC Maaz | `[CMS ID pending]` | System Designer, UML & React Frontend |
| NC Ibrahim Muhammad Abbas | `[CMS ID pending]` | Backend Developer (Java, Spring Boot, Security, Billing, Replay) |
| NC Sheeraz | `[CMS ID pending]` | QA, Testing, Domain Verification & User Manual |
| NC Ali Arif | `[CMS ID pending]` | ML / Computer Vision Pipeline, Re-ID Calibration & Forecasting |

---

# Smart City Online Parking and Management System
## PBL Phase 2: Analysis and Design Report

**CLO 2 | 10 Marks | Fall 2026**

---

## Contents

1. [Introduction](#1-introduction)
2. [Tools and Technologies](#2-tools-and-technologies)
3. [Architecture](#3-architecture)
4. [Use Cases](#4-use-cases)
5. [Class Diagrams](#5-class-diagrams)
6. [Sequence Diagrams](#6-sequence-diagrams)
7. [State and ER Diagrams](#7-state-and-er-diagrams)
8. [Deployment](#8-deployment)
9. [Software Construction Decisions](#9-software-construction-decisions)
10. [Changes Since Phase 1](#10-changes-since-phase-1)
11. [References](#11-references)

---

## 1. Introduction

Urban commercial centers in Rawalpindi and Islamabad (Saddar, Blue Area, F-7 Markaz) suffer from traffic congestion caused by drivers cruising for kerb parking, opaque manual paper-slip gate operations, revenue leakage from cash handling, and zero live occupancy visibility. Existing parking lot CCTV cameras record video passively without supporting automated vehicle entry, guidance, or management analytics.

Phase 2 transforms the Phase 1 inception proposal into a verified object-oriented architecture and UML design specification for the **Smart City Online Parking and Management System** covering all five fixed features:

- **F1:** Automated entry and exit by number plate (with low-confidence guard fallback and QR tickets)
- **F2:** Live slot tracking, nearest-slot guidance, 3-frame debouncing, and wrong-slot self-correction
- **F3:** City-wide availability map and advance time-window booking with automatic no-show expiry
- **F4:** Automatic tariff-based fee calculation, idempotent digital payment simulation, and printable e-receipts
- **F5:** Admin analytics dashboard (7×24 occupancy heatmap, utilisation, dwell, revenue, repeat visitors, 8-week weighted occupancy forecast), live alerts, and formula-safe CSV export

A central architectural principle governs the design: **Java holds all business logic and state machines**. Python vision scripts only convert video frames into observations (`plate_reads.jsonl`, `fingerprints.jsonl`, `occupancy.jsonl`), and the React / Thymeleaf frontend only displays Java's decisions and submits requests.

---

## 2. Tools and Technologies

| Layer | Technology / Library | Version | Purpose & License Notes |
|---|---|---|---|
| **Core Language** | Java | `21` (LTS) | Records, `sealed` interfaces, pattern-matching `switch`, `java.time` |
| **Backend Framework** | Spring Boot | `4.1.3` | Modular starters (`webmvc`, `data-jpa`, `flyway`, `security`, `websocket`, `thymeleaf`, `validation`) |
| **Database** | PostgreSQL / H2 (PostgreSQL mode) | `17` / `18` (H2 `2.4`) | Production persistence on PostgreSQL; H2 PostgreSQL mode for zero-install `demo` and automated tests |
| **Migrations** | Flyway | Managed (`V1`–`V3`) | Portable SQL DDL and reference seed data |
| **Security** | Spring Security + BCrypt | Managed | Session cookie (`JSESSIONID`) + CSRF (`XSRF-TOKEN`); roles `DRIVER`, `GUARD`, `ADMIN` |
| **Live Messaging** | Spring WebSocket (STOMP) | Managed | Broker topics `/topic/*` with subscription role enforcement |
| **Algorithms & Utilities** | Apache Commons Text (`LevenshteinDistance`) | `1.15.0` | Bounded edit-distance `<= 1` fuzzy exit matching |
| | Apache Commons Math (`RealVector`, `Mean`) | `3.6.1` | Cosine re-ID similarity and weighted weekday-hour forecasting |
| | Apache Commons CSV | `1.14.1` | RFC 4180 CSV export and `truth.csv` parsing |
| | ZXing (`core`, `javase`) | `3.5.4` | Pure-Java QR code ticket generation |
| **Testing & Coverage** | JUnit, AssertJ, Mockito, MockMvc, JaCoCo | Managed / `0.8.14` | Unit, service, JPA, security, concurrency, and coverage reporting |
| **Web Frontend** | React + TypeScript + Vite | `19.3.1` / `5.8.3` / `8.4.1` | Responsive SPA embedded into the Spring Boot JAR (`/` static assets) |
| | Leaflet / Recharts / `@stomp/stompjs` | `1.9.4` / `3.11.3` / `7.1.0` | City map (OSM attribution), analytics charts, STOMP WebSocket updates |
| **Java UI Fallback** | Thymeleaf (`/classic/**`) | Managed | Server-rendered pure-Java UI shell sharing the exact Spring service layer |
| **Batch Vision (Colab)** | Python + `rfdetr` + `paddleocr` + `paddlepaddle` + `onnxruntime` | `3.12` / `1.13.0` / `3.8.0` / `3.3.1` / `1.32.0` | Apache-2.0 detector/OCR + MIT OpenVINO `vehicle-reid-0001` ONNX |
| **Design Tooling** | PlantUML (`!pragma layout smetana`) | `1.2026.10` | Version-controlled `.puml` sources and 300 DPI `.png` exports |

---

## 3. Architecture

### 3.1 Clean Layered Dependency Rule

The backend enforces strict inward dependencies:

`web -> application -> domain <- infrastructure`

- **`domain`**: Pure Java 21 ADTs, value objects, strategies, state machines, and small algorithm wrappers (`Money`, `PlateNumber`, `TariffPolicy`, `ParkingSession`, `TimeWindow`, `OccupancyDebouncer`, `VehicleFingerprint`, `VehicleMatcher`, `PlateVoter`, `HeatmapBuilder`, `OccupancyForecaster`, `EventLog`, `ParkingException`). Zero Spring, JPA, HTTP, or Lombok dependencies.
- **`application`**: Use-case orchestration (`EntryService`, `ExitService`, `SlotService`, `BookingService`, `BillingService`, `AnalyticsService`, `AlertService`, `ReportService`, `ExplanationService`, `LotQueryService`, `VisionJobService`, `VisionImportService`, `ReplayEngine`, `ScenarioClock`) and output ports (`PlateRecognizer`, `OccupancySource`, `PaymentGateway`, `EventPublisher`).
- **`infrastructure`**: Spring Data JPA entities and repositories, Flyway migrations, `SimulatedPlateRecognizer` / `ReplayPlateRecognizer` / `HttpPlateRecognizer`, `SimulatedPaymentGateway`, `QrTicketGenerator`, `StompEventPublisher`, `ResultsArchive` / `JobPackager` / `JsonLinesReader` / `MediaStore`, `SecurityConfig`, and `DemoDataSeeder`.
- **`web`**: REST controllers, RFC 9457 `GlobalExceptionHandler`, `WebSocketConfig`, `MediaController`, `SpaForwardController`, and `ClassicJavaUiController`.

![Package and Clean Architecture Diagram](file:///C:/dev/smart-parking/docs/uml/14-package-diagram.png)

*(Source: [14-package-diagram.puml](file:///C:/dev/smart-parking/docs/uml/14-package-diagram.puml))*

### 3.2 Design Patterns Applied

| Pattern | Where Applied | Why It Is Needed |
|---|---|---|
| **Strategy** | `TariffPolicy`, `PlateRecognizer`, `SlotAllocator`, `VehicleMatcher` | Swaps pricing rules, vision sources (`simulated`/`replay`/`http`), slot allocation, and re-ID matching without changing services. |
| **State Machine** | `SessionStatus` (`canMoveTo`), `BookingStatus` | Rejects illegal transitions (e.g., `CLOSED -> ACTIVE`) in one verifiable domain enum (`TC-29`). |
| **Observer** | `ParkingEvent` (`sealed`) + `EventPublisher` (`StompEventPublisher`) | Decouples gate/slot transactions from post-commit WebSocket pushes and alert handlers. |
| **Repository** | Spring Data JPA interfaces (`SlotRepository`, `ParkingSessionRepository`, etc.) | Keeps SQL and pessimistic locking (`@Lock(PESSIMISTIC_WRITE)`) isolated from domain logic. |
| **Adapter** | `HttpPlateRecognizer`, `ReplayPlateRecognizer`, `SimulatedPaymentGateway`, `QrTicketGenerator` | Isolates external HTTP inference, batch replay data, payment gateway simulation, and ZXing behind application ports. |
| **Factory Method** | `PlateNumber.of`, `Money.ofRupees`, `Money.ofPaisa`, `ParkingSession.open` | Enforces validation and representation invariants at object creation so invalid instances cannot exist. |

---

## 4. Use Cases

The main use case diagram defines **6 actors** — human primary actors (**Driver**, **Guard**, **Administrator**) and system actors (**Plate Recognition Service**, **Payment Gateway**, **Scheduler**) — along with proper `<<include>>` and `<<extend>>` relationships across **UC-1 to UC-5** and the two supporting Administrator operational use cases (*Import vision results* and *Replay footage*, which are operational tools rather than a sixth feature).

![Main Use Case Diagram](file:///C:/dev/smart-parking/docs/uml/01-use-case.png)

*(Source: [01-use-case.puml](file:///C:/dev/smart-parking/docs/uml/01-use-case.puml); full specification tables for `UC-1`..`UC-5` and `UC-S1`..`UC-S3` are documented in [`USE_CASES.md`](file:///C:/dev/smart-parking/docs/USE_CASES.md).)*

### Summary of Core Use Cases

| ID | Use Case | Feature | Primary Actors | Key Highlights & Exception Paths |
|---|---|---|---|---|
| **UC-1** | Record Vehicle Entry and Exit | F1 | Guard, Driver, Plate Recognition Service | Multi-frame `PlateVoter` + `PlateNormalizer` (`0.80` confidence gate + `PlateFormat`); `MANUAL_REQUIRED` + `MISREAD_PLATE` fallback (`TC-02`), duplicate `409` guard (`TC-04`), unique distance-1 fuzzy exit (`TC-05`) vs `AMBIGUOUS` (`TC-06`), QR ticket exit (`TC-07`), `503` timeout fallback (`TC-08`). |
| **UC-2** | Guide Vehicle and Track Slot | F2 | Guard, Driver, Plate Recognition Service | Pessimistic-locked lowest `distance_rank` allocation excluding 2h bookings (`TC-09`, `TC-10`); 3-frame `OccupancyDebouncer` (`TC-11`); wrong-slot auto-remap for 1 waiting car (`TC-12`) or clear `VehicleMatcher` winner (`TC-37`), else `AskGuard` (`TC-13`, `TC-38`). |
| **UC-3** | View Availability and Book | F3 | Driver, Scheduler | Public Leaflet map + accessible list (`GET /api/lots`, `/availability`); half-open `[startAt, endAt)` booking under slot lock (`TC-14`, `TC-15`); arrival check-in (`TC-16`); 20-min `@Scheduled` no-show expiry (`TC-17`); owner-only cancel (`TC-18`). |
| **UC-4** | Pay Fee and Receive Receipt | F4 | Driver, Guard, Payment Gateway | Exact `long` paisa `TariffPolicy` billing with 10-min grace (`TC-19`, `TC-20`); simulated Approve/Decline/Timeout gateway (`TC-21`); `idempotencyKey` deduplication (`TC-22`); printable e-receipt. |
| **UC-5** | Monitor Analytics and Alerts | F5 | Administrator, Guard, Scheduler | 7×24 heatmap (`TC-25`), section utilisation, dwell, revenue, repeat visitors, 8-week weighted forecast; deduplicated `FLAGGED_PLATE` (`TC-23`), `LOT_FULL` (`TC-24`), `OVERSTAY`, `MISREAD_PLATE`, `WRONG_SLOT`, `UNKNOWN_VEHICLE` alerts; formula-safe CSV export (`TC-26`). |

---

## 5. Class Diagrams

### 5.1 Domain Model Class Diagram

Captures core entities, value objects, enums, multiplicities, composition (`ParkingLot *-- Section *-- Slot`), and associations across `domain.*`.

![Domain Model Class Diagram](file:///C:/dev/smart-parking/docs/uml/02-domain-class.png)

*(Source: [02-domain-class.puml](file:///C:/dev/smart-parking/docs/uml/02-domain-class.puml))*

### 5.2 Strategy, Sealed Interface, and Exception Inheritance Diagram

Illustrates polymorphic strategies (`TariffPolicy`, `PlateRecognizer`, `VehicleMatcher`, `SlotAllocator`), sealed outcome hierarchies (`TariffPolicy`, `VehicleMatcher.Decision`), and the distinction between unchecked `ParkingException` subclasses (rule/state errors) and checked `PlateRecognitionException` (forcing callers to handle recognizer outages with manual fallback).

![Strategy and Inheritance Class Diagram](file:///C:/dev/smart-parking/docs/uml/03-strategy-inheritance-class.png)

*(Source: [03-strategy-inheritance-class.puml](file:///C:/dev/smart-parking/docs/uml/03-strategy-inheritance-class.puml))*

### 5.3 Application Layer Class Diagram

Shows wiring across `web` REST/Thymeleaf controllers (`AuthController`, `GateController`, `SlotController`, `LotController`, `BookingController`, `BillingController`, `AnalyticsController`, `AlertController`, `ReportController`, `ExplanationController`, `AdminCrudController`, `VisionController`, `ReplayController`, `MediaController`, `DemoResetController`, `ClassicJavaUiController`, `SpaForwardController`), `application` services, `application.port` interfaces, and `infrastructure` adapters and Spring Data repositories.

![Application Layer Class Diagram](file:///C:/dev/smart-parking/docs/uml/04-application-class.png)

*(Source: [04-application-class.puml](file:///C:/dev/smart-parking/docs/uml/04-application-class.puml))*

---

## 6. Sequence Diagrams

All six major operational interactions are modeled with exact Java class/method calls and `alt` exception/fallback branches:

1. **Automated Entry (`05-seq-entry.png`)** — Gate capture → `PlateRecognizer` → `PlateVoter` / `PlateNormalizer` → `alt` high confidence (`>= 0.80` & valid format: check flagged plate, check duplicate, `SlotService.allocateNearestSlot` under lock, open session, post-commit display & slot WebSocket push) vs. low confidence (`MISREAD_PLATE` alert, manual form).  
   ![Entry Sequence Diagram](file:///C:/dev/smart-parking/docs/uml/05-seq-entry.png)
2. **Wrong-Slot Self-Correction (`06-seq-wrong-slot.png`)** — `SlotService.recordObservation` → `OccupancyDebouncer` (3 consecutive identical reads) → `RelocationResolver` with `alt` branches for assigned slot match, 1 waiting car auto-remap, `VehicleMatcher.Cosine(0.70, 0.10)` clear re-ID winner, `AskGuard` look-alike escalation, and `UNKNOWN_VEHICLE`.  
   ![Wrong-Slot Correction Sequence Diagram](file:///C:/dev/smart-parking/docs/uml/06-seq-wrong-slot.png)
3. **Advance Booking with Pessimistic Lock (`07-seq-booking.png`)** — `BookingController` → `BookingService` → `TimeWindow` validation → `SlotRepository.findByIdForUpdate` (`PESSIMISTIC_WRITE`) → half-open `[startAt, endAt)` overlap check → `alt` success (`201 Created`) vs. conflict (`409 SlotConflictException`).  
   ![Booking Sequence Diagram](file:///C:/dev/smart-parking/docs/uml/07-seq-booking.png)
4. **Exit, Fee Calculation, Payment & Receipt (`08-seq-exit-payment.png`)** — `ExitService` → `PlateMatcher` (`alt` exact / unique fuzzy / `AMBIGUOUS` / QR) → `TariffPolicy.feeFor` → `AWAITING_PAYMENT` → `BillingService.processPayment` (`idempotencyKey` check + `PaymentGateway`) → `alt` `DECLINED`/`TIMEOUT` (barrier closed, retryable) vs. `SUCCEEDED` (`Receipt` issued, `CLOSED`, slot `FREE`, barrier opens).  
   ![Exit and Payment Sequence Diagram](file:///C:/dev/smart-parking/docs/uml/08-seq-exit-payment.png)
5. **Alert Raised and Pushed (`09-seq-alert.png`)** — Domain event trigger (`FLAGGED_PLATE`, `LOT_FULL`, `WRONG_SLOT`, `OVERSTAY`) → `AlertService.raiseIfAbsent` deduplication check → DB persist → post-commit `StompEventPublisher` push to `/topic/alerts` → Guard/Admin acknowledgment.  
   ![Alert Sequence Diagram](file:///C:/dev/smart-parking/docs/uml/09-seq-alert.png)
6. **Vision Job Export, Colab Processing, Import & Replay (`10-seq-vision-replay.png`)** — Vision Lab clip upload & convex polygon calibration → `JobPackager` (`job_<id>.zip`) → offline Colab GPU execution (`results_<id>.zip`) → `VisionImportService` (`ResultsArchive` zip-slip guard + SHA-256 verification + JSONL validation) → `ReplayEngine` + `ScenarioClock` driving `EntryService`/`SlotService`/`ExitService` and emitting `/topic/replay/{runId}` sync ticks.  
   ![Vision Job and Replay Sequence Diagram](file:///C:/dev/smart-parking/docs/uml/10-seq-vision-replay.png)

---

## 7. State and ER Diagrams

### 7.1 Parking Session State Machine

`SessionStatus` transitions (`ACTIVE -> AWAITING_PAYMENT -> CLOSED` and `ACTIVE -> CANCELLED`) are enforced directly by `SessionStatus.canMoveTo(next)` and `ParkingSession.transitionTo(next)`. Terminal states (`CLOSED`, `CANCELLED`) reject any further transition with `IllegalTransitionException` (`TC-29`).

![Parking Session State Machine](file:///C:/dev/smart-parking/docs/uml/12-state-session.png)

*(Source: [12-state-session.puml](file:///C:/dev/smart-parking/docs/uml/12-state-session.puml))*

### 7.2 Entity-Relationship Diagram

Represents all 19 core relational tables from [`V1__schema.sql`](file:///C:/dev/smart-parking/backend/src/main/resources/db/migration/V1__schema.sql) and `decision_event` from [`V3__decision_events.sql`](file:///C:/dev/smart-parking/backend/src/main/resources/db/migration/V3__decision_events.sql), storing all instants in UTC `TIMESTAMP WITH TIME ZONE` and interpreting tariff/heatmap wall times in `Asia/Karachi`.

![Entity Relationship Diagram](file:///C:/dev/smart-parking/docs/uml/13-er-diagram.png)

*(Source: [13-er-diagram.puml](file:///C:/dev/smart-parking/docs/uml/13-er-diagram.puml))*

---

## 8. Deployment

The deployment diagram separates the **Prototype / Demo Layout** (single `smart-parking.jar` running on JVM 21 `-ea` with embedded React static assets, H2/PostgreSQL database, local `./media` store, optional local Python FastAPI node, and Google Colab offline batch runtime linked via manual `job_<id>.zip` / `results_<id>.zip` exchange) from the **Intended Production Layout** (TLS reverse proxy, Spring Boot cluster, managed PostgreSQL with read replica, on-site GPU inference consuming RTSP CCTV streams, S3/NAS media storage, and external PCI-DSS payment gateway).

![Deployment Diagram](file:///C:/dev/smart-parking/docs/uml/11-deployment.png)

*(Source: [11-deployment.puml](file:///C:/dev/smart-parking/docs/uml/11-deployment.puml))*

---

## 9. Software Construction Decisions

1. **Borrow the Algorithm, Own the Rule:** Ready-made vetted libraries compute primitives (`LevenshteinDistance` in Commons Text, `RealVector.cosine` and `Mean.evaluate` in Commons Math, RFC 4180 CSV in Commons CSV, QR matrix encoding in ZXing, password hashing in `BCryptPasswordEncoder`), while our domain classes enforce parking rules (`PlateMatcher` refusing 2+ fuzzy candidates, `VehicleMatcher` requiring both `minScore` and `minMargin`, `CsvFormulaSanitizer` neutralizing formula prefixes, `PlateVoter` escalating ties to the guard).
2. **Exact Integer Money (`long` Paisa):** `Money` forbids `double` arithmetic, detects overflow via `Math.addExact`/`Math.multiplyExact`, and verifies `paisa >= 0` in `checkRep()`.
3. **Time Injection (`Clock` & `ScenarioClock`):** All services inject `java.time.Clock` rather than calling `Instant.now()`. During replay, `ScenarioClock` binds monotonically to the replay thread so a 10-second video clip spanning `16:30` to `18:30` PKT computes the full `Rs 130` peak fee (`TC-39`).
4. **Defensive Zip & Contract Validation:** `vision_schema_v1.md` freezes `schema_version: 1`. `ResultsArchive` defeats zip-slip path escapes (`TC-33`), file-count floods (`> 5000`), and size bombs (`> 500 MB`), while `VisionImportService` verifies every SHA-256 checksum (`TC-34`) and JSONL line before atomic DB commit.
5. **Security & Error Hygiene:** Spring Security session cookies + `CookieCsrfTokenRepository` protect endpoints; `GlobalExceptionHandler` translates failures to RFC 9457 `ProblemDetail` (`400`, `401`, `403`, `404`, `409`, `503`) with zero stack traces (`TC-27`, `TC-28`, `TC-41`); STOMP `SUBSCRIBE` frames enforce role checks (`GUARD`/`ADMIN`).
6. **Traceable SC Concepts:** Every Software Construction concept carries an inline `// SC:<TAG> - <reason>` comment indexed automatically by `ConceptIndexer` into `docs/JAVA_CONCEPTS.md`.

---

## 10. Changes Since Phase 1

Per `IMPLEMENTATION_PLAN.md` §10, the following deliberate design changes were made between the Phase 1 Inception Proposal and Phase 2 Architecture & Design:

1. **Model Fine-Tuning Deferred:** Fine-tuning RF-DETR and PaddleOCR on custom datasets was deferred; the system uses **pretrained weights** behind replaceable Java/Python ports so tuned weights can be swapped in later without touching business logic.
2. **Pretrained Weights Used:** Vehicle/plate detection uses pretrained `RF-DETR` (`RFDETRSmall` COCO + `Porameht/thai-license-plate-rfdetr-nano` pinned commit) and `PaddleOCR` / `RapidOCR` + OpenVINO `vehicle-reid-0001`.
3. **Live Cameras Replaced by Recorded Clips & `SIMULATED` Mode:** Because physical gate/overhead CCTV hardware is unavailable, live RTSP streams are replaced by recorded clips (public AGH dataset, synthetic clips, and team clips) plus a deterministic `SIMULATED` mode so the entire application runs offline with zero cameras, zero GPU, and zero internet (map tiles excepted).
4. **`RF-DETR` Extended to Vehicles as Well as Plates:** `RF-DETR` runs vehicle detection first on gate and overhead frames because: (a) the pretrained plate detector is not intended for full uncropped scenes, so cropping the largest vehicle first improves plate reads; and (b) vehicle bounding boxes drive slot-polygon overlap (`coverage`) and appearance cropping.
5. **Vehicle Re-Identification Added for Wrong-Slot Correction:** Overhead cameras detect that a bay is occupied, not *which* car parked there. When multiple cars are waiting to park, Java resolves wrong-slot parking using 512-dim appearance vectors from OpenVINO `vehicle-reid-0001` (`VehicleMatcher.Cosine(0.70, 0.10)`), safely asking the guard whenever cars look alike (`TC-13`, `TC-38`).
6. **Google Colab Batch Import & Replay Instead of Live Python HTTP Dependency:** Rather than requiring Java to call a live Colab GPU server over ngrok/cloudflared (which violates Colab terms and risks mid-demo disconnection), Vision Lab packages `job_<id>.zip` for offline GPU processing in Colab and imports `results_<id>.zip` back into Java for synchronized `ReplayEngine` playback (while keeping optional local `HttpPlateRecognizer` + FastAPI behind the `PlateRecognizer` port).
7. **Auth & UI Refinements:** Authentication uses stateful Spring Security session cookies + CSRF instead of hand-written JWTs, and a pure-Java Thymeleaf shell (`/classic/**`) mirrors core workflows alongside the React SPA.

---

## 11. References

1. D. C. Shoup, *"Cruising for parking,"* Transport Policy, vol. 13, no. 6, pp. 479–486, 2006.
2. Spring Boot 4.1 System Requirements & Reference Documentation: `https://docs.spring.io/spring-boot/4.1/system-requirements.html`
3. Apache Commons Text (`LevenshteinDistance`): `https://commons.apache.org/proper/commons-text/`
4. Apache Commons Math (`RealVector`, `Mean`): `https://commons.apache.org/proper/commons-math/`
5. Apache Commons CSV: `https://commons.apache.org/proper/commons-csv/`
6. Roboflow `RF-DETR` (Apache-2.0): `https://github.com/roboflow/rf-detr`
7. PaddlePaddle `PaddleOCR` (Apache-2.0): `https://github.com/PaddlePaddle/PaddleOCR`
8. Pretrained Plate Detector (`Porameht/thai-license-plate-rfdetr-nano`): `https://huggingface.co/Porameht/thai-license-plate-rfdetr-nano`
9. OpenVINO `vehicle-reid-0001`: `https://docs.openvino.ai/2023.3/omz_models_model_vehicle_reid_0001.html`
10. AGH Parking Database: `https://qoe.agh.edu.pl/parking-database/`
11. Vehicle-Rear Dataset: `https://github.com/icarofua/vehicle-rear`
12. PKLot Dataset (CC BY 4.0): `https://universe.roboflow.com/moth-jc8nl/pklot-clwcd`
13. Google Colab FAQ: `https://research.google.com/colaboratory/faq.html`
