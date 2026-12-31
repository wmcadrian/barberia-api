package com.barberia.correos;

/**
 * Tipos de correo que envía el sistema (se guardan en {@code email_enviado.tipo}, máximo 40 caracteres).
 *
 * <b>Todo tipo con un enlace de un solo uso o de acceso va con {@code soloTexto = true}</b> (los próximos: la invitación
 * del barbero, F2-02, y los de la reserva con "Ver mi reserva", F3-18). Brevo cambia los enlaces del HTML por otros suyos
 * para contar clics, y el token pasaría por ellos. Los demás usan la plantilla HTML con la marca.
 */
public enum TipoCorreo {
    /** F1-05: enlace para restablecer la contraseña. */
    RECUPERAR_CONTRASENA(true);

    private final boolean soloTexto;

    TipoCorreo(boolean soloTexto) {
        this.soloTexto = soloTexto;
    }

    boolean soloTexto() {
        return soloTexto;
    }
}
