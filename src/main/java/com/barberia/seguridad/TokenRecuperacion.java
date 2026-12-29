package com.barberia.seguridad;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * F1-05: enlace para restablecer la contraseña. De un solo uso y con vencimiento corto.
 * Solo se guarda el hash SHA-256 del token que va en el enlace.
 */
@Entity
@Table(name = "token_recuperacion")
public class TokenRecuperacion {

    @Id
    private UUID id;

    @Column(name = "usuario_id", nullable = false, updatable = false)
    private UUID usuarioId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "hash", nullable = false, updatable = false, length = 64)
    private String hash;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private Instant creadoEn;

    @Column(name = "vence_en", nullable = false, updatable = false)
    private Instant venceEn;

    @Column(name = "usado_en")
    private Instant usadoEn;

    @Column(name = "invalidado_en")
    private Instant invalidadoEn;

    protected TokenRecuperacion() {
    }

    public TokenRecuperacion(UUID usuarioId, String hash, Instant creadoEn, Duration duracion) {
        this.id = UUID.randomUUID();
        this.usuarioId = usuarioId;
        this.hash = hash;
        this.creadoEn = creadoEn;
        this.venceEn = creadoEn.plus(duracion);
    }

    /** Ni usado, ni invalidado por otro enlace más nuevo, ni vencido. */
    public boolean sePuedeUsar(Instant ahora) {
        return usadoEn == null && invalidadoEn == null && venceEn.isAfter(ahora);
    }

    public void marcarUsado(Instant ahora) {
        this.usadoEn = ahora;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUsuarioId() {
        return usuarioId;
    }

    public Instant getVenceEn() {
        return venceEn;
    }
}
