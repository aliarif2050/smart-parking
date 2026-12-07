package pk.edu.nust.mcs.parking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import pk.edu.nust.mcs.parking.domain.alert.AlertSeverity;
import pk.edu.nust.mcs.parking.domain.alert.AlertType;
import pk.edu.nust.mcs.parking.domain.error.DuplicateResourceException;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.error.LotFullException;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.error.SlotConflictException;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.user.Role;

class DomainArchitectureAndExceptionsTest {

    @Test
    void domainLayerHasNoSpringJpaHttpOrLombokImports() throws IOException {
        Path domainRoot = Path.of("src/main/java/pk/edu/nust/mcs/parking/domain");
        assertThat(Files.isDirectory(domainRoot)).isTrue();

        List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(domainRoot)) {
            javaFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .toList();
        }
        assertThat(javaFiles).isNotEmpty();

        for (Path file : javaFiles) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.startsWith("import ")) {
                    assertThat(trimmed)
                            .as("Forbidden import in %s: %s", file, trimmed)
                            .doesNotContain("org.springframework.")
                            .doesNotContain("jakarta.persistence.")
                            .doesNotContain("jakarta.servlet.")
                            .doesNotContain("java.net.http.")
                            .doesNotContain("lombok.");
                }
            }
        }
    }

    @Test
    void roleAndAlertEnumsExposeExpectedValuesAndAuthorities() {
        assertThat(Role.DRIVER.authority()).isEqualTo("ROLE_DRIVER");
        assertThat(Role.GUARD.authority()).isEqualTo("ROLE_GUARD");
        assertThat(Role.ADMIN.authority()).isEqualTo("ROLE_ADMIN");

        assertThat(AlertType.FLAGGED_PLATE.defaultSeverity()).isEqualTo(AlertSeverity.HIGH);
        assertThat(AlertType.UNKNOWN_VEHICLE.defaultSeverity()).isEqualTo(AlertSeverity.HIGH);
        assertThat(AlertType.WRONG_SLOT.defaultSeverity()).isEqualTo(AlertSeverity.MEDIUM);
        assertThat(AlertSeverity.values()).containsExactly(AlertSeverity.LOW, AlertSeverity.MEDIUM, AlertSeverity.HIGH);
    }

    @Test
    void domainExceptionHierarchySeparatesUncheckedAndCheckedFailures() {
        IllegalTransitionException transitionEx =
                new IllegalTransitionException(SessionStatus.CLOSED, SessionStatus.ACTIVE);
        assertThat(transitionEx).isInstanceOf(RuntimeException.class);
        assertThat(transitionEx.from()).isEqualTo(SessionStatus.CLOSED);
        assertThat(transitionEx.to()).isEqualTo(SessionStatus.ACTIVE);
        assertThat(transitionEx.getMessage()).contains("CLOSED").contains("ACTIVE");

        IllegalTransitionException customTransition = new IllegalTransitionException("bad state");
        assertThat(customTransition.from()).isNull();
        assertThat(customTransition.to()).isNull();

        LotFullException lotFull = new LotFullException(3L);
        assertThat(lotFull).isInstanceOf(RuntimeException.class);
        assertThat(lotFull.lotId()).isEqualTo(3L);
        assertThat(new LotFullException((Long) null).getMessage()).contains("unknown");
        assertThat(new LotFullException("lot full").lotId()).isNull();

        SlotConflictException conflict = new SlotConflictException("slot overlap", new IllegalStateException("cause"));
        assertThat(conflict).isInstanceOf(RuntimeException.class).hasMessage("slot overlap").hasCauseInstanceOf(IllegalStateException.class);
        assertThat(new SlotConflictException("taken").getMessage()).isEqualTo("taken");

        assertThat(new DuplicateResourceException("dup")).isInstanceOf(RuntimeException.class);
        assertThat(new ResourceNotFoundException("missing")).isInstanceOf(RuntimeException.class);

        PlateRecognitionException checked = new PlateRecognitionException("timeout", new IOException("503"));
        assertThat(checked).isInstanceOf(Exception.class).isNotInstanceOf(RuntimeException.class);
        assertThat(new PlateRecognitionException("offline")).hasMessage("offline");

        assertThatThrownBy(() -> new IllegalTransitionException(null, SessionStatus.ACTIVE))
                .isInstanceOf(NullPointerException.class);
    }
}
