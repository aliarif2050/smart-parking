package pk.edu.nust.mcs.parking.application.vision;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.plate.PlateFormat;
import pk.edu.nust.mcs.parking.domain.plate.PlateNormalizer;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ClipSlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ClipSlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.OccupancyReadEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.OccupancyReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipEntity.ClipKind;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobEntity.Status;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobRepository;
import pk.edu.nust.mcs.parking.infrastructure.vision.JobPackager;
import pk.edu.nust.mcs.parking.infrastructure.vision.JsonLinesReader;
import pk.edu.nust.mcs.parking.infrastructure.vision.MediaStore;
import pk.edu.nust.mcs.parking.infrastructure.vision.ResultsArchive;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Validates and imports Colab {@code results_<id>.zip} archives under Vision Schema v1:
 * archive safety, manifest version/job match, exact file SHA-256 verification, strict JSONL
 * validation, media storage, idempotent re-uploads (TC-32), and atomic persistence.
 */
@Service
public class VisionImportService {

    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");
    private static final double MIN_EMBEDDING_NORM = 1e-6;
    private static final int MAX_FAILURE_REASON_LEN = 500;

    private final VisionJobRepository jobs;
    private final VisionClipRepository clips;
    private final ClipSlotRepository clipSlots;
    private final ParkingLotRepository lots;
    private final SlotRepository slots;
    private final PlateReadRepository plateReads;
    private final VehicleFingerprintRepository fingerprints;
    private final OccupancyReadRepository occupancyReads;
    private final JsonLinesReader jsonLinesReader;
    private final MediaStore mediaStore;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final ResultsArchive resultsArchive = new ResultsArchive();

    public VisionImportService(
            VisionJobRepository jobs,
            VisionClipRepository clips,
            ClipSlotRepository clipSlots,
            ParkingLotRepository lots,
            SlotRepository slots,
            PlateReadRepository plateReads,
            VehicleFingerprintRepository fingerprints,
            OccupancyReadRepository occupancyReads,
            JsonLinesReader jsonLinesReader,
            MediaStore mediaStore,
            ObjectMapper objectMapper,
            TransactionTemplate transactionTemplate) {
        this.jobs = jobs;
        this.clips = clips;
        this.clipSlots = clipSlots;
        this.lots = lots;
        this.slots = slots;
        this.plateReads = plateReads;
        this.fingerprints = fingerprints;
        this.occupancyReads = occupancyReads;
        this.jsonLinesReader = jsonLinesReader;
        this.mediaStore = mediaStore;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
    }

    public record ImportCounts(long plateReads, long fingerprints, long occupancy) {
    }

    public record ImportResult(
            long jobId,
            String jobKey,
            Status status,
            boolean idempotent,
            String resultsSha256,
            ImportCounts counts,
            Map<String, String> versions) {
    }

    public ImportResult importResults(long jobId, InputStream zipStream, long sizeBytes) {
        JobContext initial = loadJobContext(jobId);
        if (zipStream == null || sizeBytes <= 0) {
            IllegalArgumentException ex = new IllegalArgumentException("Results zip upload must not be empty");
            markFailed(jobId, ex.getMessage());
            throw ex;
        }

        Path stagingDir = null;
        Path tempZip = null;
        try {
            stagingDir = mediaStore.createStagingDir("import-" + jobId + "-");
            tempZip = stagingDir.resolve("_upload.zip");
            String uploadSha256 = copyAndHash(zipStream, tempZip);

            // TC-32: identical SHA-256 on an already READY job is an idempotent no-op
            if (initial.job.getStatus() == Status.READY
                    && uploadSha256.equalsIgnoreCase(initial.job.getResultsSha256())) {
                return buildIdempotentResult(initial.job, initial.clipIds);
            }

            Path unpackDir = stagingDir.resolve("unpacked");
            try (InputStream in = Files.newInputStream(tempZip)) {
                resultsArchive.unpack(in, unpackDir);
            } catch (IOException ex) {
                throw new IllegalArgumentException("Invalid or unsafe results archive: " + ex.getMessage(), ex);
            }

            ParsedImport parsed = validateAndParseUnpacked(initial, unpackDir, uploadSha256);

            // Persist imported media before committing DB READY state
            for (Map.Entry<String, Path> media : parsed.mediaFiles.entrySet()) {
                mediaStore.storeImportedFile(initial.job.getJobKey(), media.getKey(), media.getValue());
            }

            persistReadyImport(jobId, initial, parsed);

            return new ImportResult(
                    initial.job.getId(),
                    initial.job.getJobKey(),
                    Status.READY,
                    false,
                    uploadSha256,
                    parsed.counts,
                    parsed.versions
            );
        } catch (RuntimeException ex) {
            markFailed(jobId, ex.getMessage());
            throw ex;
        } catch (IOException ex) {
            markFailed(jobId, ex.getMessage());
            throw new IllegalArgumentException("Failed to process results archive: " + ex.getMessage(), ex);
        } finally {
            mediaStore.deleteDirectoryQuietly(stagingDir);
        }
    }

