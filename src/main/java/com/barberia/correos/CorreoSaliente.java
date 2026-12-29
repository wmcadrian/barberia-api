package com.barberia.correos;

import java.util.Objects;

/**
 * Un correo listo para enviar. El {@code texto} puede llevar datos sensibles (por ejemplo,
 * enlaces de un solo uso): no se debe escribir en logs fuera del perfil dev.
 */
public record CorreoSaliente(TipoCorreo tipo, String destinatario, String asunto, String texto) {

    public CorreoSaliente {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(destinatario, "destinatario");
        Objects.requireNonNull(asunto, "asunto");
        Objects.requireNonNull(texto, "texto");
    }

    /** Sin el texto: así se puede registrar o depurar el objeto sin filtrar su contenido. */
    @Override
    public String toString() {
        return "CorreoSaliente[tipo=" + tipo + ", asunto=" + asunto + "]";
    }
}
