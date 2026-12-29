package com.barberia.configuracion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcType;
import org.hibernate.type.descriptor.jdbc.LocalTimeJdbcType;

/** Tramo de apertura de un día de la semana (uno por día; sin fila = cerrado). Horas locales de Lima. */
@Entity
@Table(name = "horario_apertura")
class HorarioApertura {

    @Id
    private UUID id;

    @Column(name = "sede_id", nullable = false, updatable = false)
    private UUID sedeId;

    /** ISO: 1 = lunes ... 7 = domingo. */
    @Column(name = "dia_semana", nullable = false, updatable = false)
    private short diaSemana;

    // Hora local tal cual: sin JdbcType, Hibernate la desplazaría por hibernate.jdbc.time_zone=UTC.
    @JdbcType(LocalTimeJdbcType.class)
    @Column(name = "abre", nullable = false)
    private LocalTime abre;

    @JdbcType(LocalTimeJdbcType.class)
    @Column(name = "cierra", nullable = false)
    private LocalTime cierra;

    protected HorarioApertura() {
    }

    HorarioApertura(UUID sedeId, DayOfWeek dia, LocalTime abre, LocalTime cierra) {
        this.id = UUID.randomUUID();
        this.sedeId = sedeId;
        this.diaSemana = (short) dia.getValue();
        cambiarHoras(abre, cierra);
    }

    void cambiarHoras(LocalTime abre, LocalTime cierra) {
        if (!cierra.isAfter(abre)) {
            throw new IllegalArgumentException("La hora de cierre debe ser posterior a la de apertura");
        }
        this.abre = abre;
        this.cierra = cierra;
    }

    DayOfWeek getDia() {
        return DayOfWeek.of(diaSemana);
    }

    LocalTime getAbre() {
        return abre;
    }

    LocalTime getCierra() {
        return cierra;
    }

    TramoHorario tramo() {
        return new TramoHorario(getDia(), abre, cierra);
    }
}
