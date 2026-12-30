package com.barberia.auditoria;

import com.barberia.Pagina;
import com.barberia.auditoria.AuditoriaDtos.CatalogoAuditoriaResponse;
import com.barberia.auditoria.AuditoriaDtos.FiltroAuditoria;
import com.barberia.auditoria.AuditoriaDtos.RegistroAuditoriaResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F1-07: consulta del registro de auditoría para el admin. Solo lectura; los valores guardados ya son
 * {@link ValorAuditable} (sin datos de contacto de clientes) y el actor es un nombre visible.
 */
@Service
public class AuditoriaConsultaService {

    private final RegistroAuditoriaRepository registros;
    private final JsonMapper json;

    public AuditoriaConsultaService(RegistroAuditoriaRepository registros, JsonMapper json) {
        this.registros = registros;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public Pagina<RegistroAuditoriaResponse> buscar(FiltroAuditoria filtro) {
        var pagina = registros.buscar(filtro.entidad(), filtro.entidadId(), filtro.usuarioId(), filtro.accion(),
                filtro.desdeInstante(), filtro.hastaInstanteExclusivo(),
                PageRequest.of(filtro.pagina(), filtro.tamano()));
        return Pagina.de(pagina, this::aRespuesta);
    }

    public CatalogoAuditoriaResponse catalogo() {
        return CatalogoAuditoriaResponse.actual();
    }

    private RegistroAuditoriaResponse aRespuesta(RegistroAuditoria r) {
        return new RegistroAuditoriaResponse(r.getId(), r.getCreadoEn(), r.getActor(), r.getUsuarioId(),
                r.getEntidad(), EntidadAuditada.etiquetaDe(r.getEntidad()), r.getEntidadId(),
                r.getAccion(), r.getAccion().etiqueta(), aJson(r.getValorAnterior()), aJson(r.getValorNuevo()));
    }

    private JsonNode aJson(String valor) {
        return valor == null ? null : json.readTree(valor);
    }
}
