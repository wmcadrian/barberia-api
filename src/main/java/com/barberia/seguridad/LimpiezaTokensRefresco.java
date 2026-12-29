package com.barberia.seguridad;

import com.barberia.ZonaNegocio;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** F1-03: tarea diaria que borra de la tabla los refresh tokens que ya no sirven. */
@Component
public class LimpiezaTokensRefresco {

    private static final Logger log = LoggerFactory.getLogger(LimpiezaTokensRefresco.class);

    private final TokenRefrescoRepository refrescos;
    private final Duration retencionRevocados;

    public LimpiezaTokensRefresco(TokenRefrescoRepository refrescos,
                                  @Value("${barberia.refresco.retencion-revocados}") Duration retencionRevocados) {
        this.refrescos = refrescos;
        this.retencionRevocados = retencionRevocados;
    }

    @Scheduled(cron = "${barberia.refresco.limpieza-cron}", zone = ZonaNegocio.ID)
    @Transactional
    public int limpiar() {
        Instant ahora = Instant.now();
        int borrados = refrescos.borrarCaducados(ahora, ahora.minus(retencionRevocados));
        log.info("Limpieza de refresh tokens: {} borrados", borrados);
        return borrados;
    }
}
