package pk.edu.nust.mcs.parking.domain.user;

/**
 * Application roles controlling endpoint and UI access.
 */
// SC:ENUM - fixed set of authorization roles with Spring Security authority mapping
public enum Role {
    DRIVER,
    GUARD,
    ADMIN;

    /**
     * requires: none
     * effects:  returns the Spring Security authority string prefixed with {@code ROLE_}
     */
    public String authority() {
        return "ROLE_" + name();
    }
}
