package pk.edu.nust.mcs.parking.infrastructure.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * Issues unique ticket identifiers and renders pure-Java QR PNG codes via ZXing 3.5.4.
 */
@Component
public class QrTicketGenerator {

    private static final DateTimeFormatter COMPACT_TIME = DateTimeFormatter.ofPattern("HHmmss").withZone(ZoneOffset.UTC);
    private final SecureRandom random = new SecureRandom();
    private final QRCodeWriter qrWriter = new QRCodeWriter();

    public String generateTicketCode(long lotId, Instant issuedAt) {
        if (lotId <= 0 || issuedAt == null) {
            throw new IllegalArgumentException("lotId > 0 and issuedAt are required");
        }
        byte[] bytes = new byte[3];
        random.nextBytes(bytes);
        String hex = HexFormat.of().withUpperCase().formatHex(bytes);
        return "TKT-%d-%s-%s".formatted(lotId, hex, COMPACT_TIME.format(issuedAt));
    }

    // SC:REUSE - ZXing QRCodeWriter encodes the ticket payload without custom matrix code
    public byte[] generateQrPng(String ticketCode, int width, int height) {
        if (ticketCode == null || ticketCode.isBlank()) {
            throw new IllegalArgumentException("ticketCode is required");
        }
        if (width < 64 || height < 64) {
            throw new IllegalArgumentException("QR dimensions must be at least 64x64");
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            BitMatrix matrix = qrWriter.encode(ticketCode, BarcodeFormat.QR_CODE, width, height);
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (WriterException | IOException ex) {
            throw new IllegalStateException("Failed to generate QR PNG", ex);
        }
    }
}
