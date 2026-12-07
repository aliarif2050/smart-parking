package pk.edu.nust.mcs.parking.domain.alert;

/**
 * Operational alert categories emitted by gate, slot, and schedule monitors.
 */
// SC:ENUM - alert categories with default severity policy
public enum AlertType {
    LOT_FULL(AlertSeverity.MEDIUM),
    OVERSTAY(AlertSeverity.MEDIUM),
    FLAGGED_PLATE(AlertSeverity.HIGH),
    MISREAD_PLATE(AlertSeverity.MEDIUM),
    WRONG_SLOT(AlertSeverity.MEDIUM),
    UNKNOWN_VEHICLE(AlertSeverity.HIGH);

    private final AlertSeverity defaultSeverity;

    AlertType(AlertSeverity defaultSeverity) {
        this.defaultSeverity = defaultSeverity;
    }

    /**
     * requires: none
     * effects:  returns the default {@link AlertSeverity} associated with this alert category
     */
    // SC:SPEC - explicit alert severity mapping contract
    public AlertSeverity defaultSeverity() {
        return defaultSeverity;
    }
}
