# Java Software Construction Concept Index

Generated automatically by `pk.edu.nust.mcs.parking.tools.ConceptIndexer` from `// SC:<TAG> - <reason>` comments in `backend/src/main/java`.

Regenerate from `backend/`:

```powershell
.\mvnw.cmd -q compile
java -cp target\classes pk.edu.nust.mcs.parking.tools.ConceptIndexer
```

**Required §6.2 tags covered:** 30 / 30 (**Total indexed occurrences:** 223)

## Concept Tag Summary (§6.2)

| Tag | Occurrences | Status |
|---|---:|---|
| `ASSERT` | 11 | COVERED |
| `PRECOND` | 25 | COVERED |
| `CHECKREP` | 5 | COVERED |
| `AF-RI` | 7 | COVERED |
| `REP-EXPOSURE` | 11 | COVERED |
| `IMMUTABLE` | 13 | COVERED |
| `CAST-WIDEN` | 5 | COVERED |
| `CAST-NARROW` | 4 | COVERED |
| `CAST-UP` | 5 | COVERED |
| `CAST-DOWN` | 5 | COVERED |
| `CAST-CHECKED` | 1 | COVERED |
| `BOXING` | 3 | COVERED |
| `PARSE` | 2 | COVERED |
| `REUSE` | 10 | COVERED |
| `GENERICS` | 3 | COVERED |
| `INHERIT` | 2 | COVERED |
| `POLY` | 9 | COVERED |
| `OVERLOAD` | 13 | COVERED |
| `SEALED` | 10 | COVERED |
| `ENUM` | 8 | COVERED |
| `EQUALS` | 3 | COVERED |
| `COMPARE` | 4 | COVERED |
| `EXC-CHECKED` | 2 | COVERED |
| `EXC-UNCHECKED` | 5 | COVERED |
| `TRY-RES` | 9 | COVERED |
| `OPTIONAL` | 5 | COVERED |
| `STREAMS` | 9 | COVERED |
| `CONCURRENCY` | 7 | COVERED |
| `ANNOTATION` | 2 | COVERED |
| `SPEC` | 25 | COVERED |

## Indexed Source Locations

