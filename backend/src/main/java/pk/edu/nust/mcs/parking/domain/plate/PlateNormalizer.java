package pk.edu.nust.mcs.parking.domain.plate;

import java.util.Map;

/**
 * Normalizes raw OCR or manual plate text and repairs common OCR character confusions
 * ({@code O/0}, {@code I/1}, {@code B/8}, {@code S/5}, {@code Z/2}) strictly by expected character
 * position and <em>only</em> when the stripped plate fails the lot's {@link PlateFormat}.
 */
public final class PlateNormalizer {

    private static final Map<Character, Character> DIGIT_TO_LETTER = Map.of(
            '0', 'O',
            '1', 'I',
            '8', 'B',
            '5', 'S',
            '2', 'Z'
    );

    private static final Map<Character, Character> LETTER_TO_DIGIT = Map.of(
            'O', '0',
            'I', '1',
            'B', '8',
            'S', '5',
            'Z', '2'
    );

    private static final int[] PAKISTAN_PREFIX_PREFERENCE = {3, 2, 4, 1};

    private PlateNormalizer() {
    }

    /**
     * Normalization result carrying the normalized plate, format validity, and whether OCR repair applied.
     */
    // SC:IMMUTABLE - immutable value record returned by format-aware normalization
    public record Result(PlateNumber plate, boolean valid, boolean corrected) {
    }

    /**
     * requires: raw is non-null and normalizes to {@code [A-Z0-9]{2,10}}
     * effects:  uppercases and strips non-alphanumeric separators without applying OCR substitutions
     */
    // SC:OVERLOAD - format-free overload performs uppercase + separator stripping only
    public static PlateNumber normalize(String raw) {
        return PlateNumber.of(raw);
    }

    /**
     * requires: raw is non-null and normalizes to {@code [A-Z0-9]{2,10}}; format is non-null
     * effects:  strips separators and uppercases; if invalid for {@code format}, tries positional
     *           O/0, I/1, B/8, S/5, Z/2 corrections and returns validity status
     */
    // SC:OVERLOAD - format-aware overload adds conditional positional OCR repair
    public static Result normalize(String raw, PlateFormat format) {
        if (format == null) {
            throw new IllegalArgumentException("format must not be null");
        }
        return normalize(PlateNumber.of(raw), format);
    }

    /**
     * requires: plate and format are non-null
     * effects:  returns {@code Result(plate, true, false)} if {@code format.accepts(plate)};
     *           otherwise attempts positional O/0, I/1, B/8, S/5, Z/2 fixes and returns the repaired
     *           result if valid, or {@code Result(plate, false, false)} if unrepairable
     */
    // SC:OVERLOAD - accepts an already-normalized PlateNumber (e.g., from PlateVoter)
    // SC:SPEC - preserves valid plates untouched; repairs only format-invalid reads
    public static Result normalize(PlateNumber plate, PlateFormat format) {
        // SC:PRECOND - guard null inputs from callers
        if (plate == null || format == null) {
            throw new IllegalArgumentException("plate and format must not be null");
        }
        if (format.accepts(plate)) {
            return new Result(plate, true, false);
        }
        return switch (format) {
            case PAKISTAN -> repairPakistan(plate);
            case BRAZIL -> repairBrazil(plate);
            case POLAND -> repairPoland(plate);
            case ANY -> new Result(plate, true, false);
        };
    }

    private static Result repairPakistan(PlateNumber plate) {
        String s = plate.value();
        int len = s.length();
        String bestCandidate = null;
        int bestEdits = Integer.MAX_VALUE;

        for (int prefixLen : PAKISTAN_PREFIX_PREFERENCE) {
            int digitLen = len - prefixLen;
            if (prefixLen >= len || digitLen < 1 || digitLen > 6) {
                continue;
            }
            StringBuilder sb = new StringBuilder(len);
            int edits = 0;
            boolean possible = true;

            for (int i = 0; i < len; i++) {
                char ch = s.charAt(i);
                if (i < prefixLen) {
                    if (ch >= 'A' && ch <= 'Z') {
                        sb.append(ch);
                    } else {
                        Character mapped = DIGIT_TO_LETTER.get(ch);
                        if (mapped == null) {
                            possible = false;
                            break;
                        }
                        sb.append(mapped);
                        edits++;
                    }
                } else {
                    if (ch >= '0' && ch <= '9') {
                        sb.append(ch);
                    } else {
                        Character mapped = LETTER_TO_DIGIT.get(ch);
                        if (mapped == null) {
                            possible = false;
                            break;
                        }
                        sb.append(mapped);
                        edits++;
                    }
                }
            }

            if (possible && edits < bestEdits) {
                bestEdits = edits;
                bestCandidate = sb.toString();
            }
        }

        if (bestCandidate != null) {
            PlateNumber repaired = new PlateNumber(bestCandidate);
            if (PlateFormat.PAKISTAN.accepts(repaired)) {
                return new Result(repaired, true, true);
            }
        }
        return new Result(plate, false, false);
    }

    private static Result repairBrazil(PlateNumber plate) {
        String s = plate.value();
        if (s.length() != 7) {
            return new Result(plate, false, false);
        }
        char[] chars = s.toCharArray();
        boolean changed = false;
        for (int i = 0; i < 3; i++) {
            if (!isAsciiUpperLetter(chars[i])) {
                Character mapped = DIGIT_TO_LETTER.get(chars[i]);
                if (mapped == null) {
                    return new Result(plate, false, false);
                }
                chars[i] = mapped;
                changed = true;
            }
        }
        int[] digitPositions = {3, 5, 6};
        for (int pos : digitPositions) {
            if (!isAsciiDigit(chars[pos])) {
                Character mapped = LETTER_TO_DIGIT.get(chars[pos]);
                if (mapped == null) {
                    return new Result(plate, false, false);
                }
                chars[pos] = mapped;
                changed = true;
            }
        }
        if (!changed) {
            return new Result(plate, false, false);
        }
        PlateNumber repaired = new PlateNumber(new String(chars));
        return PlateFormat.BRAZIL.accepts(repaired)
                ? new Result(repaired, true, true)
                : new Result(plate, false, false);
    }

    private static Result repairPoland(PlateNumber plate) {
        String s = plate.value();
        if (s.length() < 6 || s.length() > 8) {
            return new Result(plate, false, false);
        }
        char[] chars = s.toCharArray();
        int requiredLetters = (s.length() == 8) ? 3 : 2;
        boolean changed = false;
        for (int i = 0; i < requiredLetters; i++) {
            if (!isAsciiUpperLetter(chars[i])) {
                Character mapped = DIGIT_TO_LETTER.get(chars[i]);
                if (mapped == null) {
                    return new Result(plate, false, false);
                }
                chars[i] = mapped;
                changed = true;
            }
        }
        if (!changed) {
            return new Result(plate, false, false);
        }
        PlateNumber repaired = new PlateNumber(new String(chars));
        return PlateFormat.POLAND.accepts(repaired)
                ? new Result(repaired, true, true)
                : new Result(plate, false, false);
    }

    private static boolean isAsciiUpperLetter(char ch) {
        return ch >= 'A' && ch <= 'Z';
    }

    private static boolean isAsciiDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }
}
