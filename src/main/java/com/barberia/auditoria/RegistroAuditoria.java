package com.barberia.auditoria;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.Immutable;

/**
 * Una fila de la tabla {@code auditoria}: solo se inserta, nunca se modifica.
 * Los valores anterior y nuevo llegan ya serializados a JSON y se guardan como {@code jsonb}.
 */
@Entity
@Table(name = "auditoria")
@Immutable
class RegistroAuditoria {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "usuario_id", updatable = false)
    private UUID usuarioId;

    @Column(name = "actor", nullable = false, length = 120, updatable = false)
    private String actor;

    @Column(name = "entidad", nullable = false, length = 40, updatable = false)
    private String entidad;

    @Column(name = "entidad_id", nullable = false, length = 40, updatable = false)
    private String entidadId;

    @Enumerated(EnumType.STRING)
    @Column(name = "accion", nullable = false, length = 40, updatable = false)
    private AccionAuditoria accion;

    @Column(name = "valor_anterior", columnDefinition = "jsonb", updatable = false)
    @ColumnTransformer(write = "?::jsonb")
    private String valorAnterior;

    @Column(name = "valor_nuevo", columnDefinition = "jsonb", updatable = false)
    @ColumnTransformer(write = "?::jsonb")
    private String valorNuevo;

    /** Lo pone la base al insertar (trigger tg_auditoria_creado_en, V8): la aplicación no lo envía. */
    @Generated
    @Column(name = "creado_en", nullable = false, insertable = false, updatable = false)
    private Instant creadoEn;

    protected RegistroAuditoria() {
    }

    RegistroAuditoria(Actor actor, String entidad, String entidadId, AccionAuditoria accion,
                      String valorAnterior, String valorNuevo) {
        this.usuarioId = actor.usuarioId();
        this.actor = actor.nombre();
        this.entidad = entidad;
        this.entidadId = entidadId;
        this.accion = accion;
        this.valorAnterior = valorAnterior;
        this.valorNuevo = valorNuevo;
    }

    Long getId() {
        return id;
    }

    UUID getUsuarioId() {
        return usuarioId;
    }

    String getActor() {
        return actor;
    }

    String getEntidad() {
        return entidad;
    }

    String getEntidadId() {
        return entidadId;
    }

    AccionAuditoria getAccion() {
        return accion;
    }

    /** JSON tal como se guardó (o null). */
    String getValorAnterior() {
        return valorAnterior;
    }

    /** JSON tal como se guardó (o null). */
    String getValorNuevo() {
        return valorNuevo;
    }

    Instant getCreadoEn() {
        return creadoEn;
    }
}
