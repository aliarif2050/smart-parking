package pk.edu.nust.mcs.parking.domain.plate;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A normalised license plate such as {@code ABC123}. Whether a plate matches a country's
 * regional layout is checked separately by {@link PlateFormat}.
 *
 * <p>AF(value) = uppercase alphanumeric plate identifier {@code value}.
 * RI: {@code value != null && value.matches("[A-Z0-9]{2,10}")}.
 * Safety from rep exposure: {@code value} is a single immutable {@link String}.
 */
// SC:AF-RI - documents AF, RI, and rep-exposure safety for PlateNumber
// SC:IMMUTABLE - Java record with a single immutable String component
public record PlateNumber(String value) {

    private static final Pattern NORMALISED = Pattern.compile("[A-Z0-9]{2,10}");

    /**
     * requires: value is non-null and matches {@code [A-Z0-9]{2,10}}
     * effects:  constructs a normalised {@link PlateNumber};
     *           throws {@link IllegalArgumentException} if {@code value} is null or malformed
     */
    public PlateNumber {
        // SC:PRECOND - rejects any string that is not already normalised
        if (value == null || !NORMALISED.matcher(value).matches()) {
            throw new IllegalArgumentException("not a valid plate");
        }
    }

    /**
     * requires: raw is non-null and contains between 2 and 10 alphanumeric characters after stripping separators
     * effects:  returns a normalised uppercase {@link PlateNumber} with non-alphanumeric separators removed
     */
    // SC:SPEC - explicit factory contract for raw user or OCR plate text
    public static PlateNumber of(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("plate is required");
        }
        return new PlateNumber(raw.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", ""));
    }
}
