package com.barberia.seguridad;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * F1-03: límite de registros por IP (10 por hora por defecto). Cuenta todos los intentos
 * de registro que pasan la validación, salgan bien o no. La IP se agrupa con {@link ClaveIp}
 * (IPv6 por su prefijo /64). En memoria (una sola instancia).
 */
@Component
public class LimiteRegistros {

    private final VentanaDeslizante porIp;
    private final Clock reloj;

    @Autowired
    public LimiteRegistros(@Value("${barberia.registro.max-por-ip}") int maxPorIp,
                           @Value("${barberia.registro.ventana}") Duration ventana) {
        this(maxPorIp, ventana, Clock.systemUTC());
    }

    LimiteRegistros(int maxPorIp, Duration ventana, Clock reloj) {
        this.porIp = new VentanaDeslizante(maxPorIp, ventana);
        this.reloj = reloj;
    }

    /** @throws DemasiadosIntentosException si la IP superó el límite */
    public synchronized void reservar(String ipRemota) {
        String ip = ClaveIp.de(ipRemota);
        Instant ahora = reloj.instant();
        porIp.limpiarSiToca(ahora);
        Duration espera = porIp.espera(ip, ahora);
        if (!espera.isZero()) {
            throw new DemasiadosIntentosException(DemasiadosIntentosException.MENSAJE_REGISTRO, espera);
        }
        porIp.agregar(ip, ahora);
    }
}
