package pk.edu.nust.mcs.parking.application;

import java.time.Instant;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.plate.PlateFormat;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.tariff.TariffType;
import pk.edu.nust.mcs.parking.infrastructure.persistence.BookingRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffRepository;

/**
 * Read-only query service for public lot availability, staff slot grids, and gate-to-lot resolution.
 */
@Service
public class LotQueryService {

    private final ParkingLotRepository lots;
    private final SectionRepository sections;
    private final SlotRepository slots;
    private final TariffRepository tariffs;
    private final BookingRepository bookings;
    private final ParkingSessionRepository sessions;

    public LotQueryService(
            ParkingLotRepository lots,
            SectionRepository sections,
            SlotRepository slots,
            TariffRepository tariffs,
            BookingRepository bookings,
            ParkingSessionRepository sessions) {
        this.lots = lots;
        this.sections = sections;
        this.slots = slots;
        this.tariffs = tariffs;
        this.bookings = bookings;
        this.sessions = sessions;
    }

    public record TariffSummaryView(
            long id,
            TariffType type,
            long ratePaisa,
            Long peakRatePaisa,
            LocalTime peakStart,
            LocalTime peakEnd,
            int graceMinutes) {
    }

    public record LotSummaryView(
            long id,
            String name,
            String address,
            double latitude,
            double longitude,
            PlateFormat plateFormat,
            boolean active,
            int totalSlots,
            int freeSlots,
            int reservedSlots,
            int occupiedSlots,
            int outOfServiceSlots,
            TariffSummaryView tariff) {
    }

    public record AvailabilitySlotView(
            long slotId,
            String sectionCode,
            int number,
            String label,
            int distanceRank,
            SlotStatus status,
            boolean bookable) {
    }

    public record LotAvailabilityView(
            long lotId,
            String name,
            PlateFormat plateFormat,
            int totalSlots,
            int freeSlots,
            List<AvailabilitySlotView> slots) {
    }

    public record ActiveSessionSummaryView(
            long id,
            String plate,
            String ticketCode,
            SessionStatus status,
            long assignedSlotId,
            Long actualSlotId,
            Instant entryAt,
            Instant parkedAt,
            String source) {
    }

    public record StaffSlotView(
            long id,
            String sectionCode,
            int number,
            String label,
            int distanceRank,
            SlotStatus status,
            long version,
            ActiveSessionSummaryView activeSession) {
    }

    public record StaffSectionView(long id, String code, List<StaffSlotView> slots) {
    }

    public record LotSlotsView(
            long lotId,
            String lotName,
            int totalSlots,
            int freeCount,
            int reservedCount,
            int occupiedCount,
            int outOfServiceCount,
            List<StaffSectionView> sections) {
    }

    @Transactional(readOnly = true)
    public List<LotSummaryView> listLots() {
        List<ParkingLotEntity> activeLots = lots.findByActiveTrueOrderByIdAsc();
        if (activeLots.isEmpty()) {
            return List.of();
        }
        List<Long> lotIds = activeLots.stream().map(ParkingLotEntity::getId).toList();
        Map<Long, List<SlotEntity>> slotsByLot = slots.findWithSectionByLotIdIn(lotIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(s -> s.getSection().getLot().getId()));
        Map<Long, TariffEntity> tariffByLot = new HashMap<>();
        for (TariffEntity t : tariffs.findByLotIdIn(lotIds)) {
            tariffByLot.putIfAbsent(t.getLot().getId(), t);
        }

        return activeLots.stream().map(lot -> {
            List<SlotEntity> lotSlots = slotsByLot.getOrDefault(lot.getId(), List.of());
            int free = 0;
            int reserved = 0;
            int occupied = 0;
            int outOfService = 0;
            for (SlotEntity s : lotSlots) {
                switch (s.getStatus()) {
                    case FREE -> free++;
                    case RESERVED -> reserved++;
                    case OCCUPIED -> occupied++;
                    case OUT_OF_SERVICE -> outOfService++;
                }
            }
            TariffEntity tariff = tariffByLot.get(lot.getId());
            TariffSummaryView tariffView = tariff == null ? null : new TariffSummaryView(
                    tariff.getId(),
                    tariff.getType(),
                    tariff.getRatePaisa(),
                    tariff.getPeakRatePaisa(),
                    tariff.getPeakStart(),
                    tariff.getPeakEnd(),
                    tariff.getGraceMinutes()
            );
            return new LotSummaryView(
                    lot.getId(),
                    lot.getName(),
                    lot.getAddress(),
                    lot.getLatitude(),
                    lot.getLongitude(),
                    lot.getPlateFormat(),
                    lot.isActive(),
                    lotSlots.size(),
                    free,
                    reserved,
                    occupied,
                    outOfService,
                    tariffView
            );
        }).toList();
    }