    private JobContext loadJobContext(long jobId) {
        return transactionTemplate.execute(status -> {
            VisionJobEntity job = jobs.findById(jobId)
                    .orElseThrow(() -> new ResourceNotFoundException("Vision job not found: " + jobId));
            ParkingLotEntity lot = lots.findById(job.getLotId())
                    .orElseThrow(() -> new ResourceNotFoundException("Parking lot not found: " + job.getLotId()));
            List<VisionClipEntity> jobClips = clips.findByJobIdOrderByScenarioStartAscIdAsc(jobId);
            Map<String, VisionClipEntity> clipsByKey = new HashMap<>();
            List<Long> clipIds = new ArrayList<>();
            for (VisionClipEntity clip : jobClips) {
                clipsByKey.put(clip.getClipKey(), clip);
                clipIds.add(clip.getId());
            }
            Map<String, SlotEntity> slotsByLabel = new HashMap<>();
            for (SlotEntity slot : slots.findWithSectionByLotId(job.getLotId())) {
                slotsByLabel.put(slot.label().toUpperCase(Locale.ROOT), slot);
            }
            Map<Long, Set<Long>> declaredSlotsByClip = new HashMap<>();
            if (!clipIds.isEmpty()) {
                for (ClipSlotEntity cs : clipSlots.findByClipIdInOrderByClipIdAscSlotIdAsc(clipIds)) {
                    declaredSlotsByClip.computeIfAbsent(cs.getClipId(), k -> new HashSet<>()).add(cs.getSlotId());
                }
            }
            return new JobContext(job, lot, clipsByKey, clipIds, slotsByLabel, declaredSlotsByClip);
        });
    }

    private ImportResult buildIdempotentResult(VisionJobEntity job, List<Long> clipIds) {
        ImportCounts counts = transactionTemplate.execute(status -> {
            if (clipIds.isEmpty()) {
                return new ImportCounts(0, 0, 0);
            }
            return new ImportCounts(
                    plateReads.countByClipIdIn(clipIds),
                    fingerprints.countByClipIdIn(clipIds),
                    occupancyReads.countByClipIdIn(clipIds)
            );
        });
        Map<String, String> versions = parseVersionsOrEmpty(job.getVersions());
        return new ImportResult(
                job.getId(),
                job.getJobKey(),
                Status.READY,
                true,
                job.getResultsSha256(),
                counts,
                versions
        );
    }

