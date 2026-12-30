package com.barberia.auditoria;

import com.barberia.ZonaNegocio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * F1-07: tarea diaria que borra los registros de auditoría de más de 12 meses. El borrado lo hace
 * la función {@code purgar_auditoria()} de la base (V8): es la única vía que el trigger permite y
 * el corte de 12 meses está fijo en la base. En el log solo va la cantidad borrada.
 */
@Component
public class PurgaAuditoria {

    private static final Logger log = LoggerFactory.getLogger(PurgaAuditoria.class);

    private final RegistroAuditoriaRepository registros;

    public PurgaAuditoria(RegistroAuditoriaRepository registros) {
        this.registros = registros;
    }

    @Scheduled(cron = "${barberia.auditoria.purga-cron}", zone = ZonaNegocio.ID)
    @Transactional
    public long purgar() {
        long borrados = registros.purgarAntiguos();
        log.info("Purga de auditoría: {} registros de más de 12 meses borrados", borrados);
        return borrados;
    }
}
