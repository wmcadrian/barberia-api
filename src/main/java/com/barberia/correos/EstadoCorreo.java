package com.barberia.correos;

/** Estado de un correo en {@code email_enviado}. */
enum EstadoCorreo {
    PENDIENTE,
    /** Brevo lo aceptó. No garantiza que haya llegado a la bandeja: eso se ve en el panel de Brevo. */
    ENVIADO,
    FALLIDO
}
