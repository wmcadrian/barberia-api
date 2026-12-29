package com.barberia.clientes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Ficha del cliente. El correo es la llave: existe aunque reserve como invitado,
 * y se vincula a una cuenta cuando se registra con ese mismo correo.
 * Visitas y beneficios se manejan en F3 (fidelización).
 */
@Entity
@Table(name = "cliente")
public class Cliente {

    @Id
    private UUID id;

    @Column(name = "usuario_id")
    private UUID usuarioId;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(nullable = false, length = 120)
    private String nombre;

    @Column(nullable = false, length = 9)
    private String telefono;

    @Column(name = "fecha_nacimiento")
    private LocalDate fechaNacimiento;

    @Column(name = "consentimiento_privacidad_en")
    private Instant consentimientoPrivacidadEn;

    @Column(name = "consentimiento_marketing", nullable = false)
    private boolean consentimientoMarketing;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private Instant creadoEn;

    protected Cliente() {
    }

    /**
     * Ficha nueva de una cuenta registrada. No toma nada de una ficha de invitado con el mismo
     * correo: unirlas exige el correo verificado (otra historia).
     */
    public Cliente(UUID usuarioId, String email, String nombre, String telefono, LocalDate fechaNacimiento,
                   Instant consentimientoPrivacidadEn, boolean consentimientoMarketing) {
        this.id = UUID.randomUUID();
        this.usuarioId = usuarioId;
        this.email = email;
        this.nombre = nombre;
        this.telefono = telefono;
        this.fechaNacimiento = fechaNacimiento;
        this.consentimientoPrivacidadEn = consentimientoPrivacidadEn;
        this.consentimientoMarketing = consentimientoMarketing;
        this.creadoEn = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getUsuarioId() {
        return usuarioId;
    }

    public String getEmail() {
        return email;
    }

    public String getNombre() {
        return nombre;
    }

    public String getTelefono() {
        return telefono;
    }

    public LocalDate getFechaNacimiento() {
        return fechaNacimiento;
    }
}
