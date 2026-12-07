package pk.edu.nust.mcs.parking.infrastructure.vision;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Packages a {@code job_<id>.zip} archive containing {@code job.json} ({@code schema_version: 1})
 * and clip media files for offline Colab GPU processing.
 */
@Component
public class JobPackager {

    public static final int SCHEMA_VERSION = 1;

    private final ObjectMapper objectMapper;
    private final MediaStore mediaStore;

    public JobPackager(ObjectMapper objectMapper, MediaStore mediaStore) {
        this.objectMapper = objectMapper;
        this.mediaStore = mediaStore;
    }

    public record JobSlotDescriptor(String slot, List<List<Double>> polygon) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record JobClipDescriptor(String id, String kind, String file, List<JobSlotDescriptor> slots) {
    }

    public record JobManifest(int schema_version, String job_id, List<JobClipDescriptor> clips) {
    }

    public byte[] buildZip(String jobKey, List<JobClipDescriptor> clips) throws IOException {
        JobManifest manifest = new JobManifest(SCHEMA_VERSION, jobKey, clips);
        byte[] jobJsonBytes = objectMapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(manifest)
                .getBytes(StandardCharsets.UTF_8);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // SC:TRY-RES - ensures ZipOutputStream finishes central directory cleanly
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("job.json"));
            zip.write(jobJsonBytes);
            zip.closeEntry();

            for (JobClipDescriptor clip : clips) {
                Path mediaFile = mediaStore.resolveUnderJob(jobKey, clip.file());
                if (Files.isRegularFile(mediaFile)) {
                    zip.putNextEntry(new ZipEntry(clip.file()));
                    Files.copy(mediaFile, zip);
                    zip.closeEntry();
                }
            }
        }
        return out.toByteArray();
    }
}