    private ParsedImport validateAndParseUnpacked(JobContext ctx, Path root, String uploadSha256) throws IOException {
        Path manifestPath = root.resolve("manifest.json");
        if (!Files.isRegularFile(manifestPath)) {
            throw new IllegalArgumentException("Missing manifest.json at archive root");
        }
        JsonNode manifest;
        try {
            manifest = objectMapper.readTree(Files.readString(manifestPath));
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Malformed manifest.json: " + ex.getMessage(), ex);
        }
        if (!manifest.isObject()) {
            throw new IllegalArgumentException("manifest.json must be a JSON object");
        }
        JsonNode schemaNode = manifest.get("schema_version");
        if (schemaNode == null || !schemaNode.isIntegralNumber() || schemaNode.asInt() != JobPackager.SCHEMA_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported schema_version: " + (schemaNode != null ? schemaNode.asString("") : "missing"));
        }
        String archiveJobId = manifest.path("job_id").asString("");
        if (archiveJobId.isBlank()) {
            throw new IllegalArgumentException("manifest.json job_id is required");
        }
        if (!archiveJobId.equals(ctx.job.getJobKey())) {
            throw new IllegalTransitionException(
                    "Archive job_id '" + archiveJobId + "' does not match job '" + ctx.job.getJobKey() + "'");
        }

        Map<String, String> versions = extractVersions(manifest.get("versions"));
        Map<String, String> declaredSha = extractShaMap(manifest);

        Map<String, Path> actualFiles = collectActualFiles(root);
        for (String relPath : actualFiles.keySet()) {
            if (!declaredSha.containsKey(relPath)) {
                throw new IllegalArgumentException("Unlisted file in results archive: " + relPath);
            }
        }
        for (String required : List.of("plate_reads.jsonl", "fingerprints.jsonl", "occupancy.jsonl")) {
            if (!actualFiles.containsKey(required)) {
                throw new IllegalArgumentException("Missing required file in results archive: " + required);
            }
        }
        for (Map.Entry<String, String> entry : declaredSha.entrySet()) {
            String relPath = entry.getKey();
            String expectedHex = entry.getValue();
            Path diskFile = actualFiles.get(relPath);
            if (diskFile == null) {
                throw new IllegalArgumentException("File declared in manifest is missing: " + relPath);
            }
            if (!SHA256_PATTERN.matcher(expectedHex).matches()) {
                throw new IllegalArgumentException("Invalid SHA-256 hex digest in manifest for " + relPath);
            }
            String actualHex = sha256Hex(diskFile);
            if (!actualHex.equals(expectedHex)) {
                throw new IllegalArgumentException("Checksum mismatch for file: " + relPath);
            }
        }

        List<JsonNode> plateNodes = jsonLinesReader.read(actualFiles.get("plate_reads.jsonl"), JsonNode.class);
        List<JsonNode> fingerprintNodes = jsonLinesReader.read(actualFiles.get("fingerprints.jsonl"), JsonNode.class);
        List<JsonNode> occupancyNodes = jsonLinesReader.read(actualFiles.get("occupancy.jsonl"), JsonNode.class);

        verifyCounts(manifest.get("counts"), plateNodes.size(), fingerprintNodes.size(), occupancyNodes.size());

        List<PlateReadEntity> parsedPlateReads = parsePlateReads(ctx, plateNodes, actualFiles);
        Integer expectedDim = null;
        List<VehicleFingerprintEntity> parsedFingerprints = new ArrayList<>(fingerprintNodes.size());
        String reidModel = versions.getOrDefault("reid_model", versions.getOrDefault("reid", "openclip"));
        for (int i = 0; i < fingerprintNodes.size(); i++) {
            JsonNode row = fingerprintNodes.get(i);
            String loc = "fingerprints.jsonl at line " + (i + 1);
            VisionClipEntity clip = requireClip(ctx, row, loc, Set.of(ClipKind.ENTRY, ClipKind.EXIT));
            float[] vector = parseEmbedding(row.get("embedding"), loc, expectedDim);
            expectedDim = vector.length;
            byte[] bytes = PersistenceMapper.toBytes(new VehicleFingerprint(vector));
            parsedFingerprints.add(new VehicleFingerprintEntity(null, clip.getId(), bytes, reidModel));
        }

        List<OccupancyReadEntity> parsedOccupancy = new ArrayList<>(occupancyNodes.size());
        for (int i = 0; i < occupancyNodes.size(); i++) {
            JsonNode row = occupancyNodes.get(i);
            String loc = "occupancy.jsonl at line " + (i + 1);
            VisionClipEntity clip = requireClip(ctx, row, loc, Set.of(ClipKind.LOT));
            long tMs = requireNonNegativeLong(row, "t_ms", loc);
            String slotLabel = row.path("slot").asString("").trim().toUpperCase(Locale.ROOT);
            SlotEntity slot = ctx.slotsByLabel.get(slotLabel);
            if (slot == null) {
                throw new IllegalArgumentException(loc + ": unknown slot '" + slotLabel + "'");
            }
            Set<Long> declaredSlots = ctx.declaredSlotsByClip.getOrDefault(clip.getId(), Set.of());
            if (!declaredSlots.isEmpty() && !declaredSlots.contains(slot.getId())) {
                throw new IllegalArgumentException(loc + ": slot '" + slotLabel + "' is not calibrated on clip " + clip.getClipKey());
            }
            JsonNode occupiedNode = row.get("occupied");
            if (occupiedNode == null || !occupiedNode.isBoolean()) {
                throw new IllegalArgumentException(loc + ": occupied must be boolean");
            }
            boolean occupied = occupiedNode.asBoolean();
            double coverage = requireUnitDouble(row, "coverage", loc);
            JsonNode embNode = row.get("embedding");
            byte[] fpBytes = null;
            if (embNode != null && !embNode.isNull()) {
                float[] vector = parseEmbedding(embNode, loc, expectedDim);
                expectedDim = vector.length;
                fpBytes = PersistenceMapper.toBytes(new VehicleFingerprint(vector));
            }
            parsedOccupancy.add(new OccupancyReadEntity(clip.getId(), slot.getId(), tMs, occupied, coverage, fpBytes));
        }

        Map<String, Path> mediaFiles = new LinkedHashMap<>();
        Map<String, String> clipMediaOverrides = new HashMap<>();
        for (Map.Entry<String, Path> entry : actualFiles.entrySet()) {
            String rel = entry.getKey();
            if (rel.startsWith("crops/") || rel.startsWith("video/")) {
                mediaFiles.put(rel, entry.getValue());
                if (rel.startsWith("video/") && rel.endsWith(".mp4")) {
                    String clipKey = rel.substring("video/".length(), rel.length() - ".mp4".length());
                    if (ctx.clipsByKey.containsKey(clipKey)) {
                        clipMediaOverrides.put(clipKey, rel);
                    }
                }
            }
        }

        String versionsJson = objectMapper.writeValueAsString(versions);
        return new ParsedImport(
                uploadSha256,
                versions,
                versionsJson,
                new ImportCounts(parsedPlateReads.size(), parsedFingerprints.size(), parsedOccupancy.size()),
                parsedPlateReads,
                parsedFingerprints,
                parsedOccupancy,
                mediaFiles,
                clipMediaOverrides
        );
    }

