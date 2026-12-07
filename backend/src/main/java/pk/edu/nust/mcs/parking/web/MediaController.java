package pk.edu.nust.mcs.parking.web;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.HandlerMapping;
import pk.edu.nust.mcs.parking.infrastructure.vision.MediaStore;

/**
 * Authenticated ({@code GUARD}/{@code ADMIN}) media controller serving imported video clips and
 * plate crops with HTTP byte-range support (TC-41).
 */
@RestController
public class MediaController {

    private static final long MAX_RANGE_CHUNK_BYTES = 1024L * 1024L;

    private final MediaStore mediaStore;

    public MediaController(MediaStore mediaStore) {
        this.mediaStore = mediaStore;
    }

    @GetMapping("/media/{jobKey}/**")
    public ResponseEntity<Object> serveMedia(
            @PathVariable String jobKey,
            @RequestHeader HttpHeaders requestHeaders,
            HttpServletRequest request) throws IOException {
        String fullPath = (String) request.getAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE);
        if (fullPath == null) {
            fullPath = request.getRequestURI();
        }
        String prefix = "/media/" + jobKey + "/";
        if (!fullPath.startsWith(prefix) || fullPath.length() <= prefix.length()) {
            throw new IllegalArgumentException("Invalid media path");
        }
        String relativePath = fullPath.substring(prefix.length());

        Resource resource = mediaStore.loadAsResource(jobKey, relativePath);
        MediaType mediaType = MediaTypeFactory.getMediaType(resource)
                .orElse(MediaType.APPLICATION_OCTET_STREAM);

        List<HttpRange> ranges = requestHeaders.getRange();
        if (ranges.isEmpty()) {
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                    .contentLength(resource.contentLength())
                    .body(resource);
        }

        long contentLength = resource.contentLength();
        HttpRange firstRange = ranges.get(0);
        long start = firstRange.getRangeStart(contentLength);
        long requestedEnd = firstRange.getRangeEnd(contentLength);
        if (start >= contentLength || requestedEnd < start) {
            return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                    .header(HttpHeaders.CONTENT_RANGE, "bytes */" + contentLength)
                    .build();
        }
        long clampedEnd = Math.min(requestedEnd, start + MAX_RANGE_CHUNK_BYTES - 1);
        int length = (int) (clampedEnd - start + 1);
        byte[] slice;
        // SC:TRY-RES - closes media InputStream cleanly after reading bounded range chunk
        try (InputStream in = resource.getInputStream()) {
            in.skipNBytes(start);
            slice = in.readNBytes(length);
        }
        long actualEnd = start + slice.length - 1;
        return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                .contentType(mediaType)
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + actualEnd + "/" + contentLength)
                .contentLength(slice.length)
                .body(slice);
    }
}
