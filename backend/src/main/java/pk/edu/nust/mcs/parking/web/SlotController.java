package pk.edu.nust.mcs.parking.web;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.SlotService;
import pk.edu.nust.mcs.parking.application.SlotService.ObservationOutcome;
import pk.edu.nust.mcs.parking.application.SlotService.RelocateOutcome;
import pk.edu.nust.mcs.parking.web.dto.ParkingDtos.ObservationRequest;
import pk.edu.nust.mcs.parking.web.dto.ParkingDtos.RelocateRequest;

/**
 * Endpoints for overhead slot occupancy observations and manual guard session relocation.
 */
@RestController
public class SlotController {

    private final SlotService slotService;

    public SlotController(SlotService slotService) {
        this.slotService = slotService;
    }

    @PostMapping("/api/slots/{id}/observations")
    public ObservationOutcome recordObservation(
            @PathVariable long id,
            @Valid @RequestBody ObservationRequest request) {
        return slotService.recordObservation(
                id,
                request.occupied(),
                request.coverage(),
                request.observedAt(),
                request.embedding(),
                request.source()
        );
    }

    @PostMapping("/api/sessions/{id}/relocate")
    public RelocateOutcome relocateSession(
            @PathVariable long id,
            @Valid @RequestBody RelocateRequest request) {
        return slotService.relocateSession(id, request.actualSlotId(), request.reason());
    }
}