    private void persistReadyImport(long jobId, JobContext ctx, ParsedImport parsed) {
        transactionTemplate.executeWithoutResult(status -> {
            VisionJobEntity job = jobs.findById(jobId)
                    .orElseThrow(() -> new ResourceNotFoundException("Vision job not found: " + jobId));
            if (!ctx.clipIds.isEmpty()) {
                plateReads.deleteByClipIdIn(ctx.clipIds);
                fingerprints.deleteByClipIdIn(ctx.clipIds);
                occupancyReads.deleteByClipIdIn(ctx.clipIds);
            }
            if (!parsed.plateReads.isEmpty()) {
                plateReads.saveAll(parsed.plateReads);
            }
            if (!parsed.fingerprints.isEmpty()) {
                fingerprints.saveAll(parsed.fingerprints);
            }
            if (!parsed.occupancy.isEmpty()) {
                occupancyReads.saveAll(parsed.occupancy);
            }
            if (!parsed.clipMediaOverrides.isEmpty()) {
                for (VisionClipEntity clip : clips.findByJobIdOrderByScenarioStartAscIdAsc(jobId)) {
                    String videoRel = parsed.clipMediaOverrides.get(clip.getClipKey());
                    if (videoRel != null) {
                        clip.setMediaPath(videoRel);
                        clips.save(clip);
                    }
                }
            }
            job.setStatus(Status.READY);
            job.setResultsSha256(parsed.uploadSha256);
            job.setFailureReason(null);
            job.setVersions(parsed.versionsJson);
            jobs.save(job);
        });
    }

    private void markFailed(long jobId, String reason) {
        String safeReason = (reason == null || reason.isBlank()) ? "Results import failed" : reason;
        if (safeReason.length() > MAX_FAILURE_REASON_LEN) {
            safeReason = safeReason.substring(0, MAX_FAILURE_REASON_LEN);
        }
        final String truncated = safeReason;
        transactionTemplate.executeWithoutResult(status -> jobs.findById(jobId).ifPresent(job -> {
            if (job.getStatus() != Status.READY) {
                job.setStatus(Status.FAILED);
            }
            job.setFailureReason(truncated);
            jobs.save(job);
        }));
    }

