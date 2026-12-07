package pk.edu.nust.mcs.parking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pk.edu.nust.mcs.parking.domain.analytics.HeatmapBuilder;
import pk.edu.nust.mcs.parking.domain.analytics.OccupancyForecaster;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;

/**
 * Computes management analytics, occupancy heatmaps, 8-week forecasts, and repeat-visitor stats (F5).
 */
@Service
public class AnalyticsService {

    private static final ZoneId KARACHI = PersistenceMapper.BUSINESS_ZONE;
    private static final int DEFAULT_HISTORY_DAYS = 60;

    private final ParkingLotRepository lots;
    private final SectionRepository sections;
    private final SlotRepository slots;
    private final ParkingSessionRepository sessions;
    private final PaymentRepository payments;
    private final Clock clock;

    public AnalyticsService(
            ParkingLotRepository lots,
            SectionRepository sections,
            SlotRepository slots,
            ParkingSessionRepository sessions,
            PaymentRepository payments,
            Clock clock) {
        this.lots = lots;
        this.sections = sections;
        this.slots = slots;
        this.sessions = sessions;
        this.payments = payments;
        this.clock = clock;
    }

    public record HeatmapView(
            Long lotId,
            String timezone,
            boolean simulatedHistory,
            List<HeatmapBuilder.Cell> cells) {
    }

    public record SectionUtilisationView(
            String sectionCode,
            int totalSlots,
            int occupiedSlots,
            int utilisationPct,
            long sessionCount) {
    }

    public record UtilisationView(
            Long lotId,
            boolean simulatedHistory,
            List<SectionUtilisationView> sections) {
    }

    public record DwellView(
            Long lotId,
            boolean simulatedHistory,
            double avgDwellMinutes,
            double medianDwellMinutes,
            long minDwellMinutes,
            long maxDwellMinutes,
            long sessionCount) {
    }

    public record DailyRevenueView(String date, long revenuePaisa, long sessionCount) {
    }

    public record RevenueView(
            Long lotId,
            boolean simulatedHistory,
            long totalRevenuePaisa,
            List<DailyRevenueView> daily) {
    }

    public record TopVisitorView(String plate, long visitCount) {
    }

    public record RepeatView(
            Long lotId,
            boolean simulatedHistory,
            long totalDistinctPlates,
            long repeatPlates,
            int repeatSharePct,
            List<TopVisitorView> topVisitors) {
    }

    public record ForecastView(
            long lotId,
            boolean simulatedHistory,
            String model,
            double maePct,
            List<OccupancyForecaster.ForecastPoint> points) {
    }

    @Transactional(readOnly = true)
    public HeatmapView buildHeatmap(Long lotId, Instant from, Instant to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new IllegalArgumentException("to must not be before from");
        }
        Instant now = clock.instant();
        Instant effectiveTo = to != null ? to : now;
        Instant effectiveFrom = from != null ? from : effectiveTo.minus(DEFAULT_HISTORY_DAYS, ChronoUnit.DAYS);

        List<SlotEntity> targetSlots = loadSlotsForLotOrAll(lotId);
        int totalSlots = Math.max(1, targetSlots.size());
        List<ParkingSessionEntity> lotSessions = loadSessionsForLotOrAll(lotId);
        boolean simulated = hasSimulatedHistory(lotSessions);

