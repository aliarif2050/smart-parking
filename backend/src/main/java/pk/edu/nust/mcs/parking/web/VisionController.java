package pk.edu.nust.mcs.parking.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pk.edu.nust.mcs.parking.application.vision.VisionImportService;
import pk.edu.nust.mcs.parking.application.vision.VisionImportService.ImportResult;
import pk.edu.nust.mcs.parking.application.vision.VisionJobService;
import pk.edu.nust.mcs.parking.application.vision.VisionJobService.ClipSlotView;
import pk.edu.nust.mcs.parking.application.vision.VisionJobService.ExportedPackage;
import pk.edu.nust.mcs.parking.application.vision.VisionJobService.SlotPolygonInput;
import pk.edu.nust.mcs.parking.application.vision.VisionJobService.VisionClipView;
import pk.edu.nust.mcs.parking.application.vision.VisionJobService.VisionJobView;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipEntity.ClipKind;
import pk.edu.nust.mcs.parking.infrastructure.security.UserPrincipal;

/**
 * Admin Vision Lab endpoints for clip upload, slot polygon calibration, Colab zip export,
 * and strict results archive import.
 */
@RestController
@RequestMapping("/api/vision/jobs")
public class VisionController {

    private final VisionJobService visionJobService;
    private final VisionImportService visionImportService;

    public VisionController(VisionJobService visionJobService, VisionImportService visionImportService) {
        this.visionJobService = visionJobService;
        this.visionImportService = visionImportService;
    }

    public record CreateJobRequest(
            @NotNull(message = "lotId is required")
            @Positive(message = "lotId must be positive")
            Long lotId,
            @Size(max = 32, message = "jobKey must be at most 32 characters")
            String jobKey) {
    }

    public record SaveClipSlotsRequest(@NotNull(message = "slots is required") List<SlotPolygonInput> slots) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VisionJobView createJob(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateJobRequest request) {
        if (principal == null) {
            throw new InsufficientAuthenticationException("Authentication required");
        }
        return visionJobService.createJob(request.lotId(), request.jobKey(), principal.getId());
    }

    @GetMapping
    public List<VisionJobView> listJobs() {
        return visionJobService.listJobs();
    }

    @GetMapping("/{id}")
    public VisionJobView getJob(@PathVariable long id) {
        return visionJobService.getJob(id);
    }

    @PostMapping(value = "/{id}/clips", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public VisionClipView addClip(
            @PathVariable long id,
            @RequestParam("clipKey") String clipKey,
            @RequestParam("kind") ClipKind kind,
            @RequestParam("scenarioStart") Instant scenarioStart,
            @RequestParam("file") MultipartFile file) throws IOException {
        try (InputStream in = file.getInputStream()) {
            return visionJobService.addClip(
                    id,
                    clipKey,
                    kind,
                    scenarioStart,
                    file.getOriginalFilename(),
                    file.getSize(),
                    in
            );
        }
    }

    @PutMapping("/{id}/clips/{key}/slots")
    public List<ClipSlotView> saveClipSlots(
            @PathVariable long id,
            @PathVariable String key,
            @Valid @RequestBody SaveClipSlotsRequest request) {
        return visionJobService.saveClipSlots(id, key, request.slots());
    }

    @GetMapping("/{id}/package")
    public ResponseEntity<byte[]> exportPackage(@PathVariable long id) {
        ExportedPackage exported = visionJobService.exportPackage(id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(exported.filename()).build().toString()
                )
                .body(exported.bytes());
    }

    @PostMapping(value = "/{id}/results", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResult importResults(
            @PathVariable long id,
            @RequestParam("file") MultipartFile file) throws IOException {
        try (InputStream in = file.getInputStream()) {
            return visionImportService.importResults(id, in, file.getSize());
        }
    }
}
