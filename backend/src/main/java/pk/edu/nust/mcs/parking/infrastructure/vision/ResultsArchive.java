package pk.edu.nust.mcs.parking.infrastructure.vision;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Unpacks an untrusted Colab {@code results_<id>.zip} safely into a target directory,
 * blocking zip-slip path traversal, excessive file counts, and oversized payloads (TC-33).
 */
public final class ResultsArchive {

    public static final int MAX_FILES = 5_000;
    public static final long DEFAULT_MAX_BYTES = 500L * 1024L * 1024L;

    private final long maxBytes;

    public ResultsArchive() {
        this(DEFAULT_MAX_BYTES);
    }

    public ResultsArchive(long maxBytes) {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        this.maxBytes = maxBytes;
    }

    /**
     * requires: source and target are non-null
     * effects:  extracts zip entries strictly beneath {@code target}; throws {@link IOException} on unsafe entry
     */
    public int unpack(InputStream source, Path target) throws IOException {
        if (source == null || target == null) {
            throw new IllegalArgumentException("source and target are required");
        }
        Path root = target.toAbsolutePath().normalize();
        Files.createDirectories(root);
        long total = 0;
        int files = 0;
        byte[] buffer = new byte[8192];
        // SC:TRY-RES - guarantees ZipInputStream closes even when an unsafe entry aborts extraction
        try (ZipInputStream zip = new ZipInputStream(source)) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                String entryName = e.getName();
                if (entryName == null || entryName.isBlank()
                        || entryName.contains(":") || entryName.contains("\\") || entryName.startsWith("/")) {
                    throw new IOException("unsafe path in zip: " + entryName);
                }
                Path file = root.resolve(entryName).normalize();
                if (!file.startsWith(root) || file.equals(root)) {
                    throw new IOException("unsafe path in zip");
                }
                if (e.isDirectory()) {
                    Files.createDirectories(file);
                    continue;
                }
                if (++files > MAX_FILES) {
                    throw new IOException("too many files in zip");
                }
                Files.createDirectories(file.getParent());
                try (OutputStream out = Files.newOutputStream(file)) {
                    for (int n; (n = zip.read(buffer)) > 0; ) {
                        // SC:CAST-WIDEN - int byte count widened to long so cumulative archive size cannot overflow
                        total += n;
                        if (total > maxBytes) {
                            throw new IOException("zip is too large");
                        }
                        out.write(buffer, 0, n);
                    }
                }
            }
        }
        return files;
    }
}
