package pk.edu.nust.mcs.parking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import pk.edu.nust.mcs.parking.application.AnalyticsService.DwellView;
import pk.edu.nust.mcs.parking.application.AnalyticsService.ForecastView;
import pk.edu.nust.mcs.parking.application.AnalyticsService.HeatmapView;
import pk.edu.nust.mcs.parking.application.AnalyticsService.RepeatView;
import pk.edu.nust.mcs.parking.application.AnalyticsService.RevenueView;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.plate.PlateFormat;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SectionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;

class AnalyticsAndReportServiceMockitoTest {

    private static final ZoneId KARACHI = ZoneId.of("Asia/Karachi");
    private static final Instant NOW = ZonedDateTime.of(2026, 11, 16, 18, 0, 0, 0, KARACHI).toInstant();

    private ParkingLotRepository lots;
    private SectionRepository sections;
    private SlotRepository slots;
    private ParkingSessionRepository sessions;
    private PaymentRepository payments;
    private AnalyticsService analyticsService;
    private ReportService reportService;

    private ParkingLotEntity lot;
    private SlotEntity slot1;

    @BeforeEach
    void setUp() {
        lots = mock(ParkingLotRepository.class);
        sections = mock(SectionRepository.class);
        slots = mock(SlotRepository.class);
        sessions = mock(ParkingSessionRepository.class);
        payments = mock(PaymentRepository.class);
        Clock clock = Clock.fixed(NOW, ZoneId.of("UTC"));

        analyticsService = new AnalyticsService(lots, sections, slots, sessions, payments, clock);
        reportService = new ReportService(sessions, lots, slots);

        lot = new ParkingLotEntity("Saddar", "Bank Road", 33.5973, 73.0515, PlateFormat.PAKISTAN, true);
        ReflectionTestUtils.setField(lot, "id", 1L);
        SectionEntity section = new SectionEntity(lot, "S1");
        ReflectionTestUtils.setField(section, "id", 1L);
        slot1 = new SlotEntity(section, 1, 1, SlotStatus.OCCUPIED);
        ReflectionTestUtils.setField(slot1, "id", 1L);

        when(lots.findById(1L)).thenReturn(Optional.of(lot));
        when(lots.existsById(1L)).thenReturn(true);
        when(lots.findAll()).thenReturn(List.of(lot));
        when(slots.findWithSectionByLotId(1L)).thenReturn(List.of(slot1));
        when(slots.findWithSectionByLotIdIn(List.of(1L))).thenReturn(List.of(slot1));
        when(sections.findByLotIdOrderByIdAsc(1L)).thenReturn(List.of(section));
    }

