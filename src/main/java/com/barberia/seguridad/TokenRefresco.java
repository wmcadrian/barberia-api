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
 * F1-03: refresh token rotativo. Solo se guarda el hash SHA-256 del valor opaco.
 * Todos los tokens de una misma sesión comparten la "familia" y el vencimiento absoluto
 * de la sesión ({@code sesionVenceEn}).
 */
@Entity
@Table(name = "token_refresco")
public class TokenRefresco {

    @Id
    private UUID id;

    @Column(name = "usuario_id", nullable = false, updatable = false)
    private UUID usuarioId;

    @Column(name = "familia", nullable = false, updatable = false)
    private UUID familia;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "hash", nullable = false, updatable = false, length = 64)
    private String hash;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private Instant creadoEn;

    @Column(name = "vence_en", nullable = false, updatable = false)
    private Instant venceEn;

    @Column(name = "sesion_vence_en", nullable = false, updatable = false)
    private Instant sesionVenceEn;

    /** Versión de credenciales del usuario al crearse (F1-05): si ya no coincide, no renueva. */
    @Column(name = "version_credenciales", nullable = false, updatable = false)
    private int versionCredenciales;

    @Column(name = "usado_en")
    private Instant usadoEn;

    @Column(name = "revocado_en")
    private Instant revocadoEn;

    protected TokenRefresco() {
    }

    /** El token vence en {@code duracion}, pero nunca después del vencimiento absoluto de la sesión. */
    public TokenRefresco(UUID usuarioId, int versionCredenciales, UUID familia, String hash, Instant creadoEn,
                         Duration duracion, Instant sesionVenceEn) {
        this.id = UUID.randomUUID();
        this.usuarioId = usuarioId;
        this.versionCredenciales = versionCredenciales;
        this.familia = familia;
        this.hash = hash;
        this.creadoEn = creadoEn;
        Instant normal = creadoEn.plus(duracion);
        this.venceEn = normal.isBefore(sesionVenceEn) ? normal : sesionVenceEn;
        this.sesionVenceEn = sesionVenceEn;
    }

    public boolean fueRevocado() {
        return revocadoEn != null;
    }

    public boolean fueUsado() {
        return usadoEn != null;
    }

    /** Usado por rotación (no revocado) hace menos de {@code gracia}: probablemente una renovación simultánea. */
    public boolean usadoDentroDeLaGracia(Instant ahora, Duration gracia) {
        return usadoEn != null && revocadoEn == null && usadoEn.plus(gracia).isAfter(ahora);
    }

    /** Creado antes de un cambio de contraseña del usuario (F1-05). */
    public boolean deOtraVersionDeCredenciales(int versionActual) {
        return versionCredenciales != versionActual;
    }

    public boolean vencio(Instant ahora) {
        return !venceEn.isAfter(ahora);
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

    public UUID getFamilia() {
        return familia;
    }

    public Instant getVenceEn() {
        return venceEn;
    }

    public Instant getSesionVenceEn() {
        return sesionVenceEn;
    }
}
