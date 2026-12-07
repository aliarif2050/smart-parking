# API Contract — Smart City Online Parking and Management System

**Status:** Frozen for Milestone M1  
**Base URL:** `http://localhost:8080` (during Vite dev, `/api`, `/ws`, and `/media` proxy to port `8080`)  
**Source Alignment:** [`SecurityConfig.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/security/SecurityConfig.java), [`AuthController.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/web/AuthController.java), [`GlobalExceptionHandler.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/web/GlobalExceptionHandler.java), [`ClassicJavaUiController.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/web/ClassicJavaUiController.java), `IMPLEMENTATION_PLAN.md` (§5, §7, §8)

---

## 1. Global Protocol Conventions

### 1.1 Authentication, Sessions, and CSRF

- **Session Cookie:** Stateful Spring Security `HttpSession` (`JSESSIONID`, `HttpOnly`, `SameSite=Lax`). No hand-rolled JWTs.
- **CSRF Protection:** `CookieCsrfTokenRepository.withHttpOnlyFalse()` + `SpaCsrfTokenRequestHandler`.
  - Browser / React SPA: call `GET /api/auth/csrf` (or read the `XSRF-TOKEN` cookie) and send its value in header `X-XSRF-TOKEN` on every state-changing request (`POST`, `PUT`, `PATCH`, `DELETE`).
  - Thymeleaf `/classic/**` HTML forms: include hidden `_csrf` parameter.
- **Roles (`Role`):** `DRIVER`, `GUARD`, `ADMIN` (mapped to `ROLE_DRIVER`, `ROLE_GUARD`, `ROLE_ADMIN`).

### 1.2 Data Types & Units

- **Money:** Always integer `long` in **paisa** (`5000` = `Rs 50.00`). Never `double` or floating-point currency.
- **Timestamps:** Always UTC ISO-8601 strings (`Instant`, e.g., `"2026-11-15T11:30:00Z"`). Peak-hour and heatmap calculations evaluate local wall time in `Asia/Karachi` (`UTC+05:00`).
- **Time-of-day (`tariff.peakStart`, `tariff.peakEnd`):** `HH:mm:ss` local time in `Asia/Karachi` (e.g., `"17:00:00"`).
- **Plates:** Normalized uppercase alphanumeric (`[A-Z0-9]{2,10}`) via `PlateNumber.of(...)`; raw OCR / user input may include hyphens or spaces (`"abc-123"`).
- **Gate ID (`{gateId}`):** Gate identifier string resolving to a parking lot gate. Numeric lot ID strings (`"1"`, `"2"`, `"3"`) resolve to that lot's primary entrance/exit gate (matching `/api/gates/1/entry/manual`).
- **Slot Label:** `<SECTION_CODE>-<2_DIGIT_NUMBER>` (e.g., `"S1-07"`, `"L2-10"`).

### 1.3 Status Enums

- **SlotStatus:** `FREE`, `RESERVED`, `OCCUPIED`, `OUT_OF_SERVICE`
- **SessionStatus:** `ACTIVE`, `AWAITING_PAYMENT`, `CLOSED`, `CANCELLED`
- **BookingStatus:** `CONFIRMED`, `CHECKED_IN`, `COMPLETED`, `CANCELLED`, `EXPIRED`
- **TariffType:** `HOURLY`, `FLAT`, `PEAK`
- **PlateFormat:** `PAKISTAN`, `BRAZIL`, `POLAND`, `ANY`
- **AlertType:** `LOT_FULL`, `OVERSTAY`, `FLAGGED_PLATE`, `MISREAD_PLATE`, `WRONG_SLOT`, `UNKNOWN_VEHICLE`
- **AlertSeverity:** `LOW`, `MEDIUM`, `HIGH`
- **VisionJobStatus:** `DRAFT`, `EXPORTED`, `READY`, `FAILED`
- **ReplayState:** `IDLE`, `RUNNING`, `PAUSED`, `COMPLETED`, `STOPPED`

---

## 2. Error Contract (RFC 9457 `ProblemDetail`)

All REST and `/media/**` errors return `Content-Type: application/problem+json` via [`GlobalExceptionHandler`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/web/GlobalExceptionHandler.java). Stack traces (`trace`), exception class names, and internal messages are **never** leaked (`server.error.include-stacktrace=never`).

| HTTP Status | `type` URN | `title` | Trigger & Extra Fields |
|---|---|---|---|
| `400 Bad Request` | `urn:smart-parking:problem:validation` | `Invalid Input` | Jakarta `@Valid` failure. Includes `"detail": "Validation failed"` and `"errors": { "<field>": "<message>" }`. |
| `400 Bad Request` | `urn:smart-parking:problem:bad-request` | `Bad Request` | `IllegalArgumentException` (invalid window, exit before entry, malformed polygon, corrupt import). |
| `401 Unauthorized` | `urn:smart-parking:problem:unauthorized` | `Unauthorized` | Missing session or bad credentials. Always returns `"detail": "Invalid email or password"` (prevents account enumeration, `TC-28`). |
| `403 Forbidden` | `urn:smart-parking:problem:forbidden` | `Forbidden` | Authenticated user lacks required role or resource ownership (`TC-18`, `TC-27`, `TC-41`). `"detail": "Access denied"`. |
| `404 Not Found` | `urn:smart-parking:problem:not-found` | `Not Found` | `ResourceNotFoundException` (missing lot, slot, booking, session, receipt, job, media file). |
| `409 Conflict` | `urn:smart-parking:problem:conflict` | `Conflict` | `DuplicateResourceException`, overlapping booking (`TC-15`), duplicate active session (`TC-04`), lot full (`TC-10`), `IllegalTransitionException` (`TC-29`), job/checksum conflict. |
| `503 Service Unavailable` | `urn:smart-parking:problem:service-unavailable` | `Service Unavailable` | `PlateRecognitionException` when HTTP plate recognizer is unreachable or times out (`TC-08`). |
| `500 Internal Server Error` | `urn:smart-parking:problem:internal` | `Internal Server Error` | Unexpected failure fallback. Generic detail `"An unexpected internal error occurred"`. |

