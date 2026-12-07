package pk.edu.nust.mcs.parking.domain.vision;

import org.apache.commons.math3.linear.ArrayRealVector;
import org.apache.commons.math3.linear.RealVector;

/**
 * Immutable L2-comparable vehicle appearance embedding vector used for wrong-slot re-identification.
 *
 * <p>AF(v) = directional appearance feature vector {@code v} in R^n.
 * RI: {@code v != null && v.getDimension() > 0 && Double.isFinite(v.getNorm()) && v.getNorm() >= 1e-6}.
 * Safety from rep exposure: {@code v} is constructed from defensive copies and never exposed directly.
 */
// SC:AF-RI - documents AF, RI, and defensive-copy encapsulation of RealVector
// SC:IMMUTABLE - final class with private final copied vector and no mutators
public final class VehicleFingerprint {

    private final RealVector v;

    /**
     * requires: raw is non-null, non-empty, contains only finite values, and has Euclidean norm &gt;= 1e-6
     * effects:  widens {@code raw} into an isolated double vector and verifies the rep invariant
     */
    public VehicleFingerprint(float[] raw) {
        // SC:PRECOND - vector originates from imported JSONL or ONNX inference
        if (raw == null || raw.length == 0) {
            throw new IllegalArgumentException("empty vector");
        }
        double[] copy = new double[raw.length];
        for (int i = 0; i < raw.length; i++) {
            // SC:CAST-WIDEN - each float widens to double implicitly without precision loss
            copy[i] = raw[i];
        }
        // SC:REP-EXPOSURE - ArrayRealVector owns its own copy so mutating caller's array has no effect
        this.v = new ArrayRealVector(copy, false);
        double norm = v.getNorm();
        if (!Double.isFinite(norm) || norm < 1e-6) {
            throw new IllegalArgumentException("unusable vector");
        }
        checkRep();
    }

    /**
     * requires: raw is non-null, non-empty, contains only finite values, and has Euclidean norm &gt;= 1e-6
     * effects:  defensively copies {@code raw} into a fingerprint and verifies the rep invariant
     */
    // SC:OVERLOAD - accepts double[] vectors directly while defensively copying
    public VehicleFingerprint(double[] raw) {
        if (raw == null || raw.length == 0) {
            throw new IllegalArgumentException("empty vector");
        }
        // SC:REP-EXPOSURE - copy=true isolates internal ArrayRealVector storage from caller array
        this.v = new ArrayRealVector(raw, true);
        double norm = v.getNorm();
        if (!Double.isFinite(norm) || norm < 1e-6) {
            throw new IllegalArgumentException("unusable vector");
        }
        checkRep();
    }

    // SC:CHECKREP - a zero or non-finite vector has undefined cosine similarity
    private void checkRep() {
        // SC:ASSERT - verifies internal vector remains non-empty and non-zero
        assert v != null && v.getDimension() > 0 && Double.isFinite(v.getNorm()) && v.getNorm() > 0
                : "broken fingerprint";
    }

    /**
     * requires: other is non-null and has the same embedding dimension as {@code this}
     * effects:  returns cosine similarity in {@code [-1.0, 1.0]}
     */
    // SC:SPEC - explicit similarity contract across matching model dimensions
    public double similarity(VehicleFingerprint other) {
        if (other == null) {
            throw new IllegalArgumentException("other fingerprint must not be null");
        }
        if (v.getDimension() != other.v.getDimension()) {
            throw new IllegalArgumentException("different models");
        }
        // SC:REUSE - Apache Commons Math RealVector.cosine performs dot-product and norm division
        double cos = v.cosine(other.v);
        // SC:ASSERT - postcondition allowing tiny IEEE-754 rounding tolerance
        assert cos >= -1.001 && cos <= 1.001 : "cosine out of range: " + cos;
        return Math.clamp(cos, -1.0, 1.0);
    }

    /**
     * requires: none
     * effects:  returns embedding dimensionality (&gt; 0)
     */
    public int dimension() {
        return v.getDimension();
    }

    /**
     * requires: none
     * effects:  returns a defensive copy of the underlying double components
     */
    // SC:REP-EXPOSURE - toArray allocates a fresh copy
    public double[] toArray() {
        return v.toArray();
    }

    /**
     * requires: none
     * effects:  returns true iff {@code o} is a {@link VehicleFingerprint} with equal elements
     */
    // SC:EQUALS - value equality delegating to ArrayRealVector
    @Override
    public boolean equals(Object o) {
        // SC:CAST-DOWN - safe pattern downcast: false for null or unrelated classes
        return o instanceof VehicleFingerprint f && v.equals(f.v);
    }

    /**
     * requires: none
     * effects:  returns hash code consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return v.hashCode();
    }
}
