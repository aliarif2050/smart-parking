package pk.edu.nust.mcs.parking.application;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pk.edu.nust.mcs.parking.domain.analytics.CsvFormulaSanitizer;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;

/**
 * Generates formula-injection-safe CSV session reports via Apache Commons CSV (F5).
 */
@Service
public class ReportService {

    private static final String[] HEADERS = {
            "session_id", "lot_name", "plate", "ticket_code",
            "assigned_slot", "actual_slot", "entry_at", "exit_at",
            "status", "fee_paisa", "source"
    };

    private final ParkingSessionRepository sessions;
    private final ParkingLotRepository lots;
    private final SlotRepository slots;

    public ReportService(
            ParkingSessionRepository sessions,
            ParkingLotRepository lots,
            SlotRepository slots) {
        this.sessions = sessions;
        this.lots = lots;
        this.slots = slots;
    }

    /**
     * Exports filtered parking sessions to UTF-8 CSV with leading {@code =, +, -, @} formula neutralization (TC-26).
     */
    @Transactional(readOnly = true)
    public byte[] exportSessionsCsv(Long lotId, Instant from, Instant to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new IllegalArgumentException("to must not be before from");
        }
        if (lotId != null && !lots.existsById(lotId)) {
            throw new ResourceNotFoundException("Parking lot not found: " + lotId);
        }

        Map<Long, String> lotNames = lots.findAll().stream()
                .collect(Collectors.toMap(ParkingLotEntity::getId, ParkingLotEntity::getName));
        List<Long> lotIds = lotId != null ? List.of(lotId) : List.copyOf(lotNames.keySet());
        Map<Long, String> slotLabels = lotIds.isEmpty()
                ? Map.of()
                : slots.findWithSectionByLotIdIn(lotIds).stream()
                        .collect(Collectors.toMap(SlotEntity::getId, SlotEntity::label));

        List<ParkingSessionEntity> rawSessions = (lotId != null
                ? sessions.findByLotIdOrderByEntryAtAscIdAsc(lotId)
                : sessions.findAllByOrderByEntryAtAscIdAsc()).stream()
                .filter(s -> from == null || !s.getEntryAt().isBefore(from))
                .filter(s -> to == null || !s.getEntryAt().isAfter(to))
                .toList();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        CSVFormat format = CSVFormat.DEFAULT.builder().setHeader(HEADERS).build();
        // SC:REUSE - Apache Commons CSV handles RFC 4180 quoting; CsvFormulaSanitizer prevents formula injection
        // SC:TRY-RES - ensures CSVPrinter and writer flush and close cleanly
        try (OutputStreamWriter writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, format)) {
            for (ParkingSessionEntity s : rawSessions) {
                List<String> row = List.of(
                        String.valueOf(s.getId()),
                        lotNames.getOrDefault(s.getLotId(), "Lot " + s.getLotId()),
                        s.getPlate() != null ? s.getPlate() : "",
                        s.getTicketCode(),
                        slotLabels.getOrDefault(s.getAssignedSlotId(), String.valueOf(s.getAssignedSlotId())),
                        s.getActualSlotId() != null
                                ? slotLabels.getOrDefault(s.getActualSlotId(), String.valueOf(s.getActualSlotId()))
                                : "",
                        s.getEntryAt().toString(),
                        s.getExitAt() != null ? s.getExitAt().toString() : "",
                        s.getStatus().name(),
                        s.getFeePaisa() != null ? String.valueOf(s.getFeePaisa()) : "",
                        s.getSource()
                );
                printer.printRecord(CsvFormulaSanitizer.sanitizeRow(row));
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to generate CSV report", ex);
        }
        return out.toByteArray();
    }
}
