package pk.edu.nust.mcs.parking.infrastructure.persistence;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import pk.edu.nust.mcs.parking.domain.money.Money;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.ParkingSession;
import pk.edu.nust.mcs.parking.domain.slot.SlotCandidate;
import pk.edu.nust.mcs.parking.domain.tariff.FlatTariff;
import pk.edu.nust.mcs.parking.domain.tariff.HourlyTariff;
import pk.edu.nust.mcs.parking.domain.tariff.PeakTariff;
import pk.edu.nust.mcs.parking.domain.tariff.TariffPolicy;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;

/**
 * Pure translation helpers between JPA persistence entities and immutable/contract-checked domain ADTs.
 */
public final class PersistenceMapper {

    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Karachi");

    private PersistenceMapper() {
    }

    public static ParkingSession toDomain(ParkingSessionEntity entity) {
        if (entity == null) {
            throw new IllegalArgumentException("session entity must not be null");
        }
        PlateNumber plate = entity.getPlate() != null ? new PlateNumber(entity.getPlate()) : null;
        Money fee = entity.getFeePaisa() != null ? Money.ofPaisa(entity.getFeePaisa()) : null;
        return ParkingSession.reconstitute(
                entity.getId(),
                entity.getLotId(),
                plate,
                entity.getTicketCode(),
                entity.getAssignedSlotId(),
                entity.getActualSlotId(),
                entity.getBookingId(),
                entity.getEntryAt(),
                entity.getParkedAt(),
                entity.getExitAt(),
                entity.getStatus(),
                fee,
                entity.getSource(),
                entity.getVersion()
        );
    }

    public static void applyDomain(ParkingSession domain, ParkingSessionEntity entity) {
        if (domain == null || entity == null) {
            throw new IllegalArgumentException("domain session and entity must not be null");
        }
        entity.setLotId(domain.lotId());
        entity.setPlate(domain.plate() != null ? domain.plate().value() : null);
        entity.setTicketCode(domain.ticketCode());
        entity.setAssignedSlotId(domain.assignedSlotId());
        entity.setActualSlotId(domain.actualSlotId());
        entity.setBookingId(domain.bookingId());
        entity.setEntryAt(domain.entryAt());
        entity.setParkedAt(domain.parkedAt());
        entity.setExitAt(domain.exitAt());
        entity.setStatus(domain.status());
        entity.setFeePaisa(domain.fee() != null ? domain.fee().paisa() : null);
        entity.setSource(domain.source());
    }

    public static ParkingSessionEntity toNewEntity(ParkingSession domain, Long replayRunId) {
        if (domain == null) {
            throw new IllegalArgumentException("domain session must not be null");
        }
        return new ParkingSessionEntity(
                domain.lotId(),
                domain.plate() != null ? domain.plate().value() : null,
                domain.ticketCode(),
                domain.assignedSlotId(),
                domain.actualSlotId(),
                domain.bookingId(),
                domain.entryAt(),
                domain.parkedAt(),
                domain.exitAt(),
                domain.status(),
                domain.fee() != null ? domain.fee().paisa() : null,
                domain.source(),
                replayRunId
        );
    }

    public static TariffPolicy toDomain(TariffEntity entity) {
        if (entity == null) {
            throw new IllegalArgumentException("tariff entity must not be null");
        }
        Duration grace = Duration.ofMinutes(entity.getGraceMinutes());
        Money baseRate = Money.ofPaisa(entity.getRatePaisa());
        // SC:CAST-UP - returns concrete strategy through sealed TariffPolicy interface
        return switch (entity.getType()) {
            case HOURLY -> new HourlyTariff(baseRate, grace);
            case FLAT -> new FlatTariff(baseRate, grace);
            case PEAK -> {
                long peakPaisa = entity.getPeakRatePaisa() != null ? entity.getPeakRatePaisa() : entity.getRatePaisa();
                LocalTime peakStart = entity.getPeakStart() != null ? entity.getPeakStart() : LocalTime.of(17, 0);
                LocalTime peakEnd = entity.getPeakEnd() != null ? entity.getPeakEnd() : LocalTime.of(21, 0);
                yield new PeakTariff(
                        baseRate,
                        Money.ofPaisa(peakPaisa),
                        peakStart,
                        peakEnd,
                        grace,
                        BUSINESS_ZONE
                );
            }
        };
    }

    public static SlotCandidate toCandidate(SlotEntity slot, java.time.Instant nextBookingStart) {
        if (slot == null) {
            throw new IllegalArgumentException("slot entity must not be null");
        }
        return new SlotCandidate(
                slot.getId(),
                slot.label(),
                slot.getDistanceRank(),
                slot.getStatus(),
                nextBookingStart
        );
    }

    public static byte[] toBytes(VehicleFingerprint fingerprint) {
        if (fingerprint == null) {
            throw new IllegalArgumentException("fingerprint must not be null");
        }
        double[] values = fingerprint.toArray();
        ByteBuffer buffer = ByteBuffer.allocate(values.length * Double.BYTES);
        for (double v : values) {
            buffer.putDouble(v);
        }
        return buffer.array();
    }

    public static VehicleFingerprint toFingerprint(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0 || rawBytes.length % Double.BYTES != 0) {
            throw new IllegalArgumentException("invalid fingerprint byte array");
        }
        ByteBuffer buffer = ByteBuffer.wrap(rawBytes);
        double[] values = new double[rawBytes.length / Double.BYTES];
        for (int i = 0; i < values.length; i++) {
            values[i] = buffer.getDouble();
        }
        return new VehicleFingerprint(values);
    }
}
