package com.barberia.seguridad;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * F1-03: límite de intentos de login, en una ventana deslizante (15 min por defecto):
 * <ul>
 *   <li>pareja correo + IP: 5 fallos;</li>
 *   <li>correo desde cualquier IP: 20 fallos;</li>
 *   <li>IP con cualquier correo: 50 fallos.</li>
 * </ul>
 * Cada intento se <b>reserva</b> (se cuenta como fallo) en la misma operación sincronizada que
 * comprueba el bloqueo, antes de BCrypt; así varias peticiones simultáneas no pueden probar más
 * contraseñas de las permitidas. Si el login sale bien, {@link #exito} deshace la reserva y
 * reinicia el contador de la pareja correo+IP.
 *
 * La IP se agrupa con {@link ClaveIp} (IPv6 por su prefijo /64).
 *
 * El contador vive en memoria: vale porque la API corre en una sola instancia.
 */
@Component
public class LimiteIntentosLogin {

    private final VentanaDeslizante porPareja;
    private final VentanaDeslizante porCorreo;
    private final VentanaDeslizante porIp;
    private final Clock reloj;

    @Autowired
    public LimiteIntentosLogin(@Value("${barberia.login.max-fallos-correo-ip}") int maxPareja,
                               @Value("${barberia.login.max-fallos-correo}") int maxCorreo,
                               @Value("${barberia.login.max-fallos-ip}") int maxIp,
                               @Value("${barberia.login.ventana}") Duration ventana) {
        this(maxPareja, maxCorreo, maxIp, ventana, Clock.systemUTC());
    }

    LimiteIntentosLogin(int maxPareja, int maxCorreo, int maxIp, Duration ventana, Clock reloj) {
        this.porPareja = new VentanaDeslizante(maxPareja, ventana);
        this.porCorreo = new VentanaDeslizante(maxCorreo, ventana);
        this.porIp = new VentanaDeslizante(maxIp, ventana);
        this.reloj = reloj;
    }

    /**
     * Comprueba el bloqueo y, si no lo hay, cuenta el intento como fallo.
     *
     * @return el instante de la reserva, para pasarlo a {@link #exito} si el login sale bien
     * @throws DemasiadosIntentosException si la pareja, el correo o la IP superaron su límite
     */
    public synchronized Instant reservar(String email, String ipRemota) {
        String ip = ClaveIp.de(ipRemota);
        Instant ahora = reloj.instant();
        porPareja.limpiarSiToca(ahora);
        porCorreo.limpiarSiToca(ahora);
        porIp.limpiarSiToca(ahora);

        Duration espera = max(porPareja.espera(pareja(email, ip), ahora),
                max(porCorreo.espera(email, ahora), porIp.espera(ip, ahora)));
        if (!espera.isZero()) {
            throw new DemasiadosIntentosException(DemasiadosIntentosException.MENSAJE_LOGIN, espera);
        }
        porPareja.agregar(pareja(email, ip), ahora);
        porCorreo.agregar(email, ahora);
        porIp.agregar(ip, ahora);
        return ahora;
    }

    /**
     * Login correcto: reinicia la pareja correo+IP y quita este intento de los contadores del
     * correo y de la IP. Los fallos del correo desde otras IPs se conservan: que el dueño entre
     * no debe limpiar el contador de un ataque distribuido contra su cuenta.
     */
    public synchronized void exito(String email, String ipRemota, Instant reserva) {
        String ip = ClaveIp.de(ipRemota);
        porPareja.borrar(pareja(email, ip));
        porCorreo.quitar(email, reserva);
        porIp.quitar(ip, reserva);
    }

    /**
     * F1-05: la contraseña se restableció con el enlace del correo. Reinicia los fallos de ese
     * correo (y de sus parejas correo+IP) para que el dueño pueda entrar con la nueva; los
     * contadores por IP se conservan.
     */
    public synchronized void reiniciarCorreo(String email) {
        porCorreo.borrar(email);
        String prefijo = email + "|";
        porPareja.borrarSi(clave -> clave.startsWith(prefijo));
    }

    private static String pareja(String email, String ip) {
        return email + "|" + ip;
    }

    private static Duration max(Duration a, Duration b) {
        return a.compareTo(b) >= 0 ? a : b;
    }
}
