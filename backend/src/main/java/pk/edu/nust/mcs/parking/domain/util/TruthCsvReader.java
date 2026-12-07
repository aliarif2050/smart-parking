package pk.edu.nust.mcs.parking.domain.util;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;

/**
 * Reads ground-truth clip annotations from {@code truth.csv} for accuracy evaluation and replay tests.
 */
public final class TruthCsvReader {

    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setHeader()
            .setSkipHeaderRecord(true)
            .setIgnoreHeaderCase(true)
            .setTrim(true)
            .setIgnoreEmptyLines(true)
            .get();

    private TruthCsvReader() {
    }

    /** One parsed row of {@code truth.csv}. */
    // SC:IMMUTABLE - immutable ground-truth annotation record
    public record TruthRow(String clip, PlateNumber truePlate, String trueSlot, Long tMs, Instant scenarioStart) {
    }

    /**
     * requires: path is non-null and points to a readable UTF-8 CSV file
     * effects:  reads and parses all rows from {@code path}, closing the stream reliably
     */
    // SC:OVERLOAD - Path convenience overload delegating to Reader parser
    public static List<TruthRow> read(Path path) throws IOException {
        // SC:PRECOND - guard null file path
        if (path == null) {
            throw new IllegalArgumentException("path must not be null");
        }
        // SC:TRY-RES - ensures file reader always closes even when parsing fails
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return read(reader);
        }
    }

    /**
     * requires: reader is non-null and provides CSV with a header row including {@code clip}
     * effects:  parses ground-truth rows with explicit numeric and ISO-8601 timestamp parsing
     */
    // SC:OVERLOAD - Reader overload for unit tests and in-memory streams
    // SC:SPEC - explicit CSV parsing contract with line-numbered error diagnostics
    public static List<TruthRow> read(Reader reader) throws IOException {
        if (reader == null) {
            throw new IllegalArgumentException("reader must not be null");
        }
        List<TruthRow> rows = new ArrayList<>();
        // SC:REUSE - Apache Commons CSV handles RFC-4180 quoting and header lookup
        // SC:TRY-RES - parser closes cleanly on both normal completion and parse errors
        try (CSVParser parser = CSVParser.builder().setReader(reader).setFormat(FORMAT).get()) {
            if (!parser.getHeaderMap().containsKey("clip")) {
                throw new IllegalArgumentException("truth.csv is missing required 'clip' column");
            }
            for (CSVRecord record : parser) {
                long line = record.getRecordNumber() + 1;
                String clip = record.get("clip");
                if (clip == null || clip.isBlank()) {
                    throw new IllegalArgumentException("blank clip at line " + line);
                }

                String rawPlate = optionalField(record, "true_plate", "plate");
                PlateNumber truePlate = (rawPlate == null || rawPlate.isBlank()) ? null : PlateNumber.of(rawPlate);

                String rawSlot = optionalField(record, "true_slot", "slot");
                String trueSlot = (rawSlot == null || rawSlot.isBlank()) ? null : rawSlot;

                String rawTms = optionalField(record, "t_ms");
                Long tMs = parseOptionalLong(rawTms, line);

                String rawStart = optionalField(record, "scenario_start");
                Instant scenarioStart = parseOptionalInstant(rawStart, line);

                rows.add(new TruthRow(clip, truePlate, trueSlot, tMs, scenarioStart));
            }
        }
        return List.copyOf(rows);
    }

    private static String optionalField(CSVRecord record, String... candidateHeaders) {
        for (String header : candidateHeaders) {
            if (record.isMapped(header)) {
                return record.get(header);
            }
        }
        return null;
    }

    private static Long parseOptionalLong(String raw, long line) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        // SC:PARSE - converts string millisecond offset to Long with contextual error on NumberFormatException
        try {
            long value = Long.parseLong(raw);
            if (value < 0) {
                throw new IllegalArgumentException("negative t_ms at line " + line + ": " + raw);
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("invalid t_ms integer at line " + line + ": " + raw, ex);
        }
    }

    private static Instant parseOptionalInstant(String raw, long line) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        // SC:PARSE - parses UTC ISO-8601 timestamp handling DateTimeParseException cleanly
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("invalid ISO-8601 scenario_start at line " + line + ": " + raw, ex);
        }
    }
}
