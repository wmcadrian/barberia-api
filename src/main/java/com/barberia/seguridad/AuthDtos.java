package com.barberia.seguridad;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/** Cuerpos de petición y respuesta de /api/publico/auth y /api/yo. */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String contrasena) {
    }

    public record RegistroRequest(
            @NotBlank @Size(max = 120) String nombre,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Pattern(regexp = "^9\\d{8}$", message = "debe ser un celular de 9 dígitos que empieza con 9") String telefono,
            @NotBlank @Size(min = 8, max = 72, message = "debe tener entre 8 y 72 caracteres") String contrasena,
            @Past LocalDate fechaNacimiento,
            @AssertTrue(message = "debes aceptar la política de privacidad") boolean aceptaPrivacidad,
            boolean aceptaMarketing) {
    }

    public record UsuarioResponse(UUID id, String email, Set<Rol> roles, boolean verificado) {

        static UsuarioResponse de(Usuario u) {
            return new UsuarioResponse(u.getId(), u.getEmail(), u.getRoles(), u.isVerificado());
        }
    }

    public record SesionResponse(String token, Instant expiraEn, UsuarioResponse usuario) {
    }
}