    @Transactional(readOnly = true)
    public LotAvailabilityView getAvailability(long lotId, Instant startAt, Instant endAt) {
        ParkingLotEntity lot = lots.findById(lotId)
                .orElseThrow(() -> new ResourceNotFoundException("Parking lot not found: " + lotId));
        if ((startAt == null) != (endAt == null)) {
            throw new IllegalArgumentException("Both startAt and endAt must be supplied together");
        }
        Set<Long> bookedSlotIds = new HashSet<>();
        if (startAt != null) {
            if (!startAt.isBefore(endAt)) {
                throw new IllegalArgumentException("startAt must be strictly before endAt");
            }
            bookedSlotIds.addAll(bookings.findBookedSlotIdsOverlapping(lotId, startAt, endAt));
        }

        List<SlotEntity> lotSlots = slots.findWithSectionByLotId(lotId);
        int free = 0;
        List<AvailabilitySlotView> slotViews = new java.util.ArrayList<>(lotSlots.size());
        for (SlotEntity s : lotSlots) {
            if (s.getStatus() == SlotStatus.FREE) {
                free++;
            }
            boolean bookable = s.getStatus() != SlotStatus.OUT_OF_SERVICE && !bookedSlotIds.contains(s.getId());
            slotViews.add(new AvailabilitySlotView(
                    s.getId(),
                    s.getSection().getCode(),
                    s.getNumber(),
                    s.label(),
                    s.getDistanceRank(),
                    s.getStatus(),
                    bookable
            ));
        }

        return new LotAvailabilityView(
                lot.getId(),
                lot.getName(),
                lot.getPlateFormat(),
                lotSlots.size(),
                free,
                List.copyOf(slotViews)
        );
    }

    @Transactional(readOnly = true)
    public LotSlotsView getLotSlots(long lotId) {
        ParkingLotEntity lot = lots.findById(lotId)
                .orElseThrow(() -> new ResourceNotFoundException("Parking lot not found: " + lotId));
        List<SectionEntity> lotSections = sections.findByLotIdOrderByIdAsc(lotId);
        List<SlotEntity> lotSlots = slots.findWithSectionByLotId(lotId);
        List<ParkingSessionEntity> activeSessions =
                sessions.findByLotIdAndStatusOrderByEntryAtAscIdAsc(lotId, SessionStatus.ACTIVE);

        Map<Long, ActiveSessionSummaryView> sessionBySlot = new HashMap<>();
        for (ParkingSessionEntity ps : activeSessions) {
            Long effectiveSlotId = ps.getActualSlotId() != null ? ps.getActualSlotId() : ps.getAssignedSlotId();
            sessionBySlot.putIfAbsent(effectiveSlotId, new ActiveSessionSummaryView(
                    ps.getId(),
                    ps.getPlate(),
                    ps.getTicketCode(),
                    ps.getStatus(),
                    ps.getAssignedSlotId(),
                    ps.getActualSlotId(),
                    ps.getEntryAt(),
                    ps.getParkedAt(),
                    ps.getSource()
            ));
        }

        Map<Long, List<StaffSlotView>> slotsBySection = new LinkedHashMap<>();
        for (SectionEntity sec : lotSections) {
            slotsBySection.put(sec.getId(), new java.util.ArrayList<>());
        }
        int free = 0;
        int reserved = 0;
        int occupied = 0;
        int outOfService = 0;
        for (SlotEntity s : lotSlots) {
            switch (s.getStatus()) {
                case FREE -> free++;
                case RESERVED -> reserved++;
                case OCCUPIED -> occupied++;
                case OUT_OF_SERVICE -> outOfService++;
            }
            StaffSlotView view = new StaffSlotView(
                    s.getId(),
                    s.getSection().getCode(),
                    s.getNumber(),
                    s.label(),
                    s.getDistanceRank(),
                    s.getStatus(),
                    s.getVersion(),
                    sessionBySlot.get(s.getId())
            );
            slotsBySection.computeIfAbsent(s.getSection().getId(), id -> new java.util.ArrayList<>()).add(view);
        }

        List<StaffSectionView> sectionViews = lotSections.stream()
                .map(sec -> new StaffSectionView(
                        sec.getId(),
                        sec.getCode(),
                        List.copyOf(slotsBySection.getOrDefault(sec.getId(), List.of()))
                ))
                .toList();

        return new LotSlotsView(
                lot.getId(),
                lot.getName(),
                lotSlots.size(),
                free,
                reserved,
                occupied,
                outOfService,
                sectionViews
        );
    }

    @Transactional(readOnly = true)
    public ParkingLotEntity resolveLotByGateId(String gateId) {
        if (gateId == null || gateId.isBlank()) {
            throw new IllegalArgumentException("gateId is required");
        }
        String trimmed = gateId.trim();
        Long parsedId = parseGateLotId(trimmed);
        if (parsedId != null) {
            return lots.findById(parsedId)
                    .filter(ParkingLotEntity::isActive)
                    .orElseThrow(() -> new ResourceNotFoundException("Gate/lot not found: " + gateId));
        }
        return lots.findByNameIgnoreCase(trimmed)
                .filter(ParkingLotEntity::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Gate/lot not found: " + gateId));
    }

    private static Long parseGateLotId(String trimmed) {
        String candidate = trimmed;
        String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("gate-") || lower.startsWith("lot-")) {
            int dash = trimmed.indexOf('-');
            candidate = trimmed.substring(dash + 1);
        }
        try {
            long id = Long.parseLong(candidate);
            return id > 0 ? id : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
