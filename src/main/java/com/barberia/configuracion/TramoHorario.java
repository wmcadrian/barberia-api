package com.barberia.configuracion;

import java.time.DayOfWeek;
import java.time.LocalTime;

/** Horario de apertura de un día de la semana, en hora local del negocio. */
public record TramoHorario(DayOfWeek dia, LocalTime abre, LocalTime cierra) {
}