    @Test
    void computesHeatmapDwellRevenueRepeatAndForecastMetrics_TC25() {
        Instant entry1 = NOW.minus(7, ChronoUnit.DAYS).minus(2, ChronoUnit.HOURS);
        Instant exit1 = entry1.plus(60, ChronoUnit.MINUTES);
        Instant entry2 = NOW.minus(14, ChronoUnit.DAYS).minus(2, ChronoUnit.HOURS);
        Instant exit2 = entry2.plus(120, ChronoUnit.MINUTES);

        ParkingSessionEntity s1 = new ParkingSessionEntity(
                1L, "ABC123", "TKT-1", 1L, 1L, null, entry1, entry1, exit1, SessionStatus.CLOSED, 5000L, "SIMULATED", null
        );
        ReflectionTestUtils.setField(s1, "id", 10L);
        ParkingSessionEntity s2 = new ParkingSessionEntity(
                1L, "ABC123", "TKT-2", 1L, 1L, null, entry2, entry2, exit2, SessionStatus.CLOSED, 10000L, "SIMULATED", null
        );
        ReflectionTestUtils.setField(s2, "id", 11L);
        when(sessions.findByLotIdOrderByEntryAtAscIdAsc(1L)).thenReturn(List.of(s2, s1));

        PaymentEntity p1 = new PaymentEntity(10L, 5000L, "CARD_SIM", "SUCCEEDED", "REF1", "K1", exit1);
        PaymentEntity p2 = new PaymentEntity(11L, 10000L, "WALLET_SIM", "SUCCEEDED", "REF2", "K2", exit2);
        when(payments.findByStatusAndPaidAtGreaterThanEqualOrderByPaidAtAsc(eq("SUCCEEDED"), any()))
                .thenReturn(List.of(p2, p1));

        HeatmapView heatmap = analyticsService.buildHeatmap(1L, entry2, NOW);
        assertThat(heatmap.simulatedHistory()).isTrue();
        assertThat(heatmap.timezone()).isEqualTo("Asia/Karachi");
        assertThat(heatmap.cells()).hasSize(168);

        DwellView dwell = analyticsService.buildDwell(1L, null, null);
        assertThat(dwell.avgDwellMinutes()).isEqualTo(90.0);
        assertThat(dwell.medianDwellMinutes()).isEqualTo(90.0);
        assertThat(dwell.minDwellMinutes()).isEqualTo(60L);
        assertThat(dwell.maxDwellMinutes()).isEqualTo(120L);
        assertThat(dwell.sessionCount()).isEqualTo(2L);

        RevenueView revenue = analyticsService.buildRevenue(1L, 30);
        assertThat(revenue.totalRevenuePaisa()).isEqualTo(15000L);
        assertThat(revenue.daily()).hasSize(2);

        RepeatView repeat = analyticsService.buildRepeatVisitors(1L);
        assertThat(repeat.totalDistinctPlates()).isEqualTo(1L);
        assertThat(repeat.repeatPlates()).isEqualTo(1L);
        assertThat(repeat.repeatSharePct()).isEqualTo(100);
        assertThat(repeat.topVisitors().getFirst().visitCount()).isEqualTo(2L);

        ForecastView forecast = analyticsService.buildForecast(1L, 24);
        assertThat(forecast.model()).isEqualTo("WeightedWeekdayHourMean8W");
        assertThat(forecast.points()).hasSize(24);
    }

    @Test
    void csvExportNeutralizesFormulaInjectionCells_TC26() {
        ParkingSessionEntity malicious = new ParkingSessionEntity(
                1L, "=1+1", "+cmd", 1L, null, null,
                NOW.minus(1, ChronoUnit.HOURS), null, NOW, SessionStatus.CLOSED, 5000L, "@evil", null
        );
        ReflectionTestUtils.setField(malicious, "id", 77L);
        when(sessions.findByLotIdOrderByEntryAtAscIdAsc(1L)).thenReturn(List.of(malicious));

        String csv = new String(reportService.exportSessionsCsv(1L, null, null), StandardCharsets.UTF_8);
        assertThat(csv).contains("session_id,lot_name,plate,ticket_code");
        assertThat(csv).contains("'=1+1");
        assertThat(csv).contains("'+cmd");
        assertThat(csv).contains("'@evil");
    }

    @Test
    void overstayCheckRaisesDeduplicatedAlertsForOverstayingActiveSessions() {
        AlertRepository alertRepo = mock(AlertRepository.class);
        EventPublisher publisher = mock(EventPublisher.class);
        AlertService alertService = new AlertService(
                alertRepo, lots, sessions, publisher, Clock.fixed(NOW, ZoneId.of("UTC")), 12L
        );

        ParkingSessionEntity overdue = new ParkingSessionEntity(
                1L, "OVS123", "TKT-OVS", 1L, 1L, null,
                NOW.minus(13, ChronoUnit.HOURS), NOW.minus(13, ChronoUnit.HOURS), null,
                SessionStatus.ACTIVE, null, "SIMULATED", null
        );
        ReflectionTestUtils.setField(overdue, "id", 88L);
        when(sessions.findByStatusAndEntryAtLessThanEqual(eq(SessionStatus.ACTIVE), any()))
                .thenReturn(List.of(overdue));

        AlertEntity existing = new AlertEntity(1L, AlertType.OVERSTAY, AlertSeverity.MEDIUM, "Overstay", 88L, NOW);
        ReflectionTestUtils.setField(existing, "id", 501L);
        when(alertRepo.findFirstByLotIdAndTypeAndSessionIdAndAcknowledgedAtIsNull(1L, AlertType.OVERSTAY, 88L))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existing));
        when(alertRepo.save(any())).thenReturn(existing);

        int firstSweep = alertService.checkOverstays();
        int secondSweep = alertService.checkOverstays();
        assertThat(firstSweep).isEqualTo(1);
        assertThat(secondSweep).isZero();
        verify(alertRepo, times(1)).save(any());
    }
}