        List<HeatmapBuilder.OccupancySample> samples = buildHourlyOccupancyCounts(
                effectiveFrom, effectiveTo, totalSlots, now, lotSessions
        );
        HeatmapBuilder.Heatmap heatmap = HeatmapBuilder.build(totalSlots, KARACHI, samples);
        return new HeatmapView(lotId, KARACHI.getId(), simulated, heatmap.cells());
    }

    @Transactional(readOnly = true)
    public UtilisationView buildUtilisation(Long lotId) {
        List<ParkingLotEntity> targetLots = lotId != null
                ? List.of(requireLot(lotId))
                : lots.findByActiveTrueOrderByIdAsc();
        List<ParkingSessionEntity> lotSessions = loadSessionsForLotOrAll(lotId);
        boolean simulated = hasSimulatedHistory(lotSessions);

        Map<Long, Long> sessionsBySlot = new HashMap<>();
        for (ParkingSessionEntity s : lotSessions) {
            Long slotId = s.getActualSlotId() != null ? s.getActualSlotId() : s.getAssignedSlotId();
            sessionsBySlot.merge(slotId, 1L, Long::sum);
        }

        List<SectionUtilisationView> sectionViews = new ArrayList<>();
        for (ParkingLotEntity lot : targetLots) {
            List<SectionEntity> lotSections = sections.findByLotIdOrderByIdAsc(lot.getId());
            Map<Long, List<SlotEntity>> slotsBySection = slots.findWithSectionByLotId(lot.getId()).stream()
                    .collect(Collectors.groupingBy(s -> s.getSection().getId()));
            for (SectionEntity sec : lotSections) {
                List<SlotEntity> secSlots = slotsBySection.getOrDefault(sec.getId(), List.of());
                int total = secSlots.size();
                int occupied = 0;
                long sessionCount = 0L;
                for (SlotEntity slot : secSlots) {
                    if (slot.getStatus() == SlotStatus.OCCUPIED) {
                        occupied++;
                    }
                    sessionCount += sessionsBySlot.getOrDefault(slot.getId(), 0L);
                }
                int pct = total == 0 ? 0 : (int) Math.round(occupied * 100.0 / total);
                String code = lotId == null ? (lot.getName() + " " + sec.getCode()) : sec.getCode();
                sectionViews.add(new SectionUtilisationView(code, total, occupied, pct, sessionCount));
            }
        }
        return new UtilisationView(lotId, simulated, List.copyOf(sectionViews));
    }

    @Transactional(readOnly = true)
    public DwellView buildDwell(Long lotId, Instant from, Instant to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new IllegalArgumentException("to must not be before from");
        }
        if (lotId != null) {
            requireLot(lotId);
        }
        List<ParkingSessionEntity> lotSessions = loadSessionsForLotOrAll(lotId);
        boolean simulated = hasSimulatedHistory(lotSessions);

        List<Long> durations = lotSessions.stream()
                .filter(s -> s.getExitAt() != null)
                .filter(s -> from == null || !s.getEntryAt().isBefore(from))
                .filter(s -> to == null || !s.getEntryAt().isAfter(to))
                .map(s -> Math.max(0L, Duration.between(s.getEntryAt(), s.getExitAt()).toMinutes()))
                .sorted()
                .toList();

        if (durations.isEmpty()) {
            return new DwellView(lotId, simulated, 0.0, 0.0, 0L, 0L, 0L);
        }
        long sum = 0L;
        for (long d : durations) {
            sum += d;
        }
        double avg = Math.round((sum * 10.0) / durations.size()) / 10.0;
        int mid = durations.size() / 2;
        double median = (durations.size() % 2 == 1)
                ? durations.get(mid)
                : (durations.get(mid - 1) + durations.get(mid)) / 2.0;

        return new DwellView(
                lotId,
                simulated,
                avg,
                median,
                durations.getFirst(),
                durations.getLast(),
                durations.size()
        );
    }

    @Transactional(readOnly = true)
    public RevenueView buildRevenue(Long lotId, int days) {
        if (days < 1 || days > 365) {
            throw new IllegalArgumentException("days must be between 1 and 365");
        }
        if (lotId != null) {
            requireLot(lotId);
        }
        Instant now = clock.instant();
        Instant from = now.minus(days, ChronoUnit.DAYS);
        List<ParkingSessionEntity> lotSessions = loadSessionsForLotOrAll(lotId);
        boolean simulated = hasSimulatedHistory(lotSessions);

        Map<Long, ParkingSessionEntity> sessionById = lotSessions.stream()
                .collect(Collectors.toMap(ParkingSessionEntity::getId, s -> s));

        Map<LocalDate, long[]> dailyStats = new TreeMap<>();
        long totalPaisa = 0L;
        for (PaymentEntity p : payments.findByStatusAndPaidAtGreaterThanEqualOrderByPaidAtAsc("SUCCEEDED", from)) {
            if (!sessionById.containsKey(p.getSessionId())) {
                continue;
            }
            LocalDate date = p.getPaidAt().atZone(KARACHI).toLocalDate();
            long[] bucket = dailyStats.computeIfAbsent(date, d -> new long[2]);
            bucket[0] += p.getAmountPaisa();
            bucket[1] += 1L;
            totalPaisa += p.getAmountPaisa();
        }

        List<DailyRevenueView> daily = dailyStats.entrySet().stream()
                .map(e -> new DailyRevenueView(e.getKey().toString(), e.getValue()[0], e.getValue()[1]))
                .toList();
        return new RevenueView(lotId, simulated, totalPaisa, daily);
    }

    @Transactional(readOnly = true)
    public RepeatView buildRepeatVisitors(Long lotId) {
        if (lotId != null) {
            requireLot(lotId);
        }
        List<ParkingSessionEntity> lotSessions = loadSessionsForLotOrAll(lotId);
        boolean simulated = hasSimulatedHistory(lotSessions);

        Map<String, Long> countsByPlate = lotSessions.stream()
                .filter(s -> s.getPlate() != null && !s.getPlate().isBlank())
                .collect(Collectors.groupingBy(ParkingSessionEntity::getPlate, Collectors.counting()));

        long distinct = countsByPlate.size();
        long repeat = countsByPlate.values().stream().filter(c -> c >= 2).count();
        int sharePct = distinct == 0 ? 0 : (int) Math.round(repeat * 100.0 / distinct);

        List<TopVisitorView> topVisitors = countsByPlate.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(10)
                .map(e -> new TopVisitorView(e.getKey(), e.getValue()))
                .toList();

        return new RepeatView(lotId, simulated, distinct, repeat, sharePct, topVisitors);
    }

    @Transactional(readOnly = true)
    public ForecastView buildForecast(Long lotId, int horizonHours) {
        if (horizonHours < 1 || horizonHours > 168) {
            throw new IllegalArgumentException("horizonHours must be between 1 and 168");
        }
        long resolvedLotId = lotId != null
                ? requireLot(lotId).getId()
                : lots.findByActiveTrueOrderByIdAsc().stream()
                        .findFirst()
                        .orElseThrow(() -> new ResourceNotFoundException("No active parking lots"))
                        .getId();

        List<SlotEntity> lotSlots = slots.findWithSectionByLotId(resolvedLotId);
        int totalSlots = Math.max(1, lotSlots.size());
        List<ParkingSessionEntity> lotSessions = sessions.findByLotIdOrderByEntryAtAscIdAsc(resolvedLotId);
        boolean simulated = hasSimulatedHistory(lotSessions);

        Instant now = clock.instant();
        Instant forecastStart = now.truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS);
        Instant historyFrom = forecastStart.minus(9L * 7L * 24L, ChronoUnit.HOURS);
        Instant heldOutSplit = forecastStart.minus(7L * 24L, ChronoUnit.HOURS);

        List<HeatmapBuilder.OccupancySample> rawCounts = buildHourlyOccupancyCounts(
                historyFrom, forecastStart.minus(1, ChronoUnit.HOURS), totalSlots, now, lotSessions
        );

        List<OccupancyForecaster.OccupancySample> allSamples = new ArrayList<>(rawCounts.size());
        List<OccupancyForecaster.OccupancySample> trainBeforeLastWeek = new ArrayList<>();
        List<OccupancyForecaster.OccupancySample> heldOutLastWeek = new ArrayList<>();

        for (HeatmapBuilder.OccupancySample c : rawCounts) {
            double pct = Math.min(100.0, (c.occupiedSlots() * 100.0) / totalSlots);
            OccupancyForecaster.OccupancySample sample = new OccupancyForecaster.OccupancySample(c.timestamp(), pct);
            allSamples.add(sample);
            if (c.timestamp().isBefore(heldOutSplit)) {
                trainBeforeLastWeek.add(sample);
            } else {
                heldOutLastWeek.add(sample);
            }
        }

        OccupancyForecaster forecaster = new OccupancyForecaster(KARACHI);
        OccupancyForecaster.ForecastSummary summary = forecaster.forecast(
                forecastStart, horizonHours, allSamples, List.of()
        );
        double mae = heldOutLastWeek.isEmpty()
                ? 0.0
                : Math.round(forecaster.meanAbsoluteError(trainBeforeLastWeek, heldOutLastWeek) * 10.0) / 10.0;

        return new ForecastView(
                resolvedLotId,
                simulated,
                summary.model(),
                mae,
                summary.points()
        );
    }

    private ParkingLotEntity requireLot(long lotId) {
        return lots.findById(lotId)
                .orElseThrow(() -> new ResourceNotFoundException("Parking lot not found: " + lotId));
    }

    private List<SlotEntity> loadSlotsForLotOrAll(Long lotId) {
        if (lotId != null) {
            requireLot(lotId);
            return slots.findWithSectionByLotId(lotId);
        }
        List<Long> lotIds = lots.findByActiveTrueOrderByIdAsc().stream()
                .map(ParkingLotEntity::getId)
                .toList();
        return lotIds.isEmpty() ? List.of() : slots.findWithSectionByLotIdIn(lotIds);
    }

    private List<ParkingSessionEntity> loadSessionsForLotOrAll(Long lotId) {
        return lotId != null
                ? sessions.findByLotIdOrderByEntryAtAscIdAsc(lotId)
                : sessions.findAllByOrderByEntryAtAscIdAsc();
    }

    private static boolean hasSimulatedHistory(List<ParkingSessionEntity> list) {
        return list.stream().anyMatch(s -> "SIMULATED".equalsIgnoreCase(s.getSource()));
    }

    private static List<HeatmapBuilder.OccupancySample> buildHourlyOccupancyCounts(
            Instant from,
            Instant to,
            int totalSlots,
            Instant now,
            List<ParkingSessionEntity> sessionList) {
        Instant startHour = from.truncatedTo(ChronoUnit.HOURS);
        Instant endHour = to.truncatedTo(ChronoUnit.HOURS);
        long rawHours = Duration.between(startHour, endHour).toHours() + 1;
        int hoursCount = (int) Math.clamp(rawHours, 1L, 24L * 180L);
        int[] occupiedPerHour = new int[hoursCount];

        for (ParkingSessionEntity s : sessionList) {
            Instant sEnd = s.getExitAt() != null ? s.getExitAt() : now;
            if (sEnd.isBefore(startHour) || s.getEntryAt().isAfter(endHour)) {
                continue;
            }
            long first = Duration.between(startHour, s.getEntryAt()).toHours();
            long last = Duration.between(startHour, sEnd).toHours();
            int startIdx = (int) Math.clamp(first, 0L, hoursCount - 1L);
            int endIdx = (int) Math.clamp(last, startIdx, hoursCount - 1L);
            for (int idx = startIdx; idx <= endIdx; idx++) {
                occupiedPerHour[idx]++;
            }
        }

        List<HeatmapBuilder.OccupancySample> samples = new ArrayList<>(hoursCount);
        for (int idx = 0; idx < hoursCount; idx++) {
            samples.add(new HeatmapBuilder.OccupancySample(
                    startHour.plus(idx, ChronoUnit.HOURS),
                    Math.min(totalSlots, occupiedPerHour[idx])
            ));
        }
        return samples;
    }
}
