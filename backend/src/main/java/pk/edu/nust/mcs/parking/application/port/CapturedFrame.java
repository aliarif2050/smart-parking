package pk.edu.nust.mcs.parking.application.port;

/**
 * Immutable capture input submitted at an entry or exit gate for plate recognition.
 */
// SC:IMMUTABLE - defensive copies of byte[] keep CapturedFrame safe across threads and adapters
public record CapturedFrame(
        String gateId,
        byte[] imageBytes,
        String filename,
        String contentType,
        String simulatedPlate,
        Double simulatedConfidence) {

    public CapturedFrame {
        if (gateId == null || gateId.isBlank()) {
            throw new IllegalArgumentException("gateId is required");
        }
        // SC:REP-EXPOSURE - clone image bytes on construction so caller mutations do not leak in
        imageBytes = imageBytes != null ? imageBytes.clone() : null;
        if (simulatedConfidence != null && !(simulatedConfidence >= 0.0 && simulatedConfidence <= 1.0)) {
            throw new IllegalArgumentException("simulatedConfidence must be in [0.0, 1.0]");
        }
    }

    @Override
    public byte[] imageBytes() {
        return imageBytes != null ? imageBytes.clone() : null;
    }

    public static CapturedFrame ofSimulated(String gateId, String simulatedPlate, Double simulatedConfidence) {
        return new CapturedFrame(gateId, null, null, null, simulatedPlate, simulatedConfidence);
    }

    public static CapturedFrame ofImage(String gateId, byte[] imageBytes, String filename, String contentType) {
        return new CapturedFrame(gateId, imageBytes, filename, contentType, null, null);
    }
}
