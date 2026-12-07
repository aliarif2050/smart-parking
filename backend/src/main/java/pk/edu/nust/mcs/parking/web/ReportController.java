package pk.edu.nust.mcs.parking.web;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.ReportService;

/**
 * Admin CSV report export endpoint (F5).
 */
@RestController
@RequestMapping("/api/admin/reports")
public class ReportController {

    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/sessions.csv")
    public ResponseEntity<byte[]> exportSessionsCsv(
            @RequestParam(required = false) Long lotId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        byte[] csvBytes = reportService.exportSessionsCsv(lotId, from, to);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(ContentDisposition.attachment().filename("sessions.csv").build());
        return ResponseEntity.ok().headers(headers).body(csvBytes);
    }
}
