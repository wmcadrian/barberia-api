package com.barberia.correos;

import com.barberia.ZonaNegocio;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** F1-09: tarea diaria que borra el registro de correos de más de 90 días (lleva el correo de los clientes). */
@Component
public class PurgaCorreos {

    static final Duration RETENCION = Duration.ofDays(90);

    private static final Logger log = LoggerFactory.getLogger(PurgaCorreos.class);

    private final EmailEnviadoRepository correos;
    private final Clock reloj;

    @Autowired
    PurgaCorreos(EmailEnviadoRepository correos) {
        this(correos, Clock.systemUTC());
    }

    PurgaCorreos(EmailEnviadoRepository correos, Clock reloj) {
        this.correos = correos;
        this.reloj = reloj;
    }

    @Scheduled(cron = "${barberia.correos.purga-cron}", zone = ZonaNegocio.ID)
    @Transactional
    public int purgar() {
        int borrados = correos.borrarAnterioresA(reloj.instant().minus(RETENCION));
        log.info("Purga de correos: {} registros de más de 90 días borrados", borrados);
        return borrados;
    }
}
