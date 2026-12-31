package com.barberia.correos;

import java.time.Duration;

/**
 * Qué pasó con un intento de envío.
 *
 * @param motivo texto propio, apto para el log y para {@code email_enviado.error} (nada de lo que diga Brevo); null si
 *               salió bien sin más
 * @param espera lo que pidió esperar Brevo (429), o null
 */
record ResultadoEnvio(Clase clase, String motivo, Duration espera) {

    enum Clase {
        ENVIADO,
        /** Brevo dice que ya había recibido este mismo correo: un intento anterior sí llegó. */
        DUPLICADO,
        /** Fallo pasajero de red o de Brevo: se reintenta este correo. */
        TEMPORAL,
        /** Límite de peticiones: se reintenta, y todo el envío se detiene lo que pida Brevo. */
        LIMITE,
        /** Falla la cuenta o la configuración (clave, IP, créditos, URL), no el correo: se pausa todo el envío. */
        CUENTA,
        /** Brevo rechaza este correo: reintentar no sirve. */
        RECHAZADO
    }

    static ResultadoEnvio de(Clase clase, String motivo) {
        return new ResultadoEnvio(clase, motivo, null);
    }
}
