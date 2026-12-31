package com.barberia.seguridad;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * F1-05: límites de la recuperación de contraseña, en ventanas deslizantes:
 * <ul>
 *   <li>pedir enlace, por IP (con cualquier correo): 10 por hora. Si se supera: 429;</li>
 *   <li>pedir enlace, por correo (desde cualquier IP): 3 por hora y al menos 2 minutos entre
 *       una y otra. Si se supera <b>no</b> hay 429: se responde el mismo 202 de siempre sin
 *       enviar nada, así nadie puede usar el límite para saber nada del correo ni para llenar
 *       el buzón de otro;</li>
 *   <li>pedir enlace, por pareja correo + IP: 3 cada 24 horas, con el mismo 202 silencioso. Así una sola IP no puede
 *       gastar el tope diario de otra persona ({@link TopeDiarioRecuperacion}) y dejarla sin recuperar su cuenta;</li>
 *   <li>enlaces encolados en total (todas las IPs y correos): 30 por minuto. Si se supera,
 *       mismo 202 sin enviar nada y un aviso en el log (protege el envío de correos);</li>
 *   <li>restablecer con un enlace, por IP: 10 por hora. Si se supera: 429.</li>
 * </ul>
 * Se cuentan las peticiones que pasan la validación, exista o no la cuenta. La IP se agrupa con
 * {@link ClaveIp} (IPv6 por /64). En memoria (una sola instancia).
 */
@Component
public class LimiteRecuperacion {

    private static final Logger log = LoggerFactory.getLogger(LimiteRecuperacion.class);
    private static final String GLOBAL = "*";

    private final VentanaDeslizante solicitudesPorIp;
    private final VentanaDeslizante solicitudesPorCorreo;
    private final VentanaDeslizante esperaPorCorreo;
    private final VentanaDeslizante solicitudesPorCorreoEIp;
    private final VentanaDeslizante encoladasPorMinuto;
    private final VentanaDeslizante restablecerPorIp;
    private final Clock reloj;

    @Autowired
    public LimiteRecuperacion(@Value("${barberia.recuperacion.max-solicitudes-correo}") int maxPorCorreo,
                              @Value("${barberia.recuperacion.espera-minima-correo}") Duration esperaMinimaCorreo,
                              @Value("${barberia.recuperacion.max-diario-correo-ip}") int maxDiarioPorCorreoEIp,
                              @Value("${barberia.recuperacion.max-solicitudes-ip}") int maxPorIp,
                              @Value("${barberia.recuperacion.max-encoladas-por-minuto}") int maxEncoladasPorMinuto,
                              @Value("${barberia.recuperacion.max-restablecer-ip}") int maxRestablecerPorIp,
                              @Value("${barberia.recuperacion.ventana}") Duration ventana) {
        this(maxPorCorreo, esperaMinimaCorreo, maxDiarioPorCorreoEIp, maxPorIp, maxEncoladasPorMinuto, maxRestablecerPorIp,
                ventana, Clock.systemUTC());
    }

    LimiteRecuperacion(int maxPorCorreo, Duration esperaMinimaCorreo, int maxDiarioPorCorreoEIp, int maxPorIp,
                       int maxEncoladasPorMinuto, int maxRestablecerPorIp, Duration ventana, Clock reloj) {
        this.solicitudesPorIp = new VentanaDeslizante(maxPorIp, ventana);
        this.solicitudesPorCorreo = new VentanaDeslizante(maxPorCorreo, ventana);
        this.esperaPorCorreo = new VentanaDeslizante(1, esperaMinimaCorreo);
        this.solicitudesPorCorreoEIp = new VentanaDeslizante(maxDiarioPorCorreoEIp, Duration.ofHours(24));
        this.encoladasPorMinuto = new VentanaDeslizante(maxEncoladasPorMinuto, Duration.ofMinutes(1));
        this.restablecerPorIp = new VentanaDeslizante(maxRestablecerPorIp, ventana);
        this.reloj = reloj;
    }

    /**
     * Cuenta una solicitud de enlace.
     *
     * @return {@code true} si se debe procesar (encolar); {@code false} si el correo o el total
     *         superaron su límite: se responde igual, pero no se hace nada
     * @throws DemasiadosIntentosException si la IP superó su límite (no se cuenta la solicitud)
     */
    public synchronized boolean reservarSolicitud(String email, String ipRemota) {
        String ip = ClaveIp.de(ipRemota);
        Instant ahora = reloj.instant();
        solicitudesPorIp.limpiarSiToca(ahora);
        solicitudesPorCorreo.limpiarSiToca(ahora);
        esperaPorCorreo.limpiarSiToca(ahora);
        solicitudesPorCorreoEIp.limpiarSiToca(ahora);

        Duration porIp = solicitudesPorIp.espera(ip, ahora);
        if (!porIp.isZero()) {
            throw new DemasiadosIntentosException(DemasiadosIntentosException.MENSAJE_RECUPERACION, porIp);
        }
        solicitudesPorIp.agregar(ip, ahora);

        String correoEIp = email + "|" + ip;
        if (!solicitudesPorCorreo.espera(email, ahora).isZero() || !esperaPorCorreo.espera(email, ahora).isZero()
                || !solicitudesPorCorreoEIp.espera(correoEIp, ahora).isZero()) {
            return false;
        }
        if (!encoladasPorMinuto.espera(GLOBAL, ahora).isZero()) {
            log.warn("Límite global de solicitudes de recuperación de contraseña por minuto superado: "
                    + "se descartó una solicitud");
            return false;
        }
        solicitudesPorCorreo.agregar(email, ahora);
        esperaPorCorreo.agregar(email, ahora);
        solicitudesPorCorreoEIp.agregar(correoEIp, ahora);
        encoladasPorMinuto.agregar(GLOBAL, ahora);
        return true;
    }

    /** @throws DemasiadosIntentosException si la IP superó el límite */
    public synchronized void reservarRestablecer(String ipRemota) {
        String ip = ClaveIp.de(ipRemota);
        Instant ahora = reloj.instant();
        restablecerPorIp.limpiarSiToca(ahora);
        Duration espera = restablecerPorIp.espera(ip, ahora);
        if (!espera.isZero()) {
            throw new DemasiadosIntentosException(DemasiadosIntentosException.MENSAJE_RESTABLECER, espera);
        }
        restablecerPorIp.agregar(ip, ahora);
    }
}
