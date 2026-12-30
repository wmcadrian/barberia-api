package com.barberia.auditoria;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Fragmento de {@link RegistroAuditoriaRepository}: búsqueda con filtros opcionales. */
interface BusquedaAuditoria {

    /**
     * Registros que cumplen los filtros (los nulos no filtran), del más reciente al más antiguo
     * (desempate por id). Rango: {@code desde} inclusive, {@code hasta} exclusivo.
     */
    Page<RegistroAuditoria> buscar(String entidad, String entidadId, UUID usuarioId, AccionAuditoria accion,
                                   Instant desde, Instant hasta, Pageable pagina);
}
