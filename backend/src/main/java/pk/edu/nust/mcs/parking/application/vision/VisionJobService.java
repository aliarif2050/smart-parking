package pk.edu.nust.mcs.parking.application.vision;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pk.edu.nust.mcs.parking.domain.error.DuplicateResourceException;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ClipSlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ClipSlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipEntity.ClipKind;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobEntity.Status;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobRepository;
import pk.edu.nust.mcs.parking.infrastructure.vision.JobPackager;
import pk.edu.nust.mcs.parking.infrastructure.vision.JobPackager.JobClipDescriptor;
import pk.edu.nust.mcs.parking.infrastructure.vision.JobPackager.JobSlotDescriptor;
import pk.edu.nust.mcs.parking.infrastructure.vision.MediaStore;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Application service managing Vision Lab jobs, clip uploads, normalized slot polygon
 * calibration, and Colab {@code job_<id>.zip} export packaging.
 */
@Service
public class VisionJobService {

    private static final Pattern JOB_KEY_PATTERN = Pattern.compile("^[a-z0-9_]{1,32}$");
    private static final Pattern CLIP_KEY_PATTERN = Pattern.compile("^[a-z0-9_]{1,40}$");
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("mp4", "mov", "webm", "mkv", "avi", "jpg", "jpeg", "png");
    private static final double MIN_AREA_TWICE = 1e-6;
    private static final double CROSS_EPSILON = 1e-9;

