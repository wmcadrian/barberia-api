package com.barberia.correos;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** F1-09: guarda los correos, cifrados, en {@code email_enviado}; los manda {@link EnvioPendientes}. */
@Component
class ColaCorreos implements EnvioCorreos {

    /** Ningún correo espera más que esto: si Brevo se configura o vuelve más tarde, no salen correos viejos. */
    static final Duration PLAZO_MAXIMO = Duration.ofHours(24);
    static final String DESCARTADO = "Descartado antes de enviarse: su contenido dejó de valer";

    private static final Logger log = LoggerFactory.getLogger(ColaCorreos.class);

    private final EmailEnviadoRepository correos;
    private final PlantillaCorreo plantilla;
    private final CifradorCorreos cifrador;
    private final JsonMapper json;
    private final boolean logContenido;
    private final Clock reloj;

    @Autowired
    ColaCorreos(EmailEnviadoRepository correos, PlantillaCorreo plantilla, CifradorCorreos cifrador, JsonMapper json,
                @Value("${barberia.correos.log-contenido:false}") boolean logContenido, Environment entorno) {
        this(correos, plantilla, cifrador, json, logContenido, entorno, Clock.systemUTC());
    }

    ColaCorreos(EmailEnviadoRepository correos, PlantillaCorreo plantilla, CifradorCorreos cifrador, JsonMapper json,
                boolean logContenido, Environment entorno, Clock reloj) {
        if (logContenido && !entorno.matchesProfiles("dev")) {
            throw new IllegalStateException("barberia.correos.log-contenido (CORREOS_LOG_CONTENIDO) solo se permite "
                    + "con el perfil dev: el texto de los correos lleva enlaces de un solo uso.");
        }
        this.correos = correos;
        this.plantilla = plantilla;
        this.cifrador = cifrador;
        this.json = json;
        this.logContenido = logContenido;
        this.reloj = reloj;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enviar(CorreoSaliente correo) {
        UUID id = UUID.randomUUID();
        Instant ahora = reloj.instant();
        Instant limite = ahora.plus(PLAZO_MAXIMO);
        Instant vence = correo.venceEn() == null || correo.venceEn().isAfter(limite) ? limite : correo.venceEn();
        MensajeCorreo mensaje = plantilla.componer(correo.asunto(), correo.contenido(), correo.tipo().soloTexto());
        byte[] cifrado = cifrador.cifrar(json.writeValueAsBytes(mensaje), id, correo.tipo(), correo.destinatario());
        correos.save(new EmailEnviado(id, correo.tipo(), correo.destinatario(), correo.citaId(), cifrado, ahora, vence));
        log.info("Correo {} {} en cola", correo.tipo(), id);
        if (logContenido) {
            log.info("Contenido del correo {} (solo perfil dev). Para: {}\nAsunto: {}\n{}",
                    id, correo.destinatario(), mensaje.asunto(), plantilla.texto(correo.contenido()));
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long contarDesde(TipoCorreo tipo, Instant desde) {
        return correos.contar(tipo, desde);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long contarDesde(TipoCorreo tipo, String destinatario, Instant desde) {
        return correos.contar(tipo, destinatario, desde);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int descartarPendientes(TipoCorreo tipo, String destinatario) {
        int descartados = correos.descartarPendientes(tipo, destinatario, DESCARTADO);
        if (descartados > 0) {
            log.info("{} correos {} pendientes descartados", descartados, tipo);
        }
        return descartados;
    }
}