    private List<PlateReadEntity> parsePlateReads(
            JobContext ctx,
            List<JsonNode> nodes,
            Map<String, Path> actualFiles) {
        PlateFormat plateFormat = ctx.lot.getPlateFormat();
        List<PlateReadEntity> parsed = new ArrayList<>(nodes.size());
        for (int i = 0; i < nodes.size(); i++) {
            JsonNode row = nodes.get(i);
            String loc = "plate_reads.jsonl at line " + (i + 1);
            VisionClipEntity clip = requireClip(ctx, row, loc, Set.of(ClipKind.ENTRY, ClipKind.EXIT));
            long tMs = requireNonNegativeLong(row, "t_ms", loc);
            String raw = row.hasNonNull("raw")
                    ? row.get("raw").asString("")
                    : row.path("raw_text").asString("");
            if (raw.isBlank() || raw.length() > 64) {
                throw new IllegalArgumentException(loc + ": invalid raw plate text");
            }
            double confidence = requireUnitDouble(row, "confidence", loc);
            JsonNode cropNode = row.has("crop") ? row.get("crop") : row.get("crop_path");
            String cropRel = null;
            if (cropNode != null && !cropNode.isNull()) {
                cropRel = cropNode.asString("");
                if (!cropRel.startsWith("crops/") || !actualFiles.containsKey(cropRel)) {
                    throw new IllegalArgumentException(loc + ": invalid or missing crop file '" + cropRel + "'");
                }
            }
            String gate = row.hasNonNull("gate") && !row.get("gate").asString("").isBlank()
                    ? row.get("gate").asString("").trim()
                    : "gate-" + ctx.lot.getId();
            String normalised = safeNormalize(raw, plateFormat);
            Instant capturedAt = clip.getScenarioStart().plusMillis(tMs);
            parsed.add(new PlateReadEntity(
                    clip.getId(),
                    tMs,
                    cropRel,
                    gate,
                    raw.trim(),
                    normalised,
                    confidence,
                    "VISION_JOB",
                    "IMPORTED",
                    capturedAt
            ));
        }
        return parsed;
    }

