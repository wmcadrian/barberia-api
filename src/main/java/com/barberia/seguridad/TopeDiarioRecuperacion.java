package com.barberia.seguridad;

import com.barberia.correos.EnvioCorreos;
import com.barberia.correos.TipoCorreo;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * F1-09: tope de correos para restablecer la contraseña en las últimas 24 horas, en total y por destinatario. Evita
 * que alguien agote pidiendo enlaces el cupo diario de Brevo (300 en el plan gratuito), que comparten todos los correos.
 *
 * Cuenta en la base (sobrevive a un reinicio), así que se consulta en {@link ColaRecuperacion} y no al responder. Cada
 * aviso sale una vez por hora como mucho (el de un destinatario, una vez al día) y sin su correo.
 */
@Component
public class TopeDiarioRecuperacion {

    private static final Logger log = LoggerFactory.getLogger(TopeDiarioRecuperacion.class);
    private static final Duration DIA = Duration.ofHours(24);
    private static final String GLOBAL = "*";

    private final EnvioCorreos correos;
    private final int maxTotal;
    private final int maxPorCorreo;
    private final Clock reloj;
    private final VentanaDeslizante avisosGlobales = new VentanaDeslizante(1, Duration.ofHours(1));
    private final VentanaDeslizante avisosPorUsuario = new VentanaDeslizante(1, DIA);

    @Autowired
    public TopeDiarioRecuperacion(EnvioCorreos correos,
                                  @Value("${barberia.recuperacion.max-diario-total}") int maxTotal,
                                  @Value("${barberia.recuperacion.max-diario-correo}") int maxPorCorreo) {
        this(correos, maxTotal, maxPorCorreo, Clock.systemUTC());
    }

    TopeDiarioRecuperacion(EnvioCorreos correos, int maxTotal, int maxPorCorreo, Clock reloj) {
        if (maxTotal < 1 || maxPorCorreo < 1) {
            throw new IllegalStateException("RECUPERACION_MAX_DIARIO_TOTAL y RECUPERACION_MAX_DIARIO_CORREO deben ser "
                    + "al menos 1");
        }
        this.correos = correos;
        this.maxTotal = maxTotal;
        this.maxPorCorreo = maxPorCorreo;
        this.reloj = reloj;
    }

    /** Si aún se puede mandar otro correo a ese usuario. */
    synchronized boolean permite(UUID usuarioId, String email) {
        Instant ahora = reloj.instant();
        Instant desde = ahora.minus(DIA);
        if (correos.contarDesde(TipoCorreo.RECUPERAR_CONTRASENA, desde) >= maxTotal) {
            if (tocaAvisar(avisosGlobales, GLOBAL, ahora)) {
                log.error("Tope diario de correos para restablecer la contraseña alcanzado ({} en 24 h): no se crean más "
                        + "enlaces hasta que baje. Puede ser un abuso", maxTotal);
            }
            return false;
        }
        if (correos.contarDesde(TipoCorreo.RECUPERAR_CONTRASENA, email, desde) >= maxPorCorreo) {
            if (tocaAvisar(avisosPorUsuario, usuarioId.toString(), ahora)) {
                log.warn("Tope diario de enlaces para restablecer la contraseña alcanzado por el usuario {} ({} en 24 h)",
                        usuarioId, maxPorCorreo);
            }
            return false;
        }
        return true;
    }

    private static boolean tocaAvisar(VentanaDeslizante avisos, String clave, Instant ahora) {
        avisos.limpiarSiToca(ahora);
        if (!avisos.espera(clave, ahora).isZero()) {
            return false;
        }
        avisos.agregar(clave, ahora);
        return true;
    }
}