    private final VisionJobRepository jobs;
    private final VisionClipRepository clips;
    private final ClipSlotRepository clipSlots;
    private final ParkingLotRepository lots;
    private final SlotRepository slots;
    private final MediaStore mediaStore;
    private final JobPackager jobPackager;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public VisionJobService(
            VisionJobRepository jobs,
            VisionClipRepository clips,
            ClipSlotRepository clipSlots,
            ParkingLotRepository lots,
            SlotRepository slots,
            MediaStore mediaStore,
            JobPackager jobPackager,
            ObjectMapper objectMapper,
            Clock clock) {
        this.jobs = jobs;
        this.clips = clips;
        this.clipSlots = clipSlots;
        this.lots = lots;
        this.slots = slots;
        this.mediaStore = mediaStore;
        this.jobPackager = jobPackager;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public record ClipSlotView(String slot, List<List<Double>> polygon) {
    }

    public record VisionClipView(
            long id,
            String clipKey,
            ClipKind kind,
            Instant scenarioStart,
            String previewUrl,
            List<ClipSlotView> slots) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record VisionJobView(
            long id,
            String jobKey,
            long lotId,
            Status status,
            Instant createdAt,
            String resultsSha256,
            String failureReason,
            Map<String, String> versions,
            List<VisionClipView> clips) {
    }

    public record SlotPolygonInput(String slot, List<List<Double>> polygon) {
    }

    public record ExportedPackage(String filename, byte[] bytes) {
    }

    @Transactional
    public VisionJobView createJob(Long lotId, String requestedJobKey, long createdByUserId) {
        if (lotId == null || !lots.existsById(lotId)) {
            throw new ResourceNotFoundException("Parking lot not found: " + lotId);
        }
        String jobKey;
        if (requestedJobKey != null && !requestedJobKey.isBlank()) {
            jobKey = requestedJobKey.trim();
            if (!JOB_KEY_PATTERN.matcher(jobKey).matches()) {
                throw new IllegalArgumentException("jobKey must match ^[a-z0-9_]{1,32}$");
            }
            if (jobs.existsByJobKey(jobKey)) {
                throw new DuplicateResourceException("Vision job key already exists: " + jobKey);
            }
        } else {
            jobKey = generateUniqueJobKey();
        }
        VisionJobEntity entity = new VisionJobEntity(
                jobKey,
                lotId,
                Status.DRAFT,
                createdByUserId,
                Instant.now(clock)
        );
        VisionJobEntity saved = jobs.save(entity);
        return toJobView(saved);
    }

    @Transactional(readOnly = true)
    public List<VisionJobView> listJobs() {
        return jobs.findAllByOrderByCreatedAtDescIdDesc().stream()
                .map(this::toJobView)
                .toList();
    }

    @Transactional(readOnly = true)
    public VisionJobView getJob(long jobId) {
        VisionJobEntity job = jobs.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Vision job not found: " + jobId));
        return toJobView(job);
    }

    @Transactional
    public VisionClipView addClip(
            long jobId,
            String clipKey,
            ClipKind kind,
            Instant scenarioStart,
            String originalFilename,
            long sizeBytes,
            InputStream content) {
        VisionJobEntity job = jobs.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Vision job not found: " + jobId));
        if (clipKey == null || !CLIP_KEY_PATTERN.matcher(clipKey.trim()).matches()) {
            throw new IllegalArgumentException("clipKey must match ^[a-z0-9_]{1,40}$");
        }
        String trimmedKey = clipKey.trim();
        if (kind == null) {
            throw new IllegalArgumentException("clip kind is required");
        }
        if (scenarioStart == null) {
            throw new IllegalArgumentException("scenarioStart is required");
        }
        if (content == null || sizeBytes <= 0) {
            throw new IllegalArgumentException("clip media file must not be empty");
        }
        if (clips.existsByJobIdAndClipKey(jobId, trimmedKey)) {
            throw new DuplicateResourceException("Clip key already exists in job: " + trimmedKey);
        }
        String extension = extractSafeExtension(originalFilename);
        String mediaPath;
        try {
            mediaPath = mediaStore.storeClip(job.getJobKey(), trimmedKey, extension, content);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to persist clip media", ex);
        }
        VisionClipEntity saved = clips.save(new VisionClipEntity(
                jobId,
                trimmedKey,
                kind,
                scenarioStart,
                mediaPath
        ));
        return new VisionClipView(
                saved.getId(),
                saved.getClipKey(),
                saved.getKind(),
                saved.getScenarioStart(),
                previewUrl(job.getJobKey(), saved.getMediaPath()),
                List.of()
        );
    }

    @Transactional
    public List<ClipSlotView> saveClipSlots(long jobId, String clipKey, List<SlotPolygonInput> slotInputs) {
        VisionJobEntity job = jobs.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Vision job not found: " + jobId));
        VisionClipEntity clip = clips.findByJobIdAndClipKey(jobId, clipKey)
                .orElseThrow(() -> new ResourceNotFoundException("Clip not found: " + clipKey));
        if (clip.getKind() != ClipKind.LOT) {
            throw new IllegalArgumentException("Slot polygon calibration is supported only on LOT clips");
        }
        if (slotInputs == null) {
            throw new IllegalArgumentException("slots list is required");
        }

        Map<String, SlotEntity> slotsByLabel = new HashMap<>();
        for (SlotEntity slot : slots.findWithSectionByLotId(job.getLotId())) {
            slotsByLabel.put(slot.label().toUpperCase(Locale.ROOT), slot);
        }

        Set<Long> seenSlotIds = new HashSet<>();
        List<ClipSlotEntity> entitiesToSave = new ArrayList<>();
        List<ClipSlotView> views = new ArrayList<>();

        for (SlotPolygonInput input : slotInputs) {
            if (input == null || input.slot() == null || input.slot().isBlank()) {
                throw new IllegalArgumentException("slot label is required");
            }
            String normalizedLabel = input.slot().trim().toUpperCase(Locale.ROOT);
            SlotEntity slotEntity = slotsByLabel.get(normalizedLabel);
            if (slotEntity == null) {
                throw new IllegalArgumentException("Unknown slot " + input.slot() + " for lot " + job.getLotId());
            }
            if (!seenSlotIds.add(slotEntity.getId())) {
                throw new IllegalArgumentException("Duplicate slot polygon entry for " + slotEntity.label());
            }
            List<List<Double>> validated = validatePolygon(slotEntity.label(), input.polygon());
            String json = objectMapper.writeValueAsString(validated);
            entitiesToSave.add(new ClipSlotEntity(clip.getId(), slotEntity.getId(), json));
            views.add(new ClipSlotView(slotEntity.label(), validated));
        }

        clipSlots.deleteByClipId(clip.getId());
        clipSlots.flush();
        clipSlots.saveAll(entitiesToSave);
        return List.copyOf(views);
    }

    @Transactional
    public ExportedPackage exportPackage(long jobId) {
        VisionJobEntity job = jobs.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Vision job not found: " + jobId));
        List<VisionClipEntity> jobClips = clips.findByJobIdOrderByScenarioStartAscIdAsc(jobId);
        if (jobClips.isEmpty()) {
            throw new IllegalArgumentException("Add at least one clip before exporting job package");
        }

        Map<Long, String> slotLabels = new HashMap<>();
        for (SlotEntity slot : slots.findWithSectionByLotId(job.getLotId())) {
            slotLabels.put(slot.getId(), slot.label());
        }
        Map<Long, List<JobSlotDescriptor>> slotsByClip = new HashMap<>();
        List<Long> clipIds = jobClips.stream().map(VisionClipEntity::getId).toList();
        for (ClipSlotEntity cs : clipSlots.findByClipIdInOrderByClipIdAscSlotIdAsc(clipIds)) {
            String label = slotLabels.getOrDefault(cs.getSlotId(), "SLOT-" + cs.getSlotId());
            List<List<Double>> poly = parsePolygon(cs.getPolygon());
            slotsByClip.computeIfAbsent(cs.getClipId(), k -> new ArrayList<>())
                    .add(new JobSlotDescriptor(label, poly));
        }

        List<JobClipDescriptor> descriptors = new ArrayList<>();
        for (VisionClipEntity clip : jobClips) {
            List<JobSlotDescriptor> clipSlotList = clip.getKind() == ClipKind.LOT
                    ? List.copyOf(slotsByClip.getOrDefault(clip.getId(), List.of()))
                    : null;
            descriptors.add(new JobClipDescriptor(
                    clip.getClipKey(),
                    clip.getKind().name(),
                    clip.getMediaPath(),
                    clipSlotList
            ));
        }

        byte[] zipBytes;
        try {
            zipBytes = jobPackager.buildZip(job.getJobKey(), descriptors);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build job export archive", ex);
        }

        if (job.getStatus() == Status.DRAFT || job.getStatus() == Status.FAILED) {
            job.setStatus(Status.EXPORTED);
            job.setFailureReason(null);
            jobs.save(job);
        }
        return new ExportedPackage("job_" + job.getJobKey() + ".zip", zipBytes);
    }

    private VisionJobView toJobView(VisionJobEntity job) {
        List<VisionClipEntity> jobClips = clips.findByJobIdOrderByScenarioStartAscIdAsc(job.getId());
        Map<Long, String> slotLabels = new HashMap<>();
        for (SlotEntity slot : slots.findWithSectionByLotId(job.getLotId())) {
            slotLabels.put(slot.getId(), slot.label());
        }

        Map<Long, List<ClipSlotView>> slotsByClip = new HashMap<>();
        if (!jobClips.isEmpty()) {
            List<Long> clipIds = jobClips.stream().map(VisionClipEntity::getId).toList();
            for (ClipSlotEntity cs : clipSlots.findByClipIdInOrderByClipIdAscSlotIdAsc(clipIds)) {
                String label = slotLabels.getOrDefault(cs.getSlotId(), "SLOT-" + cs.getSlotId());
                slotsByClip.computeIfAbsent(cs.getClipId(), k -> new ArrayList<>())
                        .add(new ClipSlotView(label, parsePolygon(cs.getPolygon())));
            }
        }

        List<VisionClipView> clipViews = jobClips.stream()
                .map(c -> new VisionClipView(
                        c.getId(),
                        c.getClipKey(),
                        c.getKind(),
                        c.getScenarioStart(),
                        previewUrl(job.getJobKey(), c.getMediaPath()),
                        List.copyOf(slotsByClip.getOrDefault(c.getId(), List.of()))
                ))
                .toList();

        return new VisionJobView(
                job.getId(),
                job.getJobKey(),
                job.getLotId(),
                job.getStatus(),
                job.getCreatedAt(),
                job.getResultsSha256(),
                job.getFailureReason(),
                parseVersions(job.getVersions()),
                clipViews
        );
    }

    private Map<String, String> parseVersions(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return null;
        }
        return objectMapper.readValue(rawJson, new TypeReference<>() {
        });
    }

