package pk.edu.nust.mcs.parking.web;

import jakarta.validation.Valid;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pk.edu.nust.mcs.parking.application.EntryService;
import pk.edu.nust.mcs.parking.application.EntryService.EntryCameraOutcome;
import pk.edu.nust.mcs.parking.application.EntryService.EntryManualOutcome;
import pk.edu.nust.mcs.parking.application.EntryService.SessionView;
import pk.edu.nust.mcs.parking.application.ExitService;
import pk.edu.nust.mcs.parking.application.ExitService.ExitCameraOutcome;
import pk.edu.nust.mcs.parking.application.ExitService.ExitManualOutcome;
import pk.edu.nust.mcs.parking.application.ExitService.ExitSessionView;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.infrastructure.qr.QrTicketGenerator;
import pk.edu.nust.mcs.parking.web.dto.ParkingDtos.EntryManualResponse;
import pk.edu.nust.mcs.parking.web.dto.ParkingDtos.ExitManualResponse;
import pk.edu.nust.mcs.parking.web.dto.ParkingDtos.ManualEntryRequest;
import pk.edu.nust.mcs.parking.web.dto.ParkingDtos.ManualExitRequest;

/**
 * Guard gate entry/exit REST endpoints supporting simulated, HTTP camera, manual plate, and QR ticket flows.
 */
@RestController
@RequestMapping("/api/gates")
public class GateController {

    private static final long MAX_GATE_IMAGE_BYTES = 5L * 1024 * 1024;

    private final EntryService entryService;
    private final ExitService exitService;
    private final QrTicketGenerator qrTicketGenerator;

    public GateController(
            EntryService entryService,
            ExitService exitService,
            QrTicketGenerator qrTicketGenerator) {
        this.entryService = entryService;
        this.exitService = exitService;
        this.qrTicketGenerator = qrTicketGenerator;
    }

    @PostMapping("/{gateId}/entry")
    public EntryCameraOutcome entryCamera(
            @PathVariable String gateId,
            @RequestParam(value = "image", required = false) MultipartFile image,
            @RequestParam(value = "simulatedPlate", required = false) String simulatedPlate,
            @RequestParam(value = "simulatedConfidence", required = false) Double simulatedConfidence)
            throws PlateRecognitionException {
        CapturedFrame frame = toCapturedFrame(gateId, image, simulatedPlate, simulatedConfidence);
        return entryService.enter(gateId, frame);
    }

    @PostMapping("/{gateId}/entry/manual")
    @ResponseStatus(HttpStatus.CREATED)
    public EntryManualResponse entryManual(
            @PathVariable String gateId,
            @Valid @RequestBody ManualEntryRequest request) {
        EntryManualOutcome outcome;
        if (request.plate() != null && !request.plate().isBlank()) {
            outcome = entryService.enter(gateId, PlateNumber.of(request.plate()));
        } else if (request.issueTicket()) {
            outcome = entryService.issueQrTicket(gateId);
        } else {
            throw new IllegalArgumentException("Either plate or issueTicket=true is required");
        }
        SessionView s = outcome.session();
        return new EntryManualResponse(
                s.id(),
                s.lotId(),
                s.plate(),
                s.ticketCode(),
                s.assignedSlotId(),
                s.assignedSlotLabel(),
                s.bookingId(),
                s.entryAt(),
                s.status(),
                s.source(),
                outcome.eventId()
        );
    }

    @PostMapping("/{gateId}/exit")
    public ExitCameraOutcome exitCamera(
            @PathVariable String gateId,
            @RequestParam(value = "image", required = false) MultipartFile image,
            @RequestParam(value = "simulatedPlate", required = false) String simulatedPlate,
            @RequestParam(value = "simulatedConfidence", required = false) Double simulatedConfidence)
            throws PlateRecognitionException {
        CapturedFrame frame = toCapturedFrame(gateId, image, simulatedPlate, simulatedConfidence);
        return exitService.exitByCamera(gateId, frame);
    }

    @PostMapping("/{gateId}/exit/manual")
    public ExitManualResponse exitManual(
            @PathVariable String gateId,
            @Valid @RequestBody ManualExitRequest request) {
        ExitManualOutcome outcome = exitService.exitManual(
                gateId,
                request.sessionId(),
                request.ticketCode(),
                request.plate()
        );
        ExitSessionView s = outcome.session();
        return new ExitManualResponse(
                s.id(),
                s.plate(),
                s.ticketCode(),
                s.entryAt(),
                s.exitAt(),
                s.durationMinutes(),
                s.tariffType(),
                s.feePaisa(),
                s.status(),
                s.barrierOpen(),
                outcome.eventId()
        );
    }

    @GetMapping(value = "/tickets/{ticketCode}/qr.png", produces = MediaType.IMAGE_PNG_VALUE)
    public byte[] ticketQr(@PathVariable String ticketCode) {
        return qrTicketGenerator.generateQrPng(ticketCode, 240, 240);
    }

    private static CapturedFrame toCapturedFrame(
            String gateId,
            MultipartFile image,
            String simulatedPlate,
            Double simulatedConfidence) {
        byte[] imageBytes = null;
        String filename = null;
        String contentType = null;
        if (image != null && !image.isEmpty()) {
            if (image.getSize() > MAX_GATE_IMAGE_BYTES) {
                throw new IllegalArgumentException("Gate image must be at most 5 MB");
            }
            try {
                imageBytes = image.getBytes();
            } catch (IOException ex) {
                throw new IllegalArgumentException("Failed to read uploaded gate image");
            }
            filename = image.getOriginalFilename();
            contentType = image.getContentType();
        }
        return new CapturedFrame(gateId, imageBytes, filename, contentType, simulatedPlate, simulatedConfidence);
    }
}
