package com.barberia.seguridad;

import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

/** 429 por demasiados intentos, con Retry-After en segundos. El mensaje no dice si el correo existe. */
public class DemasiadosIntentosException extends ErrorResponseException {

    static final String MENSAJE_LOGIN = "Demasiados intentos de inicio de sesión. Espera unos minutos e inténtalo de nuevo.";
    static final String MENSAJE_REGISTRO = "Demasiados registros desde tu conexión. Inténtalo de nuevo más tarde.";
    static final String MENSAJE_RECUPERACION = "Demasiadas solicitudes para recuperar la contraseña. Inténtalo de nuevo más tarde.";
    static final String MENSAJE_RESTABLECER = "Demasiados intentos de cambiar la contraseña desde tu conexión. Inténtalo de nuevo más tarde.";

    public DemasiadosIntentosException(String mensaje, Duration espera) {
        super(HttpStatus.TOO_MANY_REQUESTS);
        setDetail(mensaje);
        long segundos = Math.max(1, (espera.toMillis() + 999) / 1000);
        getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(segundos));
    }
}