Example `400` validation response:
```json
{
  "type": "urn:smart-parking:problem:validation",
  "title": "Invalid Input",
  "status": 400,
  "detail": "Validation failed",
  "instance": "/api/auth/register",
  "errors": {
    "email": "Email must be valid",
    "password": "Password must be between 8 and 100 characters"
  }
}
```

---

## 3. Endpoint Authorization Matrix Summary

Exact matcher alignment with [`SecurityConfig.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/security/SecurityConfig.java):

| Path Pattern | Allowed Roles |
|---|---|
| `/`, `/index.html`, `/assets/**`, `/favicon.ico`, `/error`, `/api/health` | Public (`permitAll`) |
| `/api/auth/register`, `/api/auth/login`, `/api/auth/logout`, `/api/auth/csrf` | Public (`permitAll`) |
| `GET /api/lots`, `GET /api/lots/{id}/availability` | Public (`permitAll`) |
| `/api/auth/me` | Any authenticated user |
| `/api/admin/**`, `/api/vision/**`, `/api/replay-runs/**`, `/api/demo/**` | `ADMIN` |
| `/api/gates/**`, `/api/sessions/{id}/relocate` | `GUARD` |
| `/api/lots/{id}/slots`, `/api/slots/{id}/observations`, `/api/alerts/**`, `/api/events/{id}/explanation`, `/media/**` | `GUARD`, `ADMIN` |
| `/api/bookings/**`, `/api/sessions/mine` | `DRIVER` |
| `/api/sessions/{id}/payments`, `/api/receipts/**` | `DRIVER` (owner only), `GUARD` |
| `/classic/login`, `/classic/logout` | Public (`permitAll`) |
| `/classic/**` | Any authenticated user |

---

## 4. REST API Endpoints

### 4.1 System & Authentication (Implemented in M0)

#### `GET /api/health`
- **Role:** Public
- **Response `200 OK` (`HealthResponse`):**
```json
{
  "status": "UP",
  "assertionsEnabled": true,
  "visionMode": "simulated",
  "activeProfiles": ["demo"]
}
```

#### `GET /api/auth/csrf`
- **Role:** Public
- **Response `200 OK`:** Empty body; materializes `XSRF-TOKEN` cookie for SPA clients.

#### `POST /api/auth/register`
- **Role:** Public (requires CSRF)
- **Request (`RegisterRequest`):**
```json
{
  "fullName": "Test Driver",
  "email": "test.driver@nust.edu.pk",
  "password": "Password123!"
}
```
  - Constraints: `fullName` non-blank (<= 120), `email` valid & non-blank (<= 190), `password` 8..100 chars. Always creates `DRIVER` role.
- **Response `201 Created` (`UserResponse`):**
```json
{
  "id": 4,
  "fullName": "Test Driver",
  "email": "test.driver@nust.edu.pk",
  "role": "DRIVER"
}
```
- **Errors:** `400` validation, `409` duplicate email.

#### `POST /api/auth/login`
- **Role:** Public (requires CSRF)
- **Request (`LoginRequest`):**
```json
{
  "email": "driver@smartparking.local",
  "password": "Driver123!"
}
```
- **Response `200 OK` (`UserResponse`):** Sets `JSESSIONID` cookie and returns `{id, fullName, email, role}`.
- **Errors:** `400` validation, `401` (`"Invalid email or password"`).

#### `POST /api/auth/logout`
- **Role:** Public / Any (requires CSRF)
- **Response `204 No Content`:** Invalidates session and clears security context.

#### `GET /api/auth/me`
- **Role:** Authenticated (`DRIVER`, `GUARD`, `ADMIN`)
- **Response `200 OK` (`UserResponse`):** Returns current user `{id, fullName, email, role}`.
- **Errors:** `401` when not authenticated.

---

### 4.2 Public City-Wide Availability (F3)

#### `GET /api/lots`
- **Role:** Public
- **Response `200 OK`:** Array of active parking lots with aggregate live counts and tariff summary (no plates or PII):
```json
[
  {
    "id": 1,
    "name": "Saddar",
    "address": "Bank Road, Saddar, Rawalpindi",
    "latitude": 33.5973,
    "longitude": 73.0515,
    "plateFormat": "PAKISTAN",
    "active": true,
    "totalSlots": 40,
    "freeSlots": 28,
    "reservedSlots": 4,
    "occupiedSlots": 8,
    "outOfServiceSlots": 0,
    "tariff": {
      "id": 1,
      "type": "PEAK",
      "ratePaisa": 5000,
      "peakRatePaisa": 8000,
      "peakStart": "17:00:00",
      "peakEnd": "21:00:00",
      "graceMinutes": 10
    }
  }
]
```

#### `GET /api/lots/{id}/availability`
- **Role:** Public
- **Query Params (optional):** `startAt` (UTC ISO-8601), `endAt` (UTC ISO-8601). When both are supplied, `bookable` reflects whether the slot is `status != OUT_OF_SERVICE` and has no overlapping `[startAt, endAt)` booking.
- **Response `200 OK`:**
```json
{
  "lotId": 1,
  "name": "Saddar",
  "plateFormat": "PAKISTAN",
  "totalSlots": 40,
  "freeSlots": 28,
  "slots": [
    {
      "slotId": 1,
      "sectionCode": "S1",
      "number": 1,
      "label": "S1-01",
      "distanceRank": 1,
      "status": "FREE",
      "bookable": true
    }
  ]
}
```
- **Errors:** `400` invalid time window, `404` lot not found.

---

### 4.3 Gate Entry & Exit (F1)

#### `POST /api/gates/{gateId}/entry`
- **Role:** `GUARD`
- **Request:** `multipart/form-data`
  - `image`: optional image file (`<= 5 MB`; required in `http` mode, optional in `simulated` mode)
  - `simulatedPlate`: optional string (test/demo override in `simulated` mode)
  - `simulatedConfidence`: optional double in `[0.0, 1.0]`
- **Behavior:** Invokes `PlateRecognizer` -> `PlateVoter` -> `PlateNormalizer`. If `confidence >= 0.80` and `PlateFormat` accepts the plate, opens `ACTIVE` session (or checks in matching `CONFIRMED` booking), assigns nearest eligible slot, checks `flagged_plate`, publishes WebSocket updates. If `confidence < 0.80` or format invalid, creates `MISREAD_PLATE` alert and returns `MANUAL_REQUIRED` without opening a session (`TC-02`).
- **Response `200 OK`:**
```json
{
  "outcome": "ACCEPTED",
  "rawText": "abc-123",
  "normalisedPlate": "ABC123",
  "confidence": 0.95,
  "flagged": false,
  "alertId": null,
  "eventId": 41,
  "session": {
    "id": 101,
    "lotId": 1,
    "plate": "ABC123",
    "ticketCode": "TKT-7F3C2A-0101",
    "assignedSlotId": 1,
    "assignedSlotLabel": "S1-01",
    "bookingId": null,
    "entryAt": "2026-11-15T11:30:00Z",
    "status": "ACTIVE",
    "source": "SIMULATED"
  }
}
```
  When low confidence (`MANUAL_REQUIRED`):
```json
{
  "outcome": "MANUAL_REQUIRED",
  "rawText": "A8?-12",
  "normalisedPlate": null,
  "confidence": 0.79,
  "flagged": false,
  "alertId": 12,
  "eventId": 42,
  "session": null
}
```
- **Errors:** `403`, `404` gate/lot not found, `409` duplicate active session (`TC-04`) or lot full (`TC-10`), `503` recognizer unavailable (`TC-08`).

#### `POST /api/gates/{gateId}/entry/manual`
- **Role:** `GUARD`
- **Request JSON:**
```json
{
  "plate": "ABC-123",
  "issueTicket": false
}
```
  - Rules: either `plate` is non-blank (normalized & validated against lot `PlateFormat`) or `issueTicket: true` with `plate: null` (anonymous QR ticket entry).
- **Response `201 Created`:**
```json
{
  "id": 102,
  "lotId": 1,
  "plate": "ABC123",
  "ticketCode": "TKT-9A12B3-0102",
  "assignedSlotId": 2,
  "assignedSlotLabel": "S1-02",
  "bookingId": null,
  "entryAt": "2026-11-15T11:32:00Z",
  "status": "ACTIVE",
  "source": "MANUAL",
  "eventId": 43
}
```
- **Errors:** `400` invalid plate or missing both `plate` and `issueTicket`, `403`, `404`, `409` duplicate session or lot full.

#### `POST /api/gates/{gateId}/exit`
- **Role:** `GUARD`
- **Request:** `multipart/form-data` (`image` optional in `simulated` mode, `simulatedPlate`, `simulatedConfidence`).
- **Behavior:** Runs `PlateRecognizer` -> `PlateNormalizer` -> `PlateMatcher` across open `ACTIVE` sessions in that lot.
  - Exact match or unique edit-distance-1 match (`TC-05`): computes fee via `TariffPolicy`, moves session to `AWAITING_PAYMENT` (or `CLOSED` immediately if `feePaisa == 0`).
  - `>= 2` candidates at distance 1 (`TC-06`): returns `outcome: "AMBIGUOUS"` with `candidates` list and never guesses.
  - Confidence `< 0.80`: returns `outcome: "MANUAL_REQUIRED"` and raises `MISREAD_PLATE`.
- **Response `200 OK`:**
```json
{
  "outcome": "AWAITING_PAYMENT",
  "matchType": "FUZZY",
  "rawText": "ABC-128",
  "normalisedPlate": "ABC128",
  "confidence": 0.91,
  "eventId": 44,
  "session": {
    "id": 101,
    "plate": "ABC123",
    "ticketCode": "TKT-7F3C2A-0101",
    "entryAt": "2026-11-15T11:30:00Z",
    "exitAt": "2026-11-15T13:30:00Z",
    "durationMinutes": 120,
    "tariffType": "PEAK",
    "feePaisa": 13000,
    "status": "AWAITING_PAYMENT",
    "barrierOpen": false
  },
  "candidates": []
}
```
  When `AMBIGUOUS`:
```json
{
  "outcome": "AMBIGUOUS",
  "matchType": null,
  "rawText": "ABC-128",
  "normalisedPlate": "ABC128",
  "confidence": 0.90,
  "eventId": 45,
  "session": null,
  "candidates": [
    {"sessionId": 101, "plate": "ABC123", "assignedSlotLabel": "S1-01", "entryAt": "2026-11-15T10:00:00Z"},
    {"sessionId": 105, "plate": "ABC127", "assignedSlotLabel": "S1-04", "entryAt": "2026-11-15T10:15:00Z"}
  ]
}
```
- **Errors:** `403`, `404` lot not found or no matching open session, `503` recognizer unavailable.

#### `POST /api/gates/{gateId}/exit/manual`
- **Role:** `GUARD`
- **Request JSON:**
```json
{
  "plate": "ABC123",
  "ticketCode": null,
  "sessionId": null
}
```
  - Rules: Supply at least one of `sessionId` (for disambiguating `AMBIGUOUS`), `ticketCode` (`TC-07`), or `plate`.
- **Response `200 OK`:**
```json
{
  "sessionId": 101,
  "plate": "ABC123",
  "ticketCode": "TKT-7F3C2A-0101",
  "entryAt": "2026-11-15T11:30:00Z",
  "exitAt": "2026-11-15T13:30:00Z",
  "durationMinutes": 120,
  "tariffType": "PEAK",
  "feePaisa": 13000,
  "status": "AWAITING_PAYMENT",
  "barrierOpen": false,
  "eventId": 46
}
```
  (If stay is within grace period, `feePaisa: 0`, `status: "CLOSED"`, `barrierOpen: true`.)
- **Errors:** `400`, `403`, `404` session not found, `409` session already `CLOSED`/`CANCELLED` or ambiguous plate match.

---

### 4.4 Live Slot Tracking & Wrong-Slot Correction (F2)

#### `GET /api/lots/{id}/slots`
- **Role:** `GUARD`, `ADMIN`
- **Response `200 OK`:**
```json
{
  "lotId": 1,
  "lotName": "Saddar",
  "totalSlots": 40,
  "freeCount": 28,
  "reservedCount": 4,
  "occupiedCount": 8,
  "outOfServiceCount": 0,
  "sections": [
    {
      "id": 1,
      "code": "S1",
      "slots": [
        {
          "id": 7,
          "sectionCode": "S1",
          "number": 7,
          "label": "S1-07",
          "distanceRank": 7,
          "status": "RESERVED",
          "version": 3,
          "activeSession": {
            "id": 101,
            "plate": "ABC123",
            "ticketCode": "TKT-7F3C2A-0101",
            "status": "ACTIVE",
            "assignedSlotId": 7,
            "actualSlotId": null,
            "entryAt": "2026-11-15T11:30:00Z",
            "parkedAt": null,
            "source": "SIMULATED"
          }
        }
      ]
    }
  ]
}
```

#### `POST /api/slots/{id}/observations`
- **Role:** `GUARD`, `ADMIN`
- **Request JSON:**
```json
{
  "occupied": true,
  "coverage": 0.88,
  "observedAt": "2026-11-15T11:31:20Z",
  "embedding": null,
  "source": "SIMULATED"
}
```
  - `embedding`: optional array of floats (e.g., 512 dims) for `VehicleMatcher` wrong-slot resolution.
- **Response `200 OK`:**
```json
{
  "slotId": 2,
  "label": "S1-02",
  "rawOccupied": true,
  "debouncedStatus": "OCCUPIED",
  "stateChanged": true,
  "resolution": "REMAPPED_WRONG_SLOT",
  "sessionId": 101,
  "alertId": 15,
  "eventId": 47
}
```
  - `resolution` enum: `"NONE"`, `"CONFIRMED_ASSIGNED"`, `"REMAPPED_WRONG_SLOT"`, `"GUARD_DECISION_REQUIRED"`, `"UNKNOWN_VEHICLE"`, `"VACATED"`.
- **Errors:** `400` invalid coverage (`<0` or `>1`) or malformed vector, `403`, `404` slot not found.

#### `POST /api/sessions/{id}/relocate`
- **Role:** `GUARD`
- **Request JSON:**
```json
{
  "actualSlotId": 2,
  "reason": "Guard confirmed white sedan in S1-02"
}
```
- **Response `200 OK`:**
```json
{
  "sessionId": 101,
  "plate": "ABC123",
  "previousAssignedSlotId": 7,
  "actualSlotId": 2,
  "actualSlotLabel": "S1-02",
  "parkedAt": "2026-11-15T11:32:00Z",
  "status": "ACTIVE",
  "eventId": 48
}
```
- **Errors:** `400`, `403`, `404` session or slot not found, `409` session not `ACTIVE`, target slot in wrong lot or `OUT_OF_SERVICE`.

---

### 4.5 Advance Bookings (F3)

#### `POST /api/bookings`
- **Role:** `DRIVER`
- **Request JSON:**
```json
{
  "slotId": 7,
  "plate": "ABC-123",
  "startAt": "2026-11-16T05:00:00Z",
  "endAt": "2026-11-16T06:00:00Z"
}
```
  - Constraints: `startAt < endAt`, duration `<= 12 hours`, `startAt >= now`, `startAt <= now + 7 days`, `plate` accepted by slot's lot `PlateFormat`. Overlap check uses half-open `[startAt, endAt)` under `PESSIMISTIC_WRITE` slot lock (`TC-14`, `TC-15`).
- **Response `201 Created`:**
```json
{
  "id": 21,
  "userId": 1,
  "lotId": 1,
  "lotName": "Saddar",
  "slotId": 7,
  "slotLabel": "S1-07",
  "plate": "ABC123",
  "startAt": "2026-11-16T05:00:00Z",
  "endAt": "2026-11-16T06:00:00Z",
  "status": "CONFIRMED",
  "createdAt": "2026-11-15T12:00:00Z"
}
```
- **Errors:** `400`, `403`, `404` slot not found, `409` slot overlap or `OUT_OF_SERVICE`.

#### `GET /api/bookings/mine`
- **Role:** `DRIVER`
- **Response `200 OK`:** Array of driver's bookings ordered by `startAt` descending (same shape as `POST /api/bookings`).

#### `DELETE /api/bookings/{id}`
- **Role:** `DRIVER` (owner only)
- **Response `204 No Content`:** Transitions `CONFIRMED -> CANCELLED`.
- **Errors:** `403` attempting to cancel another driver's booking (`TC-18`), `404` booking not found, `409` booking not in `CONFIRMED` state.

---

### 4.6 Driver Sessions, Payments & Receipts (F4)

#### `GET /api/sessions/mine`
- **Role:** `DRIVER`
- **Response `200 OK`:** Array of sessions linked to the authenticated driver's bookings or registered vehicles:
```json
[
  {
    "id": 101,
    "lotId": 1,
    "lotName": "Saddar",
    "plate": "ABC123",
    "ticketCode": "TKT-7F3C2A-0101",
    "assignedSlotLabel": "S1-07",
    "actualSlotLabel": "S1-02",
    "entryAt": "2026-11-15T11:30:00Z",
    "parkedAt": "2026-11-15T11:31:20Z",
    "exitAt": "2026-11-15T13:30:00Z",
    "status": "CLOSED",
    "feePaisa": 13000,
    "tariffType": "PEAK",
    "receiptNo": "RCP-20261115-000101"
  }
]
```

#### `POST /api/sessions/{id}/payments`
- **Role:** `DRIVER` (session owner) or `GUARD`
- **Request JSON:** (Note: **no card number field exists anywhere** per §5.)
```json
{
  "method": "CARD_SIM",
  "outcome": "APPROVE",
  "idempotencyKey": "550e8400-e29b-41d4-a716-446655440000"
}
```
  - `method`: `"CARD_SIM" | "WALLET_SIM" | "CASH_GUARD"`
  - `outcome`: optional simulated gateway decision (`"APPROVE" | "DECLINE" | "TIMEOUT"`, defaults to `"APPROVE"`).
  - `idempotencyKey`: non-blank string (<= 120 chars). Repeating an already-`SUCCEEDED` key returns the existing payment & receipt without double-charging (`TC-22`).
- **Response `200 OK`:**
  - When approved (or idempotent replay of `SUCCEEDED`):
```json
{
  "paymentId": 55,
  "sessionId": 101,
  "amountPaisa": 13000,
  "method": "CARD_SIM",
  "status": "SUCCEEDED",
  "gatewayRef": "SIM-GW-8F12A4",
  "idempotencyKey": "550e8400-e29b-41d4-a716-446655440000",
  "paidAt": "2026-11-15T13:30:10Z",
  "sessionStatus": "CLOSED",
  "barrierOpen": true,
  "receiptNo": "RCP-20261115-000101",
  "message": "Payment approved"
}
```
  - When declined or gateway timeout (`TC-21`):
```json
{
  "paymentId": 56,
  "sessionId": 101,
  "amountPaisa": 13000,
  "method": "CARD_SIM",
  "status": "DECLINED",
  "gatewayRef": "SIM-GW-DECLINED",
  "idempotencyKey": "660e8400-e29b-41d4-a716-446655440001",
  "paidAt": null,
  "sessionStatus": "AWAITING_PAYMENT",
  "barrierOpen": false,
  "receiptNo": null,
  "message": "Payment declined by simulated gateway; retry with a new attempt"
}
```
- **Errors:** `400` invalid input, `403` driver does not own session, `404` session not found, `409` session is not `AWAITING_PAYMENT` (for a new key) or `idempotencyKey` conflict with different session.

#### `GET /api/receipts/{no}`
- **Role:** `DRIVER` (session owner) or `GUARD`
- **Response `200 OK`:**
```json
{
  "receiptNo": "RCP-20261115-000101",
  "issuedAt": "2026-11-15T13:30:10Z",
  "paymentId": 55,
  "sessionId": 101,
  "plate": "ABC123",
  "ticketCode": "TKT-7F3C2A-0101",
  "lotName": "Saddar",
  "slotLabel": "S1-02",
  "entryAt": "2026-11-15T11:30:00Z",
  "exitAt": "2026-11-15T13:30:00Z",
  "durationMinutes": 120,
  "tariffType": "PEAK",
  "amountPaisa": 13000,
  "method": "CARD_SIM",
  "gatewayRef": "SIM-GW-8F12A4"
}
```
- **Errors:** `403` non-owner driver, `404` receipt not found.

---

### 4.7 Alerts, Explanations & Media (F5, Explainability)

#### `GET /api/alerts`
- **Role:** `GUARD`, `ADMIN`
- **Query Params (optional):** `lotId`, `acknowledged` (`true|false`), `type` (`AlertType`).
- **Response `200 OK`:**
```json
[
  {
    "id": 15,
    "lotId": 1,
    "lotName": "Saddar",
    "type": "WRONG_SLOT",
    "severity": "MEDIUM",
    "message": "ABC123 parked in S1-02 instead of S1-07 (re-ID cosine 0.95); session remapped.",
    "sessionId": 101,
    "createdAt": "2026-11-15T11:31:20Z",
    "acknowledgedAt": null,
    "acknowledgedBy": null
  }
]
```

#### `POST /api/alerts/{id}/ack`
- **Role:** `GUARD`, `ADMIN`
- **Response `200 OK`:** Updated alert object with `acknowledgedAt` (UTC ISO-8601) and `acknowledgedBy` (user ID).
- **Errors:** `403`, `404` alert not found.

#### `GET /api/events/{id}/explanation`
- **Role:** `GUARD`, `ADMIN`
- **Purpose:** Powers the Live Monitor "Why?" panel (`IMPLEMENTATION_PLAN.md` §7.3).
- **Response `200 OK`:**
```json
{
  "eventId": 47,
  "eventType": "WRONG_SLOT_REMAPPED",
  "occurredAt": "2026-11-15T11:31:20Z",
  "lotId": 1,
  "sessionId": 101,
  "summary": "WRONG SLOT: ABC123 is in S1-02, not S1-07. Match 0.95. Moved.",
  "ruleApplied": "VehicleMatcher.Cosine(minScore=0.70, minMargin=0.10)",
  "rawReads": [
    {"clip": "entry_01", "tMs": 800, "raw": "ABC-123", "normalised": "ABC123", "confidence": 0.93, "cropUrl": "/media/7f3c2a/crops/entry_01_800.jpg"},
    {"clip": "entry_01", "tMs": 1000, "raw": "ABC-123", "normalised": "ABC123", "confidence": 0.89, "cropUrl": "/media/7f3c2a/crops/entry_01_1000.jpg"},
    {"clip": "entry_01", "tMs": 1200, "raw": "A8C-123", "normalised": "A8C123", "confidence": 0.61, "cropUrl": "/media/7f3c2a/crops/entry_01_1200.jpg"}
  ],
  "plateVoting": {
    "electedPlate": "ABC123",
    "averageConfidence": 0.91,
    "accepted": true
  },
  "fuzzyMatch": null,
  "reidDecision": {
    "outcome": "MATCH",
    "selectedSessionId": 101,
    "selectedScore": 0.952,
    "candidates": [
      {"sessionId": 101, "plate": "ABC123", "cosineScore": 0.952}
    ]
  }
}
```
- **Errors:** `403`, `404` event not found.

#### `GET /media/{jobId}/**`
- **Role:** `GUARD`, `ADMIN` (`403` for `DRIVER` per `TC-41`)
- **Behavior:** Returns Spring `Resource` from `parking.media.root` supporting HTTP `Range` requests (`200 OK` / `206 Partial Content`, `Accept-Ranges: bytes`) for video seeking (`video/*.mp4`) and plate crops (`crops/*.jpg`). Path traversal outside media root is blocked.

---

### 4.8 Admin Analytics, Reports & CRUD (F5)

#### `GET /api/admin/status` *(Implemented in M0)*
- **Role:** `ADMIN`
- **Response `200 OK`:** `{"status":"UP","visionMode":"simulated","assertionsEnabled":true}`

#### `GET /api/admin/analytics/heatmap`
- **Role:** `ADMIN`
- **Query Params (optional):** `lotId`, `from`, `to` (UTC ISO-8601).
- **Response `200 OK`:**
```json
{
  "lotId": 1,
  "timezone": "Asia/Karachi",
  "simulatedHistory": true,
  "cells": [
    {"dayOfWeek": 1, "hour": 17, "avgOccupancyPct": 85, "sampleCount": 8}
  ]
}
```

#### `GET /api/admin/analytics/utilisation`
- **Role:** `ADMIN`
- **Query Params (optional):** `lotId`.
- **Response `200 OK`:**
```json
{
  "lotId": 1,
  "simulatedHistory": true,
  "sections": [
    {"sectionCode": "S1", "totalSlots": 10, "occupiedSlots": 6, "utilisationPct": 60, "sessionCount": 420}
  ]
}
```

#### `GET /api/admin/analytics/dwell`
- **Role:** `ADMIN`
- **Query Params (optional):** `lotId`, `from`, `to`.
- **Response `200 OK`:**
```json
{
  "lotId": 1,
  "simulatedHistory": true,
  "avgDwellMinutes": 94.5,
  "medianDwellMinutes": 82.0,
  "minDwellMinutes": 8,
  "maxDwellMinutes": 480,
  "sessionCount": 1240
}
```

#### `GET /api/admin/analytics/revenue`
- **Role:** `ADMIN`
- **Query Params (optional):** `lotId`, `days` (default `30`).
- **Response `200 OK`:**
```json
{
  "lotId": 1,
  "simulatedHistory": true,
  "totalRevenuePaisa": 14500000,
  "daily": [
    {"date": "2026-11-14", "revenuePaisa": 480000, "sessionCount": 48}
  ]
}
```

#### `GET /api/admin/analytics/repeat`
- **Role:** `ADMIN`
- **Query Params (optional):** `lotId`.
- **Response `200 OK`:**
```json
{
  "lotId": 1,
  "simulatedHistory": true,
  "totalDistinctPlates": 310,
  "repeatPlates": 118,
  "repeatSharePct": 38,
  "topVisitors": [
    {"plate": "ABC123", "visitCount": 19}
  ]
}
```

#### `GET /api/admin/analytics/forecast`
- **Role:** `ADMIN`
- **Query Params:** `lotId` (required or defaults to `1`), `horizonHours` (default `24`, max `168`).
- **Response `200 OK`:**
```json
{
  "lotId": 1,
  "simulatedHistory": true,
  "model": "WeightedWeekdayHourMean8W",
  "maePct": 6.4,
  "points": [
    {"targetAt": "2026-11-16T12:00:00Z", "dayOfWeek": 1, "hour": 17, "predictedOccupancyPct": 84}
  ]
}
```

#### `GET /api/admin/reports/sessions.csv`
- **Role:** `ADMIN`
- **Query Params (optional):** `lotId`, `from`, `to`.
- **Response `200 OK` (`text/csv; charset=utf-8`):**
  - `Content-Disposition: attachment; filename="sessions.csv"`
  - Columns: `session_id,lot_name,plate,ticket_code,assigned_slot,actual_slot,entry_at,exit_at,status,fee_paisa,source`
  - Formula-injection protection (`TC-26`): any cell value starting with `=`, `+`, `-`, or `@` is prefixed with a single apostrophe (`'`) before Apache Commons CSV quoting.

#### Admin CRUD Endpoints (`/api/admin/*`)
All require `ROLE_ADMIN` (`403` for `DRIVER` / `GUARD`, `TC-27`):

| Resource | Endpoints | Request / Response Key Fields |
|---|---|---|
| **Lots** | `GET /api/admin/lots` <br>`POST /api/admin/lots` (`201`) <br>`PUT /api/admin/lots/{id}` (`200`) | `{id, name, address, latitude, longitude, plateFormat, active}` |
| **Sections** | `GET /api/admin/sections?lotId=` <br>`POST /api/admin/sections` (`201`) <br>`DELETE /api/admin/sections/{id}` (`204`) | `{id, lotId, code}` |
| **Slots** | `GET /api/admin/slots?lotId=` <br>`POST /api/admin/slots` (`201`) <br>`PATCH /api/admin/slots/{id}` (`200`) | `{id, sectionId, number, distanceRank, status}` (allows setting `OUT_OF_SERVICE` / `FREE`) |
| **Tariffs** | `GET /api/admin/tariffs?lotId=` <br>`POST /api/admin/tariffs` (`201`) <br>`PUT /api/admin/tariffs/{id}` (`200`) | `{id, lotId, type, ratePaisa, peakRatePaisa, peakStart, peakEnd, graceMinutes}` |
| **Users** | `GET /api/admin/users` <br>`POST /api/admin/users` (`201`) <br>`PATCH /api/admin/users/{id}` (`200`) | Req `{fullName, email, password, role, enabled}` / Res `{id, fullName, email, role, enabled, createdAt}` (never returns `passwordHash`) |
| **Flagged Plates** | `GET /api/admin/flagged-plates` <br>`POST /api/admin/flagged-plates` (`201`) <br>`PATCH /api/admin/flagged-plates/{id}` (`200`) <br>`DELETE /api/admin/flagged-plates/{id}` (`204`) | `{id, plate, reason, active}` (plate normalized via `PlateNumber.of`) |

---

### 4.9 Vision Lab, Replay & Demo Reset (`ADMIN`)

See [`vision_schema_v1.md`](file:///C:/dev/smart-parking/docs/contracts/vision_schema_v1.md) for full `job.json`, `manifest.json`, and `.jsonl` payload rules.

#### `POST /api/vision/jobs`
- **Role:** `ADMIN`
- **Request JSON:** `{"lotId": 1, "jobKey": "7f3c2a"}` (`jobKey` optional; generated if omitted).
- **Response `201 Created`:** `{"id": 1, "jobKey": "7f3c2a", "lotId": 1, "status": "DRAFT", "createdAt": "...", "clips": []}`.

#### `GET /api/vision/jobs` & `GET /api/vision/jobs/{id}`
- **Role:** `ADMIN`
- **Response `200 OK`:** Job status (`DRAFT | EXPORTED | READY | FAILED`), `jobKey`, `lotId`, `resultsSha256`, `failureReason`, `versions`, and `clips`:
```json
{
  "id": 1,
  "jobKey": "7f3c2a",
  "lotId": 1,
  "status": "READY",
  "createdAt": "2026-11-15T10:00:00Z",
  "resultsSha256": "...",
  "failureReason": null,
  "versions": {"rfdetr": "1.13.0", "paddleocr": "3.8.0"},
  "clips": [
    {
      "id": 10,
      "clipKey": "entry_01",
      "kind": "ENTRY",
      "scenarioStart": "2026-11-15T11:30:00Z",
      "previewUrl": "/media/7f3c2a/clips/entry_01.mp4",
      "slots": []
    }
  ]
}
```

#### `POST /api/vision/jobs/{id}/clips`
- **Role:** `ADMIN`
- **Request:** `multipart/form-data` (`clipKey` matching `[a-z0-9_]{1,40}`, `kind` in `ENTRY|EXIT|LOT`, `scenarioStart` UTC ISO-8601, `file` video).
- **Response `201 Created`:** Created clip object (`id, clipKey, kind, scenarioStart, previewUrl`).
- **Errors:** `400` invalid key/kind/file, `404` job not found, `409` duplicate `clipKey`.

#### `PUT /api/vision/jobs/{id}/clips/{key}/slots`
- **Role:** `ADMIN`
- **Request JSON:**
```json
{
  "slots": [
    {
      "slot": "S1-07",
      "polygon": [[0.10, 0.45], [0.38, 0.45], [0.38, 0.72], [0.10, 0.72]]
    }
  ]
}
```
  - Validates slot belongs to job's lot and each polygon is convex with positive area and normalized `[0.0, 1.0]` coordinates.
- **Response `200 OK`:** Saved list of slot polygons for that clip.

#### `GET /api/vision/jobs/{id}/package`
- **Role:** `ADMIN`
- **Response `200 OK` (`application/zip`):** Downloads `job_<jobKey>.zip` (`job.json` with `schema_version: 1` + `clips/*.mp4`), transitioning job status `DRAFT -> EXPORTED` (idempotent on `EXPORTED`).

#### `POST /api/vision/jobs/{id}/results`
- **Role:** `ADMIN`
- **Request:** `multipart/form-data` (`file`: `results_<jobKey>.zip`, max `500 MB`).
- **Response `200 OK`:**
```json
{
  "jobId": 1,
  "jobKey": "7f3c2a",
  "status": "READY",
  "idempotent": false,
  "resultsSha256": "...",
  "counts": {"plateReads": 5, "fingerprints": 2, "occupancy": 10},
  "versions": {"rfdetr": "1.13.0", "paddleocr": "3.8.0"}
}
```
- **Errors:** `400` bad archive/path traversal (`TC-33`)/checksum mismatch (`TC-34`)/malformed JSONL/bad `schema_version` (`TC-35`), `409` job ID mismatch (`TC-35`). Marks `vision_job.status = FAILED` with `failure_reason`.

#### `POST /api/replay-runs`
- **Role:** `ADMIN`
- **Request JSON:** `{"jobId": 1, "speed": 1.0}`
- **Response `201 Created`:** `{"id": 3, "jobId": 1, "state": "RUNNING", "speed": 1.0, "startedAt": "..."}`
- **Errors:** `404` job not found, `409` job not `READY`.

#### `GET /api/replay-runs/{id}` & Control Endpoints
- **Role:** `ADMIN`
- `GET /api/replay-runs/{id}` -> `200 OK` current run state (`{id, jobId, state, speed, startedAt, finishedAt}`)
- `POST /api/replay-runs/{id}/pause` -> `200 OK` (pauses `ReplayEngine` thread)
- `POST /api/replay-runs/{id}/resume` -> `200 OK` (resumes playback)
- `POST /api/replay-runs/{id}/restart` -> `200 OK` (deletes sessions/reads created by this `replay_run_id`, resets slots, restarts cleanly without duplicates, `TC-40`)
- `POST /api/replay-runs/{id}/stop` -> `200 OK` (stops run, transitions `state = STOPPED`, stamps `finishedAt`)

#### `POST /api/demo/reset`
- **Role:** `ADMIN` (bean active **only** when Spring `demo` profile is enabled)
- **Response `200 OK`:** `{"reset": true, "message": "Demo data restored"}`
- **Errors:** `403` non-admin, `404` when `demo` profile is not active.

---

## 5. STOMP WebSocket Contract (`/ws`)

- **Handshake Endpoint:** `/ws` (STOMP over WebSocket; session cookie + CSRF enforced).
- **Broker Prefix:** `/topic`
- **Subscription Security:** Server-side `ChannelInterceptor` inspects `SUBSCRIBE` destinations and verifies the authenticated `UserPrincipal` role before allowing subscription (`IMPLEMENTATION_PLAN.md` §5: *"WebSocket subscriptions must check roles too: alerts and plates are not public."*).
- **Post-Commit Rule:** All slot, display, and alert messages are published **only after** the enclosing database transaction commits.

| Topic | Allowed Roles | Publisher / Trigger | JSON Payload Schema |
|---|---|---|---|
| `/topic/lots/{lotId}/slots` | `GUARD`, `ADMIN` | `SlotService` / `EntryService` / `ExitService` after commit | `{"lotId":1,"freeCount":28,"reservedCount":4,"occupiedCount":8,"outOfServiceCount":0,"updatedAt":"2026-11-15T11:31:20Z","changedSlots":[{"slotId":2,"label":"S1-02","status":"OCCUPIED","sessionId":101,"plate":"ABC123"}]}` |
| `/topic/gates/{gateId}/display` | `GUARD`, `ADMIN` | `EntryService` / `ExitService` after commit | `{"gateId":"1","lotId":1,"status":"ASSIGNED","slotLabel":"S1 - Slot 07","sectionCode":"S1","slotNumber":7,"maskedPlate":"A**-123","ticketCode":"TKT-7F3C2A-0101","feePaisa":null,"message":"Proceed to S1 - Slot 07","scenarioTime":"2026-11-15T11:30:00Z","eventId":41}` |
| `/topic/alerts` | `GUARD`, `ADMIN` | `AlertService` on new or acknowledged alert | `{"id":15,"lotId":1,"lotName":"Saddar","type":"WRONG_SLOT","severity":"MEDIUM","message":"ABC123 parked in S1-02 instead of S1-07","sessionId":101,"createdAt":"2026-11-15T11:31:20Z","acknowledgedAt":null,"eventId":47}` |
| `/topic/replay/{runId}` | `GUARD`, `ADMIN` | `ReplayEngine` every `500 ms` + state changes | `{"runId":3,"jobId":1,"clip":"lot_01","clipKind":"LOT","positionMs":4000,"durationMs":12000,"speed":1.0,"state":"RUNNING","scenarioTime":"2026-11-15T11:31:20Z"}` |

> **Public Map Refresh Note:** Anonymous `/` map visitors do not subscribe to `/topic/lots/{lotId}/slots` (which contains plates/session IDs for staff); the public map fetches `GET /api/lots` and `GET /api/lots/{id}/availability` on load / interval.

---

## 6. Classic Thymeleaf Java UI Routes (`/classic`)

Implemented by [`ClassicJavaUiController.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/web/ClassicJavaUiController.java) and [`SecurityConfig.java`](file:///C:/dev/smart-parking/backend/src/main/java/pk/edu/nust/mcs/parking/infrastructure/security/SecurityConfig.java) as a pure-Java server-rendered UI shell (and fallback boundary per `IMPLEMENTATION_PLAN.md` §7.6):

| HTTP Method & Path | Role | Template / Behavior |
|---|---|---|
| `GET /classic/login` | Public | Renders `templates/classic-login.html` (`?error` shows invalid credentials message; `?logout` shows signed-out banner). |
| `POST /classic/login` | Public (CSRF `_csrf`) | Spring Security `formLogin` processing URL (`username`, `password`). Redirects to `/classic` on success, `/classic/login?error` on failure. |
| `POST /classic/logout` | Public / Any (CSRF `_csrf`) | Spring Security logout URL. Invalidates session and redirects to `/classic/login?logout`. |
| `GET /classic`, `GET /classic/` | Authenticated (`DRIVER`, `GUARD`, `ADMIN`) | Renders `templates/classic-home.html` with `user` (`UserPrincipal`: `fullName`, `role`). Unauthenticated requests redirect (`302`) to `/classic/login`. |
| `/classic/**` | Authenticated | Reserved namespace for server-rendered Java fallback views calling the same Spring `@Service` layer if React is swapped out. |