| Tag | File | Line | Reason |
|---|---|---:|---|
| `AF-RI` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/HeatmapBuilder.java` | 47 | documents 7x24 matrix AF, RI, and deep-copy rep-exposure protection |
| `AF-RI` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 15 | defines AF, RI, and rep-exposure safety for TimeWindow |
| `AF-RI` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 10 | documents abstraction function, rep invariant, and rep-exposure safety |
| `AF-RI` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/OccupancyDebouncer.java` | 15 | documents debouncer AF, RI, and encapsulation of mutable per-slot trackers |
| `AF-RI` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNumber.java` | 14 | documents AF, RI, and rep-exposure safety for PlateNumber |
| `AF-RI` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/ParkingSession.java` | 19 | documents ParkingSession abstraction function and rep invariant |
| `AF-RI` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 13 | documents AF, RI, and defensive-copy encapsulation of RealVector |
| `ANNOTATION` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/ValidPlate.java` | 16 | custom runtime annotation inspected via reflection in ValidPlateValidator |
| `ANNOTATION` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/ValidPlateValidator.java` | 12 | inspects runtime @ValidPlate metadata via Java reflection |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/OccupancyForecaster.java` | 133 | weighted average of values in [0, 100] must stay in [0, 100] |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 48 | public constructor already checked bounds; failure implies internal error |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/EventLog.java` | 29 | postcondition: exactly one element was appended |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 24 | public factories already reject negatives, so failure indicates an internal bug |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/OccupancyDebouncer.java` | 67 | internal invariant verified after construction and every state update |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateMatcher.java` | 80 | verifies library contract: bounded LevenshteinDistance(1) yields -1, 0, or 1 |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/ParkingSession.java` | 168 | detects impossible/corrupted internal session invariants under -ea (TC-30) |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/TariffPolicy.java` | 49 | postcondition: billed hours always cover the entire stay |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/PlateVoter.java` | 76 | postcondition: average of numbers in [0, 1] stays non-negative |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 62 | verifies internal vector remains non-empty and non-zero |
| `ASSERT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 81 | postcondition allowing tiny IEEE-754 rounding tolerance |
| `BOXING` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateMatcher.java` | 78 | LevenshteinDistance.apply returns Integer, unboxed to int here |
| `BOXING` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/ParkingSession.java` | 246 | Long actualSlotId is unboxed to long after explicit null guard |
| `BOXING` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleMatcher.java` | 74 | Map.Entry Long key unboxes to primitive long here |
| `CAST-CHECKED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/EventLog.java` | 42 | Class.cast converts dynamically with zero unchecked warnings |
| `CAST-DOWN` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 139 | pattern instanceof avoids explicit cast and handles null safely |
| `CAST-DOWN` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 102 | pattern instanceof tests and casts safely in one step |
| `CAST-DOWN` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/ValidPlateValidator.java` | 83 | pattern instanceof distinguishes String and PlateNumber values safely |
| `CAST-DOWN` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 110 | safe pattern downcast: false for null or unrelated classes |
| `CAST-DOWN` | `backend/src/main/java/pk/edu/nust/mcs/parking/web/AuthController.java` | 76 | principal is created by JpaUserDetailsService as UserPrincipal |
| `CAST-NARROW` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/HeatmapBuilder.java` | 141 | deliberately rounds occupancy percentage to int for dashboard heatmap |
| `CAST-NARROW` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/OccupancyForecaster.java` | 144 | narrows rounded percentage to int for dashboard chart display |
| `CAST-NARROW` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/TariffPolicy.java` | 47 | Math.toIntExact throws on overflow rather than silently truncating |
| `CAST-NARROW` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/PageResult.java` | 41 | Math.toIntExact fails loudly on int overflow |
| `CAST-UP` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/RelocationResolver.java` | 27 | assigns Cosine record to VehicleMatcher strategy interface |
| `CAST-UP` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/SlotAllocator.java` | 24 | upcasts NearestSlotAllocator to SlotAllocator strategy interface |
| `CAST-UP` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/TariffPolicy.java` | 24 | returns HourlyTariff through the TariffPolicy supertype |
| `CAST-UP` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleMatcher.java` | 37 | returns Cosine record through VehicleMatcher interface |
| `CAST-UP` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/persistence/PersistenceMapper.java` | 96 | returns concrete strategy through sealed TariffPolicy interface |
| `CAST-WIDEN` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/HeatmapBuilder.java` | 139 | widen divisor to double/long so percentage arithmetic cannot truncate early |
| `CAST-WIDEN` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 48 | int is widened to long before multiplying so large rupee amounts cannot overflow |
| `CAST-WIDEN` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/PageResult.java` | 50 | widen page + 1 to long before multiplying by size to prevent overflow |
| `CAST-WIDEN` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 30 | each float widens to double implicitly without precision loss |
| `CAST-WIDEN` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/vision/ResultsArchive.java` | 68 | int byte count widened to long so cumulative archive size cannot overflow |
| `CHECKREP` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 46 | verifies internal interval invariant after construction |
| `CHECKREP` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 22 | every construction path verifies the rep invariant |
| `CHECKREP` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/OccupancyDebouncer.java` | 65 | ensures threshold >= 1 and every streak remains strictly below threshold |
| `CHECKREP` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/ParkingSession.java` | 166 | verifies internal state consistency after construction and every mutation |
| `CHECKREP` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 60 | a zero or non-finite vector has undefined cosine similarity |
| `COMPARE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 89 | total ordering consistent with equals |
| `COMPARE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/NearestSlotAllocator.java` | 63 | deterministic tie-breaking by distanceRank then slotId |
| `COMPARE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/PlateVoter.java` | 64 | sort highest total confidence first |
| `COMPARE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleMatcher.java` | 81 | highest score first, lowest sessionId breaks ties deterministically |
| `CONCURRENCY` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/BookingService.java` | 77 | slot row lock prevents concurrent overlapping bookings on the same slot |
| `CONCURRENCY` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/SlotService.java` | 130 | serialized by database PESSIMISTIC_WRITE lock to prevent double allocation (TC-10) |
| `CONCURRENCY` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/replay/ReplayEngine.java` | 414 | ReentrantLock + Condition coordinates pause/resume/stop cleanly per replay worker thread |
| `CONCURRENCY` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/replay/ScenarioClock.java` | 20 | lock-free AtomicReference coordinates reads from UI/polling threads with replay advances |
| `CONCURRENCY` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/EventLog.java` | 20 | monitor lock serializes concurrent appends and reads |
| `CONCURRENCY` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/OccupancyDebouncer.java` | 91 | synchronized access keeps per-slot streak and state transitions atomic |
| `CONCURRENCY` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/persistence/SlotRepository.java` | 33 | pessimistic write lock serializes concurrent slot allocation across requests |
| `ENUM` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/alert/AlertSeverity.java` | 6 | fixed severity levels for alerts |
| `ENUM` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/alert/AlertType.java` | 6 | alert categories with default severity policy |
| `ENUM` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/BookingStatus.java` | 6 | booking lifecycle state machine transitions |
| `ENUM` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateFormat.java` | 8 | each enum constant encapsulates its own compiled regex pattern |
| `ENUM` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/SessionStatus.java` | 6 | state transition rules are encapsulated directly with the enum constants |
| `ENUM` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/SlotStatus.java` | 6 | slot state enum carrying allocation eligibility rule |
| `ENUM` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/TariffType.java` | 6 | enumerates the three tariff policy variants in the database and API |
| `ENUM` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/user/Role.java` | 6 | fixed set of authorization roles with Spring Security authority mapping |
| `EQUALS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 136 | value equality for booking windows |
| `EQUALS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 99 | value equality consistent with hashCode and compareTo |
| `EQUALS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 107 | value equality delegating to ArrayRealVector |
| `EXC-CHECKED` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/port/PlateRecognizer.java` | 16 | checked exception forces callers to provide manual fallback |
| `EXC-CHECKED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/error/PlateRecognitionException.java` | 7 | checked exception forces callers to handle recognizer outage explicitly |
| `EXC-UNCHECKED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/error/DuplicateResourceException.java` | 6 | represents a domain conflict mapped to HTTP 409 |
| `EXC-UNCHECKED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/error/IllegalTransitionException.java` | 9 | illegal state transition indicates a rule violation or caller bug |
| `EXC-UNCHECKED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/error/LotFullException.java` | 6 | lot capacity exhaustion maps to HTTP 409 conflict |
| `EXC-UNCHECKED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/error/ResourceNotFoundException.java` | 6 | represents a missing resource mapped to HTTP 404 |
| `EXC-UNCHECKED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/error/SlotConflictException.java` | 6 | slot state or booking window conflict mapped to HTTP 409 |
| `GENERICS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/EventLog.java` | 11 | parameterized container class with bounded query method |
| `GENERICS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/EventLog.java` | 37 | bounded type parameter ensures T is a subtype of E |
| `GENERICS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/PageResult.java` | 11 | parameterized page wrapper reusable across domain and query projections |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/port/CapturedFrame.java` | 6 | defensive copies of byte[] keep CapturedFrame safe across threads and adapters |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/HeatmapBuilder.java` | 48 | callers cannot observe or mutate internal array state |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 16 | final class with private final Instant fields |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/ParkingEvent.java` | 61 | event record safe to share across threads and STOMP publishers |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 11 | final class, private final primitive field, arithmetic returns new instances |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNormalizer.java` | 36 | immutable value record returned by format-aware normalization |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNumber.java` | 15 | Java record with a single immutable String component |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/SlotCandidate.java` | 13 | record value object passed into slot allocation strategies |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/HourlyTariff.java` | 13 | record with immutable Money and Duration fields |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/PageResult.java` | 12 | record with defensively copied unmodifiable item list |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 35 | immutable ground-truth annotation record |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 14 | final class with private final copied vector and no mutators |
| `IMMUTABLE` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/security/UserPrincipal.java` | 13 | final fields and unmodifiable authority list safe across concurrent requests |
| `INHERIT` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/replay/ScenarioClock.java` | 15 | extends java.time.Clock to substitute simulated replay time polymorphically |
| `INHERIT` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/error/ParkingException.java` | 6 | root of the unchecked domain exception hierarchy |
| `OPTIONAL` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/OccupancyDebouncer.java` | 81 | empty result explicitly signals flicker/debounced no-op |
| `OPTIONAL` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/ParkingSession.java` | 278 | anonymous QR sessions have no plate |
| `OPTIONAL` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/SlotAllocator.java` | 17 | absence of an eligible slot is returned explicitly rather than null |
| `OPTIONAL` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/PlateVoter.java` | 45 | no clear winner is a normal domain outcome, neither null nor an exception |
| `OPTIONAL` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/persistence/UserRepository.java` | 11 | absence of a matching account is explicit |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/EntryService.java` | 134 | camera entry overload taking CapturedFrame and voting/gating OCR reads |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/EntryService.java` | 164 | manual entry overload accepting a pre-validated PlateNumber |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 57 | clock-injected factory enforces 7-day advance booking horizon |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 69 | explicit instant variant for deterministic boundary checks |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/OccupancyDebouncer.java` | 80 | single-slot convenience overload |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/OccupancyDebouncer.java` | 92 | slot-keyed overload used when tracking multiple lot slots |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNormalizer.java` | 44 | format-free overload performs uppercase + separator stripping only |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNormalizer.java` | 54 | format-aware overload adds conditional positional OCR repair |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNormalizer.java` | 68 | accepts an already-normalized PlateNumber (e.g., from PlateVoter) |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/SlotCandidate.java` | 45 | convenience constructor for slots without an upcoming booking |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 43 | Path convenience overload delegating to Reader parser |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 59 | Reader overload for unit tests and in-memory streams |
| `OVERLOAD` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 46 | accepts double[] vectors directly while defensively copying |
| `PARSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 110 | converts string millisecond offset to Long with contextual error on NumberFormatException |
| `PARSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 126 | parses UTC ISO-8601 timestamp handling DateTimeParseException cleanly |
| `POLY` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/NearestSlotAllocator.java` | 47 | concrete strategy override invoked via SlotAllocator |
| `POLY` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/FlatTariff.java` | 29 | flat-rate override invoked through TariffPolicy |
| `POLY` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/HourlyTariff.java` | 31 | dynamic dispatch through TariffPolicy interface |
| `POLY` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/PeakTariff.java` | 42 | peak-aware override invoked dynamically via TariffPolicy |
| `POLY` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleMatcher.java` | 66 | cosine implementation dispatched through VehicleMatcher |
| `POLY` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/inference/HttpPlateRecognizer.java` | 68 | HTTP adapter interchangeable with SimulatedPlateRecognizer behind PlateRecognizer port |
| `POLY` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/inference/ReplayPlateRecognizer.java` | 15 | interchangeable with SimulatedPlateRecognizer and HttpPlateRecognizer behind PlateRecognizer port |
| `POLY` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/inference/SimulatedPlateRecognizer.java` | 43 | simulated strategy selected via Spring configuration without changing EntryService/ExitService |
| `POLY` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/payment/SimulatedPaymentGateway.java` | 18 | interchangeable payment gateway adapter behind PaymentGateway port |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/auth/AuthService.java` | 37 | public registration input validated before persistence |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/CsvFormulaSanitizer.java` | 37 | reject null cell list |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/HeatmapBuilder.java` | 28 | reject negative slot counts or missing timestamps |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/OccupancyForecaster.java` | 41 | reject null timezone |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 31 | validate public window bounds at entry |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/EventLog.java` | 23 | reject null event entries |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 35 | public input may be invalid in production, so validate with exception |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 70 | negative multipliers are rejected at boundary |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/OccupancyDebouncer.java` | 56 | reject non-positive confirmation threshold |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/RelocationResolver.java` | 37 | guard null strategy dependency |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateFormat.java` | 27 | reject null argument cleanly |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateMatcher.java` | 55 | guard null arguments at domain boundary |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNormalizer.java` | 71 | guard null inputs from callers |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNumber.java` | 26 | rejects any string that is not already normalised |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/ValidPlateValidator.java` | 25 | reject null object |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/ParkingSession.java` | 87 | reject invalid caller inputs with IllegalArgumentException |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/NearestSlotAllocator.java` | 34 | guard clock and duration invariants |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/SlotCandidate.java` | 26 | validate candidate invariants at construction boundary |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/HourlyTariff.java` | 21 | reject null components or negative grace duration |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/TariffPolicy.java` | 35 | entry/exit come from external requests or clocks |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/PageResult.java` | 20 | guard invalid page bounds or null items list |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 45 | guard null file path |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/PlateVoter.java` | 26 | negated range test rejects NaN and Infinity as well as out-of-range numbers |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 24 | vector originates from imported JSONL or ONNX inference |
| `PRECOND` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleMatcher.java` | 56 | reject NaN or negative margin thresholds |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/port/CapturedFrame.java` | 19 | clone image bytes on construction so caller mutations do not leak in |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/HeatmapBuilder.java` | 56 | defensive deep copy prevents caller mutations to internal 2D array |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/HeatmapBuilder.java` | 81 | returns a fresh deep copy so callers cannot alter internal state |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/OccupancyForecaster.java` | 71 | copy prevents callers mutating forecast output list |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/EventLog.java` | 53 | List.copyOf prevents callers mutating the internal backing list |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/RelocationResolver.java` | 82 | immutable copy shields internal candidate ID list |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateMatcher.java` | 34 | copy prevents later mutations to caller's list from leaking in |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/PageResult.java` | 27 | copy isolates internal slice from external list mutations |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 33 | ArrayRealVector owns its own copy so mutating caller's array has no effect |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 51 | copy=true isolates internal ArrayRealVector storage from caller array |
| `REP-EXPOSURE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 98 | toArray allocates a fresh copy |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/ReportService.java` | 78 | Apache Commons CSV handles RFC 4180 quoting; CsvFormulaSanitizer prevents formula injection |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/auth/AuthService.java` | 53 | Spring Security BCryptPasswordEncoder handles salting and hashing |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/OccupancyForecaster.java` | 131 | Commons Math Mean.evaluate computes weighted arithmetic mean |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/OccupancyForecaster.java` | 165 | Commons Math Mean computes arithmetic mean of absolute errors |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateMatcher.java` | 13 | tested library algorithm; threshold 1 returns -1 when strings are further apart |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 66 | Apache Commons CSV handles RFC-4180 quoting and header lookup |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/PlateVoter.java` | 51 | JDK groupingBy + summarizingDouble aggregates sum, count, and mean in one pass |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 79 | Apache Commons Math RealVector.cosine performs dot-product and norm division |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/qr/QrTicketGenerator.java` | 37 | ZXing QRCodeWriter encodes the ticket payload without custom matrix code |
| `REUSE` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/security/SecurityConfig.java` | 40 | standard BCrypt hashing with built-in salt |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/ExitService.java` | 254 | exhaustive handling of PlateMatcher.Result outcomes |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/SlotService.java` | 285 | exhaustive handling over RelocationResolver.Resolution sealed subtypes |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/ParkingEvent.java` | 14 | sealed event hierarchy guarantees exhaustive handling across all domain event types |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/ParkingEvent.java` | 40 | exhaustive pattern-matching switch across all permitted ParkingEvent records |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/RelocationResolver.java` | 58 | caller must handle every wrong-slot resolution branch |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/RelocationResolver.java` | 138 | exhaustive pattern switch over VehicleMatcher.Decision |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateMatcher.java` | 20 | callers must handle all three matching outcomes exhaustively |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/TariffPolicy.java` | 10 | only these three tariff policies can exist, enabling exhaustive switches |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/TariffPolicy.java` | 75 | exhaustive pattern-matching switch over permitted TariffPolicy subtypes |
| `SEALED` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleMatcher.java` | 14 | callers must handle both automatic Match and AskGuard fallback |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/alert/AlertType.java` | 25 | explicit alert severity mapping contract |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/CsvFormulaSanitizer.java` | 19 | CSV formula-injection neutralization contract (TC-26) |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/HeatmapBuilder.java` | 110 | explicit heatmap calculation contract (TC-25) |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/OccupancyForecaster.java` | 86 | explicit 8-week weighted weekday-hour forecasting rule |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/BookingStatus.java` | 18 | explicit transition rule contract for reservations |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/booking/TimeWindow.java` | 113 | half-open interval overlap contract (TC-14 / TC-15) |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/event/EventLog.java` | 21 | thread-safe append contract |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/money/Money.java` | 33 | explicit requires/effects contract on public factory |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/RelocationResolver.java` | 100 | deterministic wrong-slot resolution rule |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateFormat.java` | 25 | contract for regional plate format acceptance |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateMatcher.java` | 53 | business rule: never guess among 2+ fuzzy exit candidates |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNormalizer.java` | 69 | preserves valid plates untouched; repairs only format-invalid reads |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateNumber.java` | 36 | explicit factory contract for raw user or OCR plate text |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/ValidPlateValidator.java` | 23 | explicit reflection validation contract |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/ParkingSession.java` | 78 | explicit public factory contract for opening a parking session |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/ParkingSession.java` | 128 | explicit reconstitution factory preserving private constructor invariants |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/session/SessionStatus.java` | 18 | state machine transition contract |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/SlotCandidate.java` | 55 | eligibility rule combining slot status and 2-hour booking guard window |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/SlotStatus.java` | 17 | allocation eligibility rule lives on the status enum |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/tariff/TariffPolicy.java` | 17 | behavioral contract implemented polymorphically by each tariff strategy |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/PageResult.java` | 35 | explicit total-pages calculation contract |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 60 | explicit CSV parsing contract with line-numbered error diagnostics |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/PlateVoter.java` | 46 | explicit multi-frame plate voting contract (ties go to guard) |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleFingerprint.java` | 71 | explicit similarity contract across matching model dimensions |
| `SPEC` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleMatcher.java` | 30 | explicit re-ID matching contract |
| `STREAMS` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/AlertService.java` | 124 | filter alerts by optional query criteria and map to DTO views |
| `STREAMS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/CsvFormulaSanitizer.java` | 35 | applies formula sanitization uniformly across an entire CSV row |
| `STREAMS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/analytics/OccupancyForecaster.java` | 95 | filter matching weekday-hour samples within 8-week window and average per week |
| `STREAMS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/occupancy/RelocationResolver.java` | 124 | collect candidate session IDs for guard fallback display |
| `STREAMS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/plate/PlateMatcher.java` | 62 | declarative distinct filter over open session plates |
| `STREAMS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/slot/NearestSlotAllocator.java` | 54 | filter eligible candidates and pick minimum distanceRank |
| `STREAMS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/PageResult.java` | 58 | transforms page elements declaratively |
| `STREAMS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/PlateVoter.java` | 61 | rank distinct candidate plates by summed confidence |
| `STREAMS` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/vision/VehicleMatcher.java` | 72 | score and rank candidates deterministically |
| `TRY-RES` | `backend/src/main/java/pk/edu/nust/mcs/parking/application/ReportService.java` | 79 | ensures CSVPrinter and writer flush and close cleanly |
| `TRY-RES` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 49 | ensures file reader always closes even when parsing fails |
| `TRY-RES` | `backend/src/main/java/pk/edu/nust/mcs/parking/domain/util/TruthCsvReader.java` | 67 | parser closes cleanly on both normal completion and parse errors |
| `TRY-RES` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/inference/HttpPlateRecognizer.java` | 126 | ensures ByteArrayOutputStream closes deterministically even on unexpected errors |
| `TRY-RES` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/vision/JobPackager.java` | 49 | ensures ZipOutputStream finishes central directory cleanly |
| `TRY-RES` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/vision/JsonLinesReader.java` | 31 | BufferedReader closes deterministically on malformed JSON lines |
| `TRY-RES` | `backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/vision/ResultsArchive.java` | 46 | guarantees ZipInputStream closes even when an unsafe entry aborts extraction |
| `TRY-RES` | `backend/src/main/java/pk/edu/nust/mcs/parking/tools/ConceptIndexer.java` | 122 | ensures directory walk stream closes deterministically |
| `TRY-RES` | `backend/src/main/java/pk/edu/nust/mcs/parking/web/MediaController.java` | 76 | closes media InputStream cleanly after reading bounded range chunk |
