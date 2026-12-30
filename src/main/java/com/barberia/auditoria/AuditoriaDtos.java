package com.barberia.auditoria;

import com.barberia.ZonaNegocio;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import tools.jackson.databind.JsonNode;

/** Parámetros y respuestas de {@code /api/admin/auditoria} (F1-07). */
public final class AuditoriaDtos {

    static final int TAMANO_POR_DEFECTO = 20;
    static final int TAMANO_MAXIMO = 100;
    /** Página máxima: con el tamaño máximo el offset cabe de sobra en un int (sin desborde ni 500). */
    static final int PAGINA_MAXIMA = 10000;
    static final int RETENCION_MESES = 12;

    private AuditoriaDtos() {
    }

    /**
     * Filtros de la consulta (parámetros de la URL, todos opcionales; vacío = sin filtro).
     * {@code desde} y {@code hasta} son días de Lima ({@code yyyy-MM-dd}), ambos inclusive, entre hoy
     * menos 13 meses y mañana ({@link FechaDeAuditoria}). {@code entidad} no se valida contra el
     * catálogo: así se pueden consultar códigos que ya no estén en él.
     */
    @HastaNoAntesDeDesde
    public record FiltroAuditoria(
            @Size(max = 40, message = "debe tener como máximo 40 caracteres") String entidad,
            @Size(max = 40, message = "debe tener como máximo 40 caracteres") String entidadId,
            UUID usuarioId,
            AccionAuditoria accion,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @FechaDeAuditoria LocalDate desde,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @FechaDeAuditoria LocalDate hasta,
            @Min(0) @Max(PAGINA_MAXIMA) Integer pagina,
            @Min(1) @Max(TAMANO_MAXIMO) Integer tamano) {

        public FiltroAuditoria {
            entidad = vacioANulo(entidad);
            entidadId = vacioANulo(entidadId);
            pagina = pagina == null ? 0 : pagina;
            tamano = tamano == null ? TAMANO_POR_DEFECTO : tamano;
        }

        /** Inicio del día {@code desde} en Lima (inclusive), o null. */
        Instant desdeInstante() {
            return desde == null ? null : desde.atStartOfDay(ZonaNegocio.ZONA).toInstant();
        }

        /** Inicio del día siguiente a {@code hasta} en Lima (exclusivo), o null. */
        Instant hastaInstanteExclusivo() {
            return hasta == null ? null : hasta.plusDays(1).atStartOfDay(ZonaNegocio.ZONA).toInstant();
        }

        private static String vacioANulo(String texto) {
            return texto == null || texto.isBlank() ? null : texto.strip();
        }
    }

    /**
     * Un registro. {@code usuarioId} es null para invitados, el sistema o usuarios ya borrados.
     * {@code valorAnterior}/{@code valorNuevo}: el JSON guardado tal cual (objetos), null al crear/borrar.
     */
    public record RegistroAuditoriaResponse(
            long id,
            Instant fecha,
            String actor,
            UUID usuarioId,
            String entidad,
            String etiquetaEntidad,
            String entidadId,
            AccionAuditoria accion,
            String etiquetaAccion,
            JsonNode valorAnterior,
            JsonNode valorNuevo) {
    }

    public record OpcionCatalogo(String codigo, String etiqueta) {
    }

    /** Una entidad auditada con las etiquetas de los campos de sus valores guardados. */
    public record EntidadCatalogo(String codigo, String etiqueta, List<CampoAuditado> campos) {
    }

    /**
     * Entidades (con sus campos) y acciones conocidas, para los filtros y para mostrar el detalle con
     * nombres legibles, y meses que se conservan los registros.
     */
    public record CatalogoAuditoriaResponse(List<EntidadCatalogo> entidades, List<OpcionCatalogo> acciones,
                                            int retencionMeses) {

        static CatalogoAuditoriaResponse actual() {
            return new CatalogoAuditoriaResponse(
                    Arrays.stream(EntidadAuditada.values())
                            .map(e -> new EntidadCatalogo(e.name(), e.etiqueta(), e.campos())).toList(),
                    Arrays.stream(AccionAuditoria.values()).map(a -> new OpcionCatalogo(a.name(), a.etiqueta())).toList(),
                    RETENCION_MESES);
        }
    }
}
