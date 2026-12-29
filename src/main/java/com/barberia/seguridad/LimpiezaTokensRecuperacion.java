package com.barberia.seguridad;

import com.barberia.ZonaNegocio;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** F1-05: tarea diaria que borra los enlaces para restablecer la contraseña ya vencidos. */
@Component
public class LimpiezaTokensRecuperacion {

    private static final Logger log = LoggerFactory.getLogger(LimpiezaTokensRecuperacion.class);

    private final TokenRecuperacionRepository enlaces;

    public LimpiezaTokensRecuperacion(TokenRecuperacionRepository enlaces) {
        this.enlaces = enlaces;
    }

    @Scheduled(cron = "${barberia.recuperacion.limpieza-cron}", zone = ZonaNegocio.ID)
    @Transactional
    public int limpiar() {
        int borrados = enlaces.borrarVencidos(Instant.now());
        log.info("Limpieza de enlaces para restablecer la contraseña: {} borrados", borrados);
        return borrados;
    }
}
