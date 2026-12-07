package pk.edu.nust.mcs.parking.infrastructure.vision;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Component;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;

/**
 * Manages persisted clip videos and imported plate crops under {@code parking.media.root},
 * blocking directory-traversal escapes outside the job folder.
 */
@Component
public class MediaStore {

    private final Path mediaRoot;

    public MediaStore(@Value("${parking.media.root:./media}") String mediaRootDir) {
        this.mediaRoot = Path.of(mediaRootDir).toAbsolutePath().normalize();
    }

    public Path root() {
        return mediaRoot;
    }

    public String storeClip(String jobKey, String clipKey, String extension, InputStream content) throws IOException {
        String safeExt = (extension == null || extension.isBlank()) ? "mp4" : extension.replaceAll("[^a-zA-Z0-9]", "");
        if (safeExt.isBlank()) {
            safeExt = "mp4";
        }
        String relative = "clips/" + clipKey + "." + safeExt.toLowerCase(java.util.Locale.ROOT);
        Path target = resolveUnderJob(jobKey, relative);
        Files.createDirectories(target.getParent());
        Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        return relative;
    }

    public void storeImportedFile(String jobKey, String relativePath, Path sourceFile) throws IOException {
        Path target = resolveUnderJob(jobKey, relativePath);
        Files.createDirectories(target.getParent());
        Files.copy(sourceFile, target, StandardCopyOption.REPLACE_EXISTING);
    }

    public Path resolveUnderJob(String jobKey, String relativePath) {
        if (jobKey == null || jobKey.isBlank() || jobKey.contains("..") || jobKey.contains("/") || jobKey.contains("\\")) {
            throw new IllegalArgumentException("Invalid jobKey");
        }
        if (relativePath == null || relativePath.isBlank() || relativePath.contains("\\") || relativePath.contains(":")) {
            throw new IllegalArgumentException("Invalid media relative path");
        }
        Path jobRoot = mediaRoot.resolve(jobKey).normalize();
        if (!jobRoot.startsWith(mediaRoot)) {
            throw new IllegalArgumentException("Unsafe job media directory");
        }
        Path resolved = jobRoot.resolve(relativePath).normalize();
        if (!resolved.startsWith(jobRoot) || resolved.equals(jobRoot)) {
            throw new IllegalArgumentException("Path traversal blocked");
        }
        return resolved;
    }

    public Resource loadAsResource(String jobKey, String relativePath) {
        Path path = resolveUnderJob(jobKey, relativePath);
        if (!Files.isRegularFile(path)) {
            throw new ResourceNotFoundException("Media file not found: " + jobKey + "/" + relativePath);
        }
        try {
            Resource resource = new UrlResource(path.toUri());
            if (!resource.exists() || !resource.isReadable()) {
                throw new ResourceNotFoundException("Media file unreadable: " + jobKey + "/" + relativePath);
            }
            return resource;
        } catch (MalformedURLException ex) {
            throw new ResourceNotFoundException("Invalid media path");
        }
    }

    public Path createStagingDir(String prefix) throws IOException {
        Files.createDirectories(mediaRoot);
        return Files.createTempDirectory(mediaRoot, prefix);
    }

    public void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // best effort temp cleanup
                }
            });
        } catch (IOException ignored) {
            // best effort temp cleanup
        }
    }
}
