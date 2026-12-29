package com.barberia.seguridad;

import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

/**
 * El refresh token falta, no existe, venció, fue revocado o reutilizado. Siempre el mismo mensaje.
 * {@code borrarCookie} es falso solo en el periodo de gracia de una renovación simultánea:
 * el navegador ya puede tener la cookie nueva y no hay que borrarla.
 */
public class SesionInvalidaException extends ErrorResponseException {

    static final String MENSAJE = "Tu sesión expiró. Inicia sesión de nuevo.";

    private final boolean borrarCookie;

    public SesionInvalidaException() {
        this(true);
    }

    public SesionInvalidaException(boolean borrarCookie) {
        super(HttpStatus.UNAUTHORIZED);
        setDetail(MENSAJE);
        this.borrarCookie = borrarCookie;
    }

    public boolean isBorrarCookie() {
        return borrarCookie;
    }
}
