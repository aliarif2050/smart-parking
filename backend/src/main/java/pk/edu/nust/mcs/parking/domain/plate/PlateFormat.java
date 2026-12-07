package pk.edu.nust.mcs.parking.domain.plate;

import java.util.regex.Pattern;

/**
 * Regional license plate validation patterns configured per parking lot.
 */
// SC:ENUM - each enum constant encapsulates its own compiled regex pattern
public enum PlateFormat {
    PAKISTAN("[A-Z]{1,4}[0-9]{1,6}"),
    BRAZIL("[A-Z]{3}[0-9][A-Z0-9][0-9]{2}"),
    POLAND("[A-Z]{2,3}[A-Z0-9]{4,5}"),
    ANY("[A-Z0-9]{2,10}");

    private final Pattern pattern;

    PlateFormat(String regex) {
        this.pattern = Pattern.compile(regex);
    }

    /**
     * requires: plate is non-null
     * effects:  returns true iff {@code plate.value()} matches this format's pattern
     */
    // SC:SPEC - contract for regional plate format acceptance
    public boolean accepts(PlateNumber plate) {
        // SC:PRECOND - reject null argument cleanly
        if (plate == null) {
            throw new IllegalArgumentException("plate must not be null");
        }
        return pattern.matcher(plate.value()).matches();
    }
}
