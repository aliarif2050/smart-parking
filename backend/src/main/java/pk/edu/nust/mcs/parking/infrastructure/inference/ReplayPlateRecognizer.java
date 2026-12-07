package pk.edu.nust.mcs.parking.infrastructure.inference;

import java.util.List;
import java.util.Objects;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.PlateRecognizer;
import pk.edu.nust.mcs.parking.application.port.RecognizedRead;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadEntity;

/**
 * {@link PlateRecognizer} adapter replaying pre-computed OCR reads stored for an imported
 * {@code vision_clip} rather than invoking live inference.
 */
// SC:POLY - interchangeable with SimulatedPlateRecognizer and HttpPlateRecognizer behind PlateRecognizer port
public class ReplayPlateRecognizer implements PlateRecognizer {

    private final List<RecognizedRead> reads;

    public ReplayPlateRecognizer(String jobKey, List<PlateReadEntity> entities) {
        Objects.requireNonNull(jobKey, "jobKey must not be null");
        if (entities == null) {
            throw new IllegalArgumentException("entities must not be null");
        }
        this.reads = entities.stream()
                .map(entity -> toRecognizedRead(jobKey, entity))
                .toList();
    }

    @Override
    public List<RecognizedRead> recognize(CapturedFrame frame) throws PlateRecognitionException {
        if (frame == null) {
            throw new IllegalArgumentException("frame must not be null");
        }
        if (reads.isEmpty()) {
            throw new PlateRecognitionException("No pre-computed plate reads available for replay clip");
        }
        return reads;
    }

    private static RecognizedRead toRecognizedRead(String jobKey, PlateReadEntity entity) {
        String cropPath = entity.getCropPath();
        String publicCropUrl = null;
        if (cropPath != null && !cropPath.isBlank()) {
            String normalized = cropPath.replace('\\', '/').replaceFirst("^/+", "");
            publicCropUrl = normalized.startsWith("media/")
                    ? "/" + normalized
                    : "/media/" + jobKey + "/" + normalized;
        }
        return new RecognizedRead(entity.getRawText(), entity.getConfidence(), publicCropUrl, entity.getTMs());
    }
}