    private static String safeNormalize(String raw, PlateFormat format) {
        try {
            PlateNormalizer.Result result = PlateNormalizer.normalize(raw, format);
            return result.valid() ? result.plate().value() : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static VisionClipEntity requireClip(
            JobContext ctx,
            JsonNode row,
            String loc,
            Set<ClipKind> allowedKinds) {
        String clipKey = row.path("clip").asString("");
        VisionClipEntity clip = ctx.clipsByKey.get(clipKey);
        if (clip == null) {
            throw new IllegalArgumentException(loc + ": unknown clip '" + clipKey + "'");
        }
        if (!allowedKinds.contains(clip.getKind())) {
            throw new IllegalArgumentException(loc + ": clip '" + clipKey + "' has incompatible kind " + clip.getKind());
        }
        return clip;
    }

    private static long requireNonNegativeLong(JsonNode row, String field, String loc) {
        JsonNode node = row.get(field);
        if (node == null || !node.isIntegralNumber()) {
            throw new IllegalArgumentException(loc + ": " + field + " must be an integer");
        }
        long value = node.asLong();
        if (value < 0) {
            throw new IllegalArgumentException(loc + ": " + field + " must be non-negative");
        }
        return value;
    }

    private static double requireUnitDouble(JsonNode row, String field, String loc) {
        JsonNode node = row.get(field);
        if (node == null || !node.isNumber()) {
            throw new IllegalArgumentException(loc + ": " + field + " must be a number");
        }
        double value = node.asDouble();
        if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(loc + ": " + field + " must be in [0.0, 1.0]");
        }
        return value;
    }

    private static float[] parseEmbedding(JsonNode node, String loc, Integer expectedDim) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            throw new IllegalArgumentException(loc + ": embedding must be a non-empty array");
        }
        int size = node.size();
        if (expectedDim != null && size != expectedDim) {
            throw new IllegalArgumentException(
                    loc + ": embedding dimension " + size + " does not match expected " + expectedDim);
        }
        float[] vector = new float[size];
        double normSq = 0.0;
        for (int i = 0; i < size; i++) {
            JsonNode elem = node.get(i);
            if (elem == null || !elem.isNumber()) {
                throw new IllegalArgumentException(loc + ": embedding element " + i + " must be a number");
            }
            double val = elem.asDouble();
            if (!Double.isFinite(val)) {
                throw new IllegalArgumentException(loc + ": embedding element " + i + " is non-finite");
            }
            vector[i] = (float) val;
            normSq += val * val;
        }
        if (Math.sqrt(normSq) < MIN_EMBEDDING_NORM) {
            throw new IllegalArgumentException(loc + ": embedding norm is too small");
        }
        return vector;
    }

    private static Map<String, String> extractVersions(JsonNode node) {
        if (node == null || node.isNull()) {
            return Map.of();
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("manifest.json versions must be a JSON object");
        }
        Map<String, String> out = new LinkedHashMap<>();
        node.properties().forEach(entry -> {
            if (!entry.getValue().isString()) {
                throw new IllegalArgumentException("manifest.json versions." + entry.getKey() + " must be a string");
            }
            out.put(entry.getKey(), entry.getValue().asString(""));
        });
        return Map.copyOf(out);
    }

    private static Map<String, String> extractShaMap(JsonNode manifest) {
        JsonNode shaNode = manifest.has("sha256") ? manifest.get("sha256") : manifest.get("files");
        if (shaNode == null || !shaNode.isObject()) {
            throw new IllegalArgumentException("manifest.json sha256 must be an object");
        }
        Map<String, String> map = new LinkedHashMap<>();
        shaNode.properties().forEach(entry -> {
            JsonNode val = entry.getValue();
            String hex;
            if (val.isString()) {
                hex = val.asString("");
            } else if (val.isObject() && val.has("sha256")) {
                hex = val.path("sha256").asString("");
            } else {
                throw new IllegalArgumentException("Invalid sha256 entry for " + entry.getKey());
            }
            map.put(entry.getKey(), hex.toLowerCase(Locale.ROOT));
        });
        return map;
    }

    private static void verifyCounts(JsonNode countsNode, int actualPlateReads, int actualFingerprints, int actualOccupancy) {
        if (countsNode == null || !countsNode.isObject()) {
            throw new IllegalArgumentException("manifest.json counts must be an object");
        }
        checkCount(countsNode, "plate_reads", actualPlateReads);
        checkCount(countsNode, "fingerprints", actualFingerprints);
        checkCount(countsNode, "occupancy", actualOccupancy);
    }

    private static void checkCount(JsonNode countsNode, String field, int actual) {
        JsonNode declared = countsNode.get(field);
        if (declared == null || !declared.isIntegralNumber() || declared.asInt() != actual) {
            throw new IllegalArgumentException(
                    "manifest.json counts." + field + " (" + (declared != null ? declared.asString("missing") : "missing")
                            + ") does not match actual record count " + actual);
        }
    }

    private static Map<String, Path> collectActualFiles(Path root) throws IOException {
        Map<String, Path> files = new LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile).forEach(path -> {
                String rel = root.relativize(path).toString().replace('\\', '/');
                if (!"manifest.json".equals(rel)) {
                    files.put(rel, path);
                }
            });
        }
        return files;
    }

    private Map<String, String> parseVersionsOrEmpty(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        return objectMapper.readValue(raw, new TypeReference<>() {
        });
    }

    private static String copyAndHash(InputStream in, Path target) throws IOException {
        MessageDigest digest = sha256Digest();
        try (DigestInputStream din = new DigestInputStream(in, digest)) {
            Files.copy(din, target);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String sha256Hex(Path file) throws IOException {
        MessageDigest digest = sha256Digest();
        byte[] buf = new byte[8192];
        try (InputStream in = Files.newInputStream(file)) {
            for (int n; (n = in.read(buf)) > 0; ) {
                digest.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private record JobContext(
            VisionJobEntity job,
            ParkingLotEntity lot,
            Map<String, VisionClipEntity> clipsByKey,
            List<Long> clipIds,
            Map<String, SlotEntity> slotsByLabel,
            Map<Long, Set<Long>> declaredSlotsByClip) {
    }

    private record ParsedImport(
            String uploadSha256,
            Map<String, String> versions,
            String versionsJson,
            ImportCounts counts,
            List<PlateReadEntity> plateReads,
            List<VehicleFingerprintEntity> fingerprints,
            List<OccupancyReadEntity> occupancy,
            Map<String, Path> mediaFiles,
            Map<String, String> clipMediaOverrides) {
    }
}
