package com.barberia.correos;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Un correo para {@link EnvioCorreos}. El contenido puede llevar datos sensibles (por ejemplo, enlaces de
 * un solo uso): no se debe escribir en logs fuera del perfil dev.
 *
 * @param venceEn desde cuándo ya no tiene sentido enviarlo, o null para el máximo ({@link ColaCorreos#PLAZO_MAXIMO})
 * @param citaId  cita a la que se refiere, o null; ya debe estar guardada en la transacción actual
 */
public record CorreoSaliente(TipoCorreo tipo, String destinatario, String asunto, ContenidoCorreo contenido,
                             Instant venceEn, UUID citaId) {

    private static final int MAXIMO_DESTINATARIO = 254;

    public CorreoSaliente {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(destinatario, "destinatario");
        Objects.requireNonNull(asunto, "asunto");
        Objects.requireNonNull(contenido, "contenido");
        if (destinatario.isBlank() || destinatario.length() > MAXIMO_DESTINATARIO
                || destinatario.chars().anyMatch(Character::isISOControl)) {
            // Sin el valor en el mensaje: es un dato personal.
            throw new IllegalArgumentException("Destinatario de correo no válido");
        }
        // El asunto acaba en una cabecera del correo: una sola línea.
        asunto = asunto.replaceAll("[\\p{Cntrl}\\x{85}\\x{2028}\\x{2029}]+", " ").strip();
    }

    public CorreoSaliente(TipoCorreo tipo, String destinatario, String asunto, ContenidoCorreo contenido) {
        this(tipo, destinatario, asunto, contenido, null, null);
    }

    public CorreoSaliente conVencimiento(Instant vence) {
        return new CorreoSaliente(tipo, destinatario, asunto, contenido, vence, citaId);
    }

    public CorreoSaliente deCita(UUID cita) {
        return new CorreoSaliente(tipo, destinatario, asunto, contenido, venceEn, cita);
    }

    /** Solo el tipo: así se puede registrar o depurar el objeto sin filtrar datos. */
    @Override
    public String toString() {
        return "CorreoSaliente[tipo=" + tipo + "]";
    }
}
