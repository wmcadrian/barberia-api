package com.barberia.seguridad;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Cuenta para iniciar sesión. Los invitados no tienen usuario. */
@Entity
@Table(name = "usuario")
public class Usuario {

    @Id
    private UUID id;

    @Column(nullable = false, length = 254)
    private String email;

    /** Nulo mientras un barbero invitado no acepta la invitación. */
    @Column(name = "hash_contrasena", length = 100)
    private String hashContrasena;

    @Column(nullable = false)
    private boolean verificado;

    @Column(nullable = false)
    private boolean activo = true;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private Instant creadoEn;

    /** F1-05: sube en 1 al restablecer la contraseña; invalida los access y refresh tokens anteriores. */
    @Column(name = "version_credenciales", nullable = false)
    private int versionCredenciales;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "usuario_rol", joinColumns = @JoinColumn(name = "usuario_id"))
    @Column(name = "rol", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private Set<Rol> roles = new HashSet<>();

    protected Usuario() {
    }

    public Usuario(String email, String hashContrasena, Rol... roles) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.hashContrasena = hashContrasena;
        this.creadoEn = Instant.now();
        this.roles = roles.length == 0 ? new HashSet<>() : new HashSet<>(EnumSet.of(roles[0], roles));
    }

    public boolean puedeIniciarSesion() {
        return activo && hashContrasena != null;
    }

    /**
     * F1-05: guarda el hash BCrypt de la nueva contraseña y sube la versión de credenciales,
     * con lo que dejan de valer todos los tokens (access y refresh) emitidos antes.
     */
    public void cambiarContrasena(String nuevoHash) {
        if (nuevoHash == null || nuevoHash.isBlank()) {
            throw new IllegalArgumentException("El hash de la contraseña es obligatorio");
        }
        this.hashContrasena = nuevoHash;
        this.versionCredenciales++;
    }

    public int getVersionCredenciales() {
        return versionCredenciales;
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getHashContrasena() {
        return hashContrasena;
    }

    public boolean isVerificado() {
        return verificado;
    }

    public boolean isActivo() {
        return activo;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

    public Set<Rol> getRoles() {
        return Set.copyOf(roles);
    }
}
