package com.barberia.auditoria;

import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registro de auditoría (base para F1-07). Cualquier módulo lo usa para dejar constancia de un
 * cambio: quién, qué entidad, qué acción y los valores anterior y nuevo (como JSON).
 *
 * Exige una transacción abierta ({@link Propagation#MANDATORY}): la fila se guarda en la misma
 * transacción que el cambio, así que si el cambio se revierte, la auditoría también, y no hay
 * cambio sin su registro.
 *
 * La fecha del registro no la decide la aplicación: la pone la base al insertar ({@code now()} del
 * servidor, trigger {@code tg_auditoria_creado_en}, V8).
 */
@Service
public class AuditoriaService {

    static final int MAX_ENTIDAD = 40;

    private final RegistroAuditoriaRepository registros;
    private final JsonMapper json;

    public AuditoriaService(RegistroAuditoriaRepository registros, JsonMapper json) {
        this.registros = registros;
        this.json = json;
    }

    /**
     * Los valores solo pueden ser {@link ValorAuditable}: records propios de la auditoría con lo
     * mínimo del cambio. Está prohibido pasar entidades, DTOs de la API o datos personales de clientes.
     *
     * @param entidad   tipo de lo que cambió (p. ej. {@code FERIADO}), máximo 40 caracteres
     * @param entidadId id de lo que cambió, máximo 40 caracteres
     * @param anterior  valor antes del cambio (null al crear); se serializa a JSON
     * @param nuevo     valor después del cambio (null al borrar); se serializa a JSON
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(Actor actor, String entidad, String entidadId, AccionAuditoria accion,
                          ValorAuditable anterior, ValorAuditable nuevo) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(accion, "accion");
        exigirTexto(entidad, "entidad");
        exigirTexto(entidadId, "entidadId");
        registros.save(new RegistroAuditoria(actor, entidad, entidadId, accion,
                aJson(anterior), aJson(nuevo)));
    }

    private String aJson(ValorAuditable valor) {
        return valor == null ? null : json.writeValueAsString(valor);
    }

    private static void exigirTexto(String valor, String campo) {
        if (valor == null || valor.isBlank() || valor.length() > MAX_ENTIDAD) {
            throw new IllegalArgumentException(campo + " es obligatorio y de máximo " + MAX_ENTIDAD + " caracteres");
        }
    }
}
