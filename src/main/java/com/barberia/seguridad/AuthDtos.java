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
            @NotBlank @Email @Size(max = 254, message = "debe tener como máximo 254 caracteres") String email,
            @NotBlank @Size(max = 72, message = "debe tener como máximo 72 caracteres") @MaximoBytes(72) String contrasena) {
    }

    public record RegistroRequest(
            @NotBlank @Size(max = 120, message = "debe tener como máximo 120 caracteres") String nombre,
            @NotBlank @Email @Size(max = 254, message = "debe tener como máximo 254 caracteres") String email,
            @NotBlank @Pattern(regexp = "^9\\d{8}$", message = "debe ser un celular de 9 dígitos que empieza con 9") String telefono,
            @NotBlank @Size(min = 8, max = 72, message = "debe tener entre 8 y 72 caracteres") @MaximoBytes(72) String contrasena,
            @Past LocalDate fechaNacimiento,
            @AssertTrue(message = "debes aceptar la política de privacidad") boolean aceptaPrivacidad,
            boolean aceptaMarketing) {
    }

    /** {@code nombre}: el de su ficha de cliente; null si la cuenta no tiene ficha (admin o barbero, por ahora). */
    public record UsuarioResponse(UUID id, String email, String nombre, Set<Rol> roles, boolean verificado) {

        static UsuarioResponse de(Usuario u, String nombre) {
            return new UsuarioResponse(u.getId(), u.getEmail(), nombre, u.getRoles(), u.isVerificado());
        }
    }

    public record SesionResponse(String token, Instant expiraEn, UsuarioResponse usuario) {
    }

    /** F1-05: pedir un enlace para restablecer la contraseña. */
    public record SolicitarRecuperacionRequest(
            @NotBlank @Email @Size(max = 254, message = "debe tener como máximo 254 caracteres") String email) {
    }

    /** F1-05: nueva contraseña con las mismas reglas que el registro. */
    public record RestablecerContrasenaRequest(
            @NotBlank @Size(max = 100, message = "debe tener como máximo 100 caracteres") String token,
            @NotBlank @Size(min = 8, max = 72, message = "debe tener entre 8 y 72 caracteres") @MaximoBytes(72) String contrasena) {
    }

    /** Respuesta con solo un mensaje para mostrar al usuario. */
    public record MensajeResponse(String mensaje) {
    }
}
