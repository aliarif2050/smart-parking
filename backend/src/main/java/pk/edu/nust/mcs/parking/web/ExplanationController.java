package pk.edu.nust.mcs.parking.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.ExplanationService;
import pk.edu.nust.mcs.parking.application.ExplanationService.ExplanationView;

/**
 * Exposes persisted Java decision explanations for the Live Monitor "Why?" panel.
 */
@RestController
@RequestMapping("/api/events")
public class ExplanationController {

    private final ExplanationService explanationService;

    public ExplanationController(ExplanationService explanationService) {
        this.explanationService = explanationService;
    }

    @GetMapping("/{id}/explanation")
    public ExplanationView getExplanation(@PathVariable long id) {
        return explanationService.getExplanation(id);
    }
}
