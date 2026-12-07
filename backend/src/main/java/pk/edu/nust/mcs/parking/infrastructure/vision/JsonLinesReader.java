package pk.edu.nust.mcs.parking.infrastructure.vision;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Strict UTF-8 JSON Lines reader reporting the exact file name and 1-based line number on invalid lines.
 */
@Component
public class JsonLinesReader {

    private final ObjectMapper objectMapper;

    public JsonLinesReader(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public <T> List<T> read(Path jsonlFile, Class<T> elementType) throws IOException {
        if (jsonlFile == null || elementType == null) {
            throw new IllegalArgumentException("jsonlFile and elementType are required");
        }
        String fileName = jsonlFile.getFileName().toString();
        List<T> results = new ArrayList<>();
        // SC:TRY-RES - BufferedReader closes deterministically on malformed JSON lines
        try (BufferedReader reader = Files.newBufferedReader(jsonlFile, StandardCharsets.UTF_8)) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank()) {
                    continue;
                }
                try {
                    results.add(objectMapper.readValue(line, elementType));
                } catch (RuntimeException ex) {
                    throw new IllegalArgumentException(
                            "Invalid JSON in %s at line %d: %s".formatted(fileName, lineNumber, ex.getMessage()),
                            ex
                    );
                }
            }
        }
        return List.copyOf(results);
    }
}
