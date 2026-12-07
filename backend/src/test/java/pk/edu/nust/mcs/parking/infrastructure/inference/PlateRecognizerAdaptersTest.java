package pk.edu.nust.mcs.parking.infrastructure.inference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.RecognizedRead;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import pk.edu.nust.mcs.parking.domain.money.Money;
import pk.edu.nust.mcs.parking.domain.plate.PlateFormat;
import pk.edu.nust.mcs.parking.domain.plate.PlateNumber;
import pk.edu.nust.mcs.parking.domain.session.ParkingSession;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.tariff.FlatTariff;
import pk.edu.nust.mcs.parking.domain.tariff.HourlyTariff;
import pk.edu.nust.mcs.parking.domain.tariff.PeakTariff;
import pk.edu.nust.mcs.parking.domain.tariff.TariffPolicy;
import pk.edu.nust.mcs.parking.domain.tariff.TariffType;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingLotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.TariffEntity;
import pk.edu.nust.mcs.parking.infrastructure.qr.QrTicketGenerator;
import tools.jackson.databind.ObjectMapper;

class PlateRecognizerAdaptersTest {

    @Test
    void simulatedRecognizerSupportsOverridesAndTimeoutHook_TC08() throws PlateRecognitionException {
        SimulatedPlateRecognizer recognizer = new SimulatedPlateRecognizer();

        List<RecognizedRead> override = recognizer.recognize(
                CapturedFrame.ofSimulated("1", "abc-123", 0.95)
        );
        assertThat(override).singleElement().satisfies(r -> {
            assertThat(r.rawText()).isEqualTo("abc-123");
            assertThat(r.confidence()).isEqualTo(0.95);
        });

        List<RecognizedRead> fallbackLowConf = recognizer.recognize(
                CapturedFrame.ofSimulated("1", null, 0.79)
        );
        assertThat(fallbackLowConf.getFirst().confidence()).isEqualTo(0.79);

        recognizer.setSimulateTimeout(true);
        assertThatThrownBy(() -> recognizer.recognize(CapturedFrame.ofSimulated("1", "abc-123", 0.95)))
                .isInstanceOf(PlateRecognitionException.class)
                .hasMessageContaining("timed out");
        recognizer.setSimulateTimeout(false);

        assertThatThrownBy(() -> recognizer.recognize(CapturedFrame.ofSimulated("1", "__TIMEOUT__", 0.95)))
                .isInstanceOf(PlateRecognitionException.class);
    }

    @Test
    void httpRecognizerParsesValidResponseAndMapsFailuresToCheckedException_TC08() throws IOException, PlateRecognitionException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/plates/read", exchange -> {
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            String body = new String(reqBytes, StandardCharsets.UTF_8);
            byte[] resp;
            int status;
            if (body.contains("slow")) {
                try {
                    Thread.sleep(600);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                resp = "{\"raw\":\"ABC-123\",\"confidence\":0.9}".getBytes(StandardCharsets.UTF_8);
                status = 200;
            } else if (body.contains("fail500")) {
                resp = "error".getBytes(StandardCharsets.UTF_8);
                status = 500;
            } else {
                resp = "{\"raw\":\"LEA-4512\",\"confidence\":0.94}".getBytes(StandardCharsets.UTF_8);
                status = 200;
            }
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        server.start();
        try {
            String baseUrl = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
            HttpClient client = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(2))
                    .build();
            HttpPlateRecognizer recognizer = new HttpPlateRecognizer(
                    baseUrl, client, new ObjectMapper(), Duration.ofMillis(250)
            );

            List<RecognizedRead> reads = recognizer.recognize(
                    CapturedFrame.ofImage("1", "ok-image".getBytes(StandardCharsets.UTF_8), "ok.jpg", "image/jpeg")
            );
            assertThat(reads).singleElement().satisfies(r -> {
                assertThat(r.rawText()).isEqualTo("LEA-4512");
                assertThat(r.confidence()).isEqualTo(0.94);
            });

            assertThatThrownBy(() -> recognizer.recognize(
                    CapturedFrame.ofImage("1", "fail500".getBytes(StandardCharsets.UTF_8), "fail.jpg", "image/jpeg")))
                    .isInstanceOf(PlateRecognitionException.class);

            assertThatThrownBy(() -> recognizer.recognize(
                    CapturedFrame.ofImage("1", "slow".getBytes(StandardCharsets.UTF_8), "slow.jpg", "image/jpeg")))
                    .isInstanceOf(PlateRecognitionException.class);

            assertThatThrownBy(() -> recognizer.recognize(CapturedFrame.ofSimulated("1", "ABC-123", 0.95)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("image is required");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void qrTicketGeneratorProducesUniqueTicketCodesAndPngBytes() {
        QrTicketGenerator generator = new QrTicketGenerator();
        Instant now = Instant.parse("2026-11-15T11:30:00Z");
        String code1 = generator.generateTicketCode(1L, now);
        String code2 = generator.generateTicketCode(1L, now);

        assertThat(code1).startsWith("TKT-1-").isNotEqualTo(code2);
        byte[] png = generator.generateQrPng(code1, 200, 200);
        assertThat(png.length).isGreaterThan(100);
        assertThat(png[0]).isEqualTo((byte) 0x89);
        assertThat(png[1]).isEqualTo((byte) 'P');
        assertThat(png[2]).isEqualTo((byte) 'N');
        assertThat(png[3]).isEqualTo((byte) 'G');
    }

    @Test
    void persistenceMapperRoundTripsSessionFingerprintAndTariffPolicies() {
        ParkingLotEntity lot = new ParkingLotEntity("Saddar", "Addr", 33.5, 73.0, PlateFormat.PAKISTAN, true);
        TariffPolicy hourly = PersistenceMapper.toDomain(
                new TariffEntity(lot, TariffType.HOURLY, 5000, null, null, null, 10));
        TariffPolicy flat = PersistenceMapper.toDomain(
                new TariffEntity(lot, TariffType.FLAT, 10000, null, null, null, 10));
        TariffPolicy peak = PersistenceMapper.toDomain(
                new TariffEntity(lot, TariffType.PEAK, 5000, 8000L, LocalTime.of(17, 0), LocalTime.of(21, 0), 10));

        assertThat(hourly).isInstanceOf(HourlyTariff.class);
        assertThat(flat).isInstanceOf(FlatTariff.class);
        assertThat(peak).isInstanceOf(PeakTariff.class);
        assertThat(((PeakTariff) peak).zone()).isEqualTo(PersistenceMapper.BUSINESS_ZONE);

        Instant entry = Instant.parse("2026-11-15T11:30:00Z"); // 16:30 PKT
        Instant exit = Instant.parse("2026-11-15T13:30:00Z");  // 18:30 PKT
        assertThat(peak.feeFor(entry, exit)).isEqualTo(Money.ofRupees(130));

        VehicleFingerprint fp = new VehicleFingerprint(new float[]{0.6f, 0.8f, 0.0f});
        byte[] bytes = PersistenceMapper.toBytes(fp);
        assertThat(PersistenceMapper.toFingerprint(bytes)).isEqualTo(fp);

        ParkingSessionEntity sessionEntity = new ParkingSessionEntity(
                1L, "ABC123", "TKT-1", 7L, 2L, null, entry, entry.plusSeconds(60),
                null, SessionStatus.ACTIVE, null, "SIMULATED", null
        );
        ParkingSession domain = PersistenceMapper.toDomain(sessionEntity);
        assertThat(domain.plate()).isEqualTo(new PlateNumber("ABC123"));
        assertThat(domain.isRelocated()).isTrue();
    }
}