    private List<List<Double>> parsePolygon(String rawJson) {
        return objectMapper.readValue(rawJson, new TypeReference<>() {
        });
    }

    private String generateUniqueJobKey() {
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            if (!jobs.existsByJobKey(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to generate unique job key");
    }

    private static String extractSafeExtension(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "mp4";
        }
        String name = originalFilename.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "mp4";
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new IllegalArgumentException("Unsupported clip media extension: ." + ext);
        }
        return ext;
    }

    private static String previewUrl(String jobKey, String mediaPath) {
        return "/media/" + jobKey + "/" + mediaPath;
    }

    static List<List<Double>> validatePolygon(String slotLabel, List<List<Double>> raw) {
        if (raw == null || raw.size() < 3 || raw.size() > 32) {
            throw new IllegalArgumentException("Polygon for slot " + slotLabel + " must contain 3 to 32 points");
        }
        List<List<Double>> clean = new ArrayList<>(raw.size());
        for (List<Double> point : raw) {
            if (point == null || point.size() != 2 || point.get(0) == null || point.get(1) == null) {
                throw new IllegalArgumentException("Each polygon vertex for slot " + slotLabel + " must have [x, y]");
            }
            double x = point.get(0);
            double y = point.get(1);
            if (!Double.isFinite(x) || !Double.isFinite(y) || x < 0.0 || x > 1.0 || y < 0.0 || y > 1.0) {
                throw new IllegalArgumentException("Polygon coordinates for slot " + slotLabel + " must be in [0.0, 1.0]");
            }
            clean.add(List.of(x, y));
        }

        int n = clean.size();
        double twiceArea = 0.0;
        for (int i = 0; i < n; i++) {
            List<Double> a = clean.get(i);
            List<Double> b = clean.get((i + 1) % n);
            twiceArea += a.get(0) * b.get(1) - b.get(0) * a.get(1);
        }
        if (Math.abs(twiceArea) < MIN_AREA_TWICE) {
            throw new IllegalArgumentException("Polygon for slot " + slotLabel + " must have positive area");
        }

        int windingSign = 0;
        for (int i = 0; i < n; i++) {
            List<Double> p0 = clean.get(i);
            List<Double> p1 = clean.get((i + 1) % n);
            List<Double> p2 = clean.get((i + 2) % n);
            double cross = (p1.get(0) - p0.get(0)) * (p2.get(1) - p1.get(1))
                    - (p1.get(1) - p0.get(1)) * (p2.get(0) - p1.get(0));
            if (Math.abs(cross) > CROSS_EPSILON) {
                int currentSign = cross > 0.0 ? 1 : -1;
                if (windingSign == 0) {
                    windingSign = currentSign;
                } else if (windingSign != currentSign) {
                    throw new IllegalArgumentException("Polygon for slot " + slotLabel + " must be convex");
                }
            }
        }
        if (windingSign == 0) {
            throw new IllegalArgumentException("Polygon for slot " + slotLabel + " must have positive area");
        }
        return List.copyOf(clean);
    }
}
