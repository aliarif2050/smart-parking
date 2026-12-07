package pk.edu.nust.mcs.parking.domain.slot;

/**
 * Operational occupancy and availability states for a physical parking slot.
 */
// SC:ENUM - slot state enum carrying allocation eligibility rule
public enum SlotStatus {
    FREE,
    RESERVED,
    OCCUPIED,
    OUT_OF_SERVICE;

    /**
     * requires: none
     * effects:  returns true iff a walk-in vehicle can currently be allocated this slot
     */
    // SC:SPEC - allocation eligibility rule lives on the status enum
    public boolean canAllocate() {
        return this == FREE;
    }
}
