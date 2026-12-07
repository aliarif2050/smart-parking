package pk.edu.nust.mcs.parking.application.port;

/**
 * Raw OCR candidate produced by {@link PlateRecognizer} prior to voting and normalization.
 */
public record RecognizedRead(
        String rawText,
        double confidence,
        String cropPath,
        long tMs) {

    public RecognizedRead {
        if (rawText == null || rawText.isBlank()) {
            throw new IllegalArgumentException("rawText must not be blank");
        }
        if (!(confidence >= 0.0 && confidence <= 1.0)) {
            throw new IllegalArgumentException("confidence must be in [0.0, 1.0]");
        }
        if (tMs < 0) {
            throw new IllegalArgumentException("tMs must not be negative");
        }
    }
}
