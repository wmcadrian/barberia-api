package com.barberia.configuracion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;

/** Día completo en que la barbería no atiende (F1-06). */
@Entity
@Table(name = "feriado")
class Feriado {

    @Id
    private UUID id;

    @Column(name = "sede_id", nullable = false, updatable = false)
    private UUID sedeId;

    @Column(name = "fecha", nullable = false, updatable = false)
    private LocalDate fecha;

    @Column(name = "descripcion", nullable = false, length = 120, updatable = false)
    private String descripcion;

    protected Feriado() {
    }

    Feriado(UUID sedeId, LocalDate fecha, String descripcion) {
        this.id = UUID.randomUUID();
        this.sedeId = sedeId;
        this.fecha = fecha;
        this.descripcion = descripcion;
    }

    UUID getId() {
        return id;
    }

    LocalDate getFecha() {
        return fecha;
    }

    String getDescripcion() {
        return descripcion;
    }
}
