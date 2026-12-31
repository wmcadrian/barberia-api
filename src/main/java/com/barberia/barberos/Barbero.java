package com.barberia.barberos;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** Un barbero. Por ahora solo lo que necesitan los servicios (F2-01); su gestión es F2-02. */
@Entity
@Table(name = "barbero")
class Barbero {

    @Id
    private UUID id;

    @Column(name = "nombre", nullable = false, length = 120)
    private String nombre;

    @Column(name = "yape_numero", length = 9)
    private String yapeNumero;

    @Column(name = "activo", nullable = false)
    private boolean activo;

    protected Barbero() {
    }

    UUID getId() {
        return id;
    }

    String getNombre() {
        return nombre;
    }

    boolean isActivo() {
        return activo;
    }

    /** Sin Yape no puede recibir el adelanto, así que no aparece en la reserva en línea (F2-02). */
    boolean tieneYape() {
        return yapeNumero != null;
    }
}
