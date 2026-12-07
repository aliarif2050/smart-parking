package pk.edu.nust.mcs.parking.web;

import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.LotQueryService;
import pk.edu.nust.mcs.parking.application.LotQueryService.LotAvailabilityView;
import pk.edu.nust.mcs.parking.application.LotQueryService.LotSlotsView;
import pk.edu.nust.mcs.parking.application.LotQueryService.LotSummaryView;

/**
 * Public lot overview/availability endpoints and staff slot-grid inspection endpoint.
 */
@RestController
@RequestMapping("/api/lots")
public class LotController {

    private final LotQueryService lotQueryService;

    public LotController(LotQueryService lotQueryService) {
        this.lotQueryService = lotQueryService;
    }

    @GetMapping
    public List<LotSummaryView> listLots() {
        return lotQueryService.listLots();
    }

    @GetMapping("/{id}/availability")
    public LotAvailabilityView availability(
            @PathVariable long id,
            @RequestParam(required = false) Instant startAt,
            @RequestParam(required = false) Instant endAt) {
        return lotQueryService.getAvailability(id, startAt, endAt);
    }

    @GetMapping("/{id}/slots")
    public LotSlotsView lotSlots(@PathVariable long id) {
        return lotQueryService.getLotSlots(id);
    }
}
