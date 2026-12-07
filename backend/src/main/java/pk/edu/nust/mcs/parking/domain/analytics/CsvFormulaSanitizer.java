package pk.edu.nust.mcs.parking.domain.analytics;

import java.util.List;

/**
 * Neutralizes spreadsheet formula injection in exported CSV cells by prefixing leading
 * {@code =}, {@code +}, {@code -}, or {@code @} characters with a single apostrophe ({@code '}).
 */
public final class CsvFormulaSanitizer {

    private CsvFormulaSanitizer() {
    }

    /**
     * requires: none
     * effects:  returns {@code ""} for {@code null}; prefixes {@code '} if {@code value} starts with
     *           {@code =}, {@code +}, {@code -}, or {@code @}; otherwise returns {@code value} unchanged
     */
    // SC:SPEC - CSV formula-injection neutralization contract (TC-26)
    public static String sanitizeCell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@') {
            return "'" + value;
        }
        return value;
    }

    /**
     * requires: cells is non-null
     * effects:  returns an unmodifiable list with {@link #sanitizeCell(String)} applied to each cell
     */
    // SC:STREAMS - applies formula sanitization uniformly across an entire CSV row
    public static List<String> sanitizeRow(List<String> cells) {
        // SC:PRECOND - reject null cell list
        if (cells == null) {
            throw new IllegalArgumentException("cells must not be null");
        }
        return cells.stream().map(CsvFormulaSanitizer::sanitizeCell).toList();
    }
}
