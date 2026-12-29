package com.barberia.correos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Implementación provisional de {@link EnvioCorreos} hasta F1-09 (Brevo): <b>no envía nada</b>.
 *
 * - Con {@code barberia.correos.log-contenido=true} (solo perfil dev) escribe en el log el
 *   destinatario, el asunto y el texto completo, para poder seguir enlaces en desarrollo.
 * - En cualquier otro caso solo deja un aviso con el tipo de correo: ni destinatario ni texto,
 *   porque el texto puede llevar enlaces de un solo uso (por ejemplo, para cambiar la contraseña).
 */
@Component
public class EnvioCorreosEnLog implements EnvioCorreos {

    private static final Logger log = LoggerFactory.getLogger(EnvioCorreosEnLog.class);

    private final boolean logContenido;

    public EnvioCorreosEnLog(@Value("${barberia.correos.log-contenido:false}") boolean logContenido,
                             Environment entorno) {
        if (logContenido && !entorno.matchesProfiles("dev")) {
            throw new IllegalStateException("barberia.correos.log-contenido (CORREOS_LOG_CONTENIDO) solo se permite "
                    + "con el perfil dev: el texto de los correos lleva enlaces de un solo uso.");
        }
        this.logContenido = logContenido;
    }

    @Override
    public void enviar(CorreoSaliente correo) {
        if (logContenido) {
            log.info("Correo {} NO enviado (sin proveedor de correo, F1-09). Para: {}\nAsunto: {}\n{}",
                    correo.tipo(), correo.destinatario(), correo.asunto(), correo.texto());
        } else {
            log.warn("Correo {} NO enviado: el envío de correos aún no está configurado (F1-09)", correo.tipo());
        }
    }
}
