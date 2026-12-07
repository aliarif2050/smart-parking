package pk.edu.nust.mcs.parking.infrastructure.inference;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.PlateRecognizer;
import pk.edu.nust.mcs.parking.application.port.RecognizedRead;
import pk.edu.nust.mcs.parking.application.replay.ReplayContext;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * HTTP adapter invoking the optional local FastAPI plate recognizer ({@code POST /v1/plates/read})
 * with strict 2-second connect and 15-second read timeouts.
 */
@Component
@ConditionalOnProperty(name = "parking.vision.mode", havingValue = "http")
public class HttpPlateRecognizer implements PlateRecognizer {

    public static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    public static final Duration READ_TIMEOUT = Duration.ofSeconds(15);

    private final URI endpoint;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final Duration readTimeout;

    @Autowired
    public HttpPlateRecognizer(
            @Value("${parking.vision.http-url:http://localhost:8000}") String baseUrl,
            ObjectMapper objectMapper) {
        this(
                baseUrl,
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(CONNECT_TIMEOUT)
                        .build(),
                objectMapper,
                READ_TIMEOUT
        );
    }

    public HttpPlateRecognizer(
            String baseUrl,
            HttpClient httpClient,
            ObjectMapper objectMapper,
            Duration readTimeout) {
        String normalizedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.endpoint = URI.create(normalizedBase + "/v1/plates/read");
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.readTimeout = readTimeout;
    }

    // SC:POLY - HTTP adapter interchangeable with SimulatedPlateRecognizer behind PlateRecognizer port
    @Override
    public List<RecognizedRead> recognize(CapturedFrame frame) throws PlateRecognitionException {
        if (frame == null) {
            throw new IllegalArgumentException("frame must not be null");
        }
        ReplayContext replayContext = ReplayContext.current();
        if (replayContext != null) {
            return replayContext.recognize(frame);
        }
        byte[] imageBytes = frame.imageBytes();
        if (imageBytes == null || imageBytes.length == 0) {
            throw new IllegalArgumentException("image is required when parking.vision.mode=http");
        }

        String boundary = "----SmartParkingBoundary" + UUID.randomUUID().toString().replace("-", "");
        byte[] multipartBody = buildMultipartBody(
                boundary,
                frame.filename() != null && !frame.filename().isBlank() ? frame.filename() : "plate.jpg",
                frame.contentType() != null && !frame.contentType().isBlank()
                        ? frame.contentType() : "image/jpeg",
                imageBytes
        );

        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(readTimeout)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new PlateRecognitionException(
                        "Plate recognition service returned HTTP " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            String raw = root.path("raw").asString("");
            double confidence = root.path("confidence").asDouble(Double.NaN);
            if (raw.isBlank() || !(confidence >= 0.0 && confidence <= 1.0)) {
                throw new PlateRecognitionException("Plate recognition service returned invalid payload");
            }
            return List.of(new RecognizedRead(raw, confidence, null, 0L));
        } catch (PlateRecognitionException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PlateRecognitionException("Plate recognition request interrupted", ex);
        } catch (IOException ex) {
            throw new PlateRecognitionException("Plate recognition service unreachable or timed out", ex);
        } catch (RuntimeException ex) {
            throw new PlateRecognitionException("Failed to parse plate recognition response", ex);
        }
    }

    private static byte[] buildMultipartBody(String boundary, String filename, String contentType, byte[] fileBytes)
            throws PlateRecognitionException {
        String safeFilename = filename.replace("\"", "_");
        // SC:TRY-RES - ensures ByteArrayOutputStream closes deterministically even on unexpected errors
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            String header = "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"" + safeFilename + "\"\r\n"
                    + "Content-Type: " + contentType + "\r\n\r\n";
            out.write(header.getBytes(StandardCharsets.UTF_8));
            out.write(fileBytes);
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return out.toByteArray();
        } catch (IOException ex) {
            throw new PlateRecognitionException("Failed to assemble multipart request", ex);
        }
    }
}
