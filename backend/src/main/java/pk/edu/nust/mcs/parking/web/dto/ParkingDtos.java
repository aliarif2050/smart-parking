package pk.edu.nust.mcs.parking.web.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.tariff.TariffType;

/**
 * Request and response DTOs for gate, slot, alert, and explanation REST endpoints.
 */
public final class ParkingDtos {

    private ParkingDtos() {
    }

    public record ManualEntryRequest(
            @Size(max = 32, message = "Plate must be at most 32 characters")
            String plate,
            boolean issueTicket) {
    }

    public record EntryManualResponse(
            long id,
            long lotId,
            String plate,
            String ticketCode,
            long assignedSlotId,
            String assignedSlotLabel,
            Long bookingId,
            Instant entryAt,
            SessionStatus status,
            String source,
            long eventId) {
    }

    public record ManualExitRequest(
            @Size(max = 32, message = "Plate must be at most 32 characters")
            String plate,
            @Size(max = 64, message = "Ticket code must be at most 64 characters")
            String ticketCode,
            @Positive(message = "sessionId must be positive")
            Long sessionId) {
    }

    public record ExitManualResponse(
            long sessionId,
            String plate,
            String ticketCode,
            Instant entryAt,
            Instant exitAt,
            long durationMinutes,
            TariffType tariffType,
            long feePaisa,
            SessionStatus status,
            boolean barrierOpen,
            long eventId) {
    }

    public record ObservationRequest(
            @NotNull(message = "occupied is required")
            Boolean occupied,

            @NotNull(message = "coverage is required")
            @DecimalMin(value = "0.0", message = "coverage must be between 0.0 and 1.0")
            @DecimalMax(value = "1.0", message = "coverage must be between 0.0 and 1.0")
            Double coverage,

            Instant observedAt,
            float[] embedding,
            String source) {
    }

    public record RelocateRequest(
            @NotNull(message = "actualSlotId is required")
            @Positive(message = "actualSlotId must be positive")
            Long actualSlotId,

            @Size(max = 255, message = "reason must be at most 255 characters")
            String reason) {
    }
}
