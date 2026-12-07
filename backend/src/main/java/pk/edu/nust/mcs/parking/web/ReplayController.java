package pk.edu.nust.mcs.parking.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.replay.ReplayEngine;
import pk.edu.nust.mcs.parking.application.replay.ReplayEngine.ReplayRunView;

/**
 * Admin scenario replay control endpoints backed by {@link ReplayEngine}.
 */
@RestController
@RequestMapping("/api/replay-runs")
public class ReplayController {

    private final ReplayEngine replayEngine;

    public ReplayController(ReplayEngine replayEngine) {
        this.replayEngine = replayEngine;
    }

    public record StartReplayRequest(
            @NotNull(message = "jobId is required")
            @Positive(message = "jobId must be positive")
            Long jobId,
            Double speed) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ReplayRunView start(@Valid @RequestBody StartReplayRequest request) {
        return replayEngine.start(request.jobId(), request.speed());
    }

    @GetMapping("/{id}")
    public ReplayRunView getRun(@PathVariable long id) {
        return replayEngine.getRun(id);
    }

    @PostMapping("/{id}/pause")
    public ReplayRunView pause(@PathVariable long id) {
        return replayEngine.pause(id);
    }

    @PostMapping("/{id}/resume")
    public ReplayRunView resume(@PathVariable long id) {
        return replayEngine.resume(id);
    }

    @PostMapping("/{id}/restart")
    public ReplayRunView restart(@PathVariable long id) {
        return replayEngine.restart(id);
    }

    @PostMapping("/{id}/stop")
    public ReplayRunView stop(@PathVariable long id) {
        return replayEngine.stop(id);
    }
}
