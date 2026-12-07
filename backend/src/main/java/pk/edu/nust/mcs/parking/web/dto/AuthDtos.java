package pk.edu.nust.mcs.parking.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import pk.edu.nust.mcs.parking.domain.user.Role;

/**
 * Request and response DTOs for authentication and system status endpoints.
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank(message = "Full name is required")
            @Size(max = 120, message = "Full name must be at most 120 characters")
            String fullName,

            @NotBlank(message = "Email is required")
            @Email(message = "Email must be valid")
            @Size(max = 190, message = "Email must be at most 190 characters")
            String email,

            @NotBlank(message = "Password is required")
            @Size(min = 8, max = 100, message = "Password must be between 8 and 100 characters")
            String password
    ) { }

    public record LoginRequest(
            @NotBlank(message = "Email is required")
            @Email(message = "Email must be valid")
            String email,

            @NotBlank(message = "Password is required")
            String password
    ) { }

    public record UserResponse(
            Long id,
            String fullName,
            String email,
            Role role
    ) { }

    public record HealthResponse(
            String status,
            boolean assertionsEnabled,
            String visionMode,
            List<String> activeProfiles
    ) { }
}
