package pk.edu.nust.mcs.parking.domain.plate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import pk.edu.nust.mcs.parking.domain.plate.PlateMatcher.Ambiguous;
import pk.edu.nust.mcs.parking.domain.plate.PlateMatcher.Matched;
import pk.edu.nust.mcs.parking.domain.plate.PlateMatcher.NotFound;
import pk.edu.nust.mcs.parking.domain.plate.PlateMatcher.Result;

class PlateDomainTest {

    private record PlateEntryRequest(@ValidPlate(format = PlateFormat.PAKISTAN) String plate) {
    }

    private static final class PlateFormBean {
        @ValidPlate(format = PlateFormat.ANY, message = "Bad form plate")
        private final PlateNumber plate;

        private PlateFormBean(PlateNumber plate) {
            this.plate = plate;
        }
    }

    private static final class InvalidTypedFieldBean {
        @ValidPlate
        private final Integer count = 42;
    }

    @Test
    void plateNumberNormalizesSeparatorsAndEnforcesLengthBounds() {
        assertThat(PlateNumber.of("abc-123").value()).isEqualTo("ABC123");
        assertThat(PlateNumber.of("LEA 19 1234").value()).isEqualTo("LEA191234");
        assertThat(PlateNumber.of("ab").value()).isEqualTo("AB");
        assertThat(PlateNumber.of("1234567890").value()).isEqualTo("1234567890");

        assertThatThrownBy(() -> PlateNumber.of(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlateNumber.of("A")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlateNumber.of("ABCDEFGHIJK")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PlateNumber("abc123")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void plateNormalizerRepairsOcrConfusionsOnlyWhenFormatInvalid() {
        // Valid Pakistan plate must NEVER be altered
        PlateNormalizer.Result alreadyValid = PlateNormalizer.normalize("ab-1123", PlateFormat.PAKISTAN);
        assertThat(alreadyValid.plate()).isEqualTo(PlateNumber.of("AB1123"));
        assertThat(alreadyValid.valid()).isTrue();
        assertThat(alreadyValid.corrected()).isFalse();

        // Format-free overload only strips separators and uppercases
        assertThat(PlateNormalizer.normalize("a8c-123")).isEqualTo(PlateNumber.of("A8C123"));

        // Invalid Pakistan plates get O/0, I/1, B/8, S/5, Z/2 positional repairs
        PlateNormalizer.Result fixedB = PlateNormalizer.normalize("A8C-123", PlateFormat.PAKISTAN);
        assertThat(fixedB).isEqualTo(new PlateNormalizer.Result(PlateNumber.of("ABC123"), true, true));

        PlateNormalizer.Result fixedO = PlateNormalizer.normalize("LEA-19O4", PlateFormat.PAKISTAN);
        assertThat(fixedO).isEqualTo(new PlateNormalizer.Result(PlateNumber.of("LEA1904"), true, true));

        PlateNormalizer.Result fixedISZ = PlateNormalizer.normalize("5EA-1Z3", PlateFormat.PAKISTAN);
        assertThat(fixedISZ).isEqualTo(new PlateNormalizer.Result(PlateNumber.of("SEA123"), true, true));

        PlateNormalizer.Result fixedI = PlateNormalizer.normalize("1EA-123", PlateFormat.PAKISTAN);
        assertThat(fixedI).isEqualTo(new PlateNormalizer.Result(PlateNumber.of("IEA123"), true, true));

        // Unrepairable Pakistan plate stays valid=false
        PlateNormalizer.Result unrepairable = PlateNormalizer.normalize("99-XYZ", PlateFormat.PAKISTAN);
        assertThat(unrepairable.valid()).isFalse();
        assertThat(unrepairable.corrected()).isFalse();

        // Brazil & Poland repairs + unrepairable cases
        PlateNormalizer.Result brazilFixed = PlateNormalizer.normalize("8RA-I02O", PlateFormat.BRAZIL);
        assertThat(brazilFixed).isEqualTo(new PlateNormalizer.Result(PlateNumber.of("BRA1020"), true, true));
        assertThat(PlateNormalizer.normalize("AB12", PlateFormat.BRAZIL).valid()).isFalse();
        assertThat(PlateNormalizer.normalize("9RA1020", PlateFormat.BRAZIL).valid()).isFalse();
        assertThat(PlateNormalizer.normalize("BRA902X", PlateFormat.BRAZIL).valid()).isFalse();

        PlateNormalizer.Result polandFixed = PlateNormalizer.normalize("8A1-12345", PlateFormat.POLAND);
        assertThat(polandFixed).isEqualTo(new PlateNormalizer.Result(PlateNumber.of("BAI12345"), true, true));
        assertThat(PlateNormalizer.normalize("AB1", PlateFormat.POLAND).valid()).isFalse();
        assertThat(PlateNormalizer.normalize("9A1234", PlateFormat.POLAND).valid()).isFalse();

        assertThat(PlateNormalizer.normalize("XY99", PlateFormat.ANY).valid()).isTrue();
        assertThatThrownBy(() -> PlateNormalizer.normalize("ABC123", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlateNormalizer.normalize((PlateNumber) null, PlateFormat.PAKISTAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlateFormat.PAKISTAN.accepts(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void plateMatcherHandlesUniqueFuzzyMatch_TC05_AndAmbiguousMatch_TC06() {
        PlateNumber abc123 = PlateNumber.of("ABC123");
        PlateNumber abc127 = PlateNumber.of("ABC127");
        PlateNumber abc128 = PlateNumber.of("ABC128");

        // TC-05: exit read ABC128 with only ABC123 open -> fuzzy match
        Result tc05 = PlateMatcher.match(abc128, List.of(abc123));
        assertThat(tc05).isEqualTo(new Matched(abc123, false));

        // TC-06: exit read ABC128 with ABC123 and ABC127 open -> ambiguous; never guesses
        Result tc06 = PlateMatcher.match(abc128, List.of(abc123, abc127));
        assertThat(tc06).isInstanceOf(Ambiguous.class);
        assertThat(((Ambiguous) tc06).candidates()).containsExactlyInAnyOrder(abc123, abc127);

        // Exact match wins immediately even if another near candidate exists
        assertThat(PlateMatcher.match(abc123, List.of(abc123, abc127)))
                .isEqualTo(new Matched(abc123, true));

        // Distance >= 2 -> NotFound
        assertThat(PlateMatcher.match(PlateNumber.of("XYZ999"), List.of(abc123)))
                .isInstanceOf(NotFound.class);
    }

    @Test
    void plateMatcherAgreesWithRecursiveReferenceEditDistance() {
        List<String> samples = List.of("ABC123", "ABC128", "A8C123", "AB123", "XYZ999");
        for (String a : samples) {
            for (String b : samples) {
                int dist = recursiveLevenshtein(a, b, a.length(), b.length());
                Result res = PlateMatcher.match(PlateNumber.of(a), List.of(PlateNumber.of(b)));
                if (dist == 0) {
                    assertThat(res).isEqualTo(new Matched(PlateNumber.of(b), true));
                } else if (dist == 1) {
                    assertThat(res).isEqualTo(new Matched(PlateNumber.of(b), false));
                } else {
                    assertThat(res).isInstanceOf(NotFound.class);
                }
            }
        }
    }

    @Test
    void ambiguousResultDefensivelyCopiesCandidateList() {
        List<PlateNumber> mutable = new ArrayList<>();
        mutable.add(PlateNumber.of("ABC123"));
        Ambiguous ambiguous = new Ambiguous(mutable);
        mutable.add(PlateNumber.of("ABC127"));
        assertThat(ambiguous.candidates()).hasSize(1);
    }

    @Test
    void validPlateAnnotationAndReflectionValidatorWorkForRecordsAndBeans() {
        ValidPlateValidator.validateOrThrow(new PlateEntryRequest("abc-123"));

        assertThat(ValidPlateValidator.validate(new PlateEntryRequest("123-ABC")))
                .singleElement()
                .asString()
                .contains("plate");

        assertThatThrownBy(() -> ValidPlateValidator.validateOrThrow(new PlateEntryRequest(null)))
                .isInstanceOf(IllegalArgumentException.class);

        ValidPlateValidator.validateOrThrow(new PlateFormBean(PlateNumber.of("BRA1A20")));
        assertThat(ValidPlateValidator.validate(new PlateFormBean(null)))
                .singleElement()
                .asString()
                .contains("Bad form plate");
        assertThat(ValidPlateValidator.validate(new InvalidTypedFieldBean())).hasSize(1);
        assertThatThrownBy(() -> ValidPlateValidator.validate(null)).isInstanceOf(IllegalArgumentException.class);
    }

    private static int recursiveLevenshtein(String a, String b, int i, int j) {
        if (i == 0) {
            return j;
        }
        if (j == 0) {
            return i;
        }
        int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
        return Math.min(
                Math.min(recursiveLevenshtein(a, b, i - 1, j) + 1,
                        recursiveLevenshtein(a, b, i, j - 1) + 1),
                recursiveLevenshtein(a, b, i - 1, j - 1) + cost
        );
    }
}
