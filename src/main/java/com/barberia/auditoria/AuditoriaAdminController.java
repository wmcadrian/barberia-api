package com.barberia.auditoria;

import com.barberia.Pagina;
import com.barberia.auditoria.AuditoriaDtos.CatalogoAuditoriaResponse;
import com.barberia.auditoria.AuditoriaDtos.FiltroAuditoria;
import com.barberia.auditoria.AuditoriaDtos.RegistroAuditoriaResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** F1-07: consulta de la auditoría (solo rol ADMIN, por la ruta). */
@RestController
@RequestMapping("/api/admin/auditoria")
public class AuditoriaAdminController {

    private final AuditoriaConsultaService consulta;

    public AuditoriaAdminController(AuditoriaConsultaService consulta) {
        this.consulta = consulta;
    }

    /**
     * Filtros y paginación por parámetros de la URL (ver {@link FiltroAuditoria}). El parámetro
     * {@code entidad} no se valida contra el catálogo a propósito: permite consultar registros con
     * códigos antiguos o que ya no estén en {@link EntidadAuditada} (un código desconocido solo da 0
     * resultados).
     */
    @GetMapping
    public Pagina<RegistroAuditoriaResponse> buscar(@Valid FiltroAuditoria filtro) {
        return consulta.buscar(filtro);
    }

    /** Entidades (con las etiquetas de sus campos), acciones y meses de retención. */
    @GetMapping("/catalogo")
    public CatalogoAuditoriaResponse catalogo() {
        return consulta.catalogo();
    }
}
