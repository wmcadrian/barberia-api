package com.barberia.configuracion;

import java.time.LocalDate;
import java.time.LocalTime;

/** Una fecha en que la barbería abre (no es feriado y ese día de la semana tiene horario), en hora de Lima. */
public record DiaAbierto(LocalDate fecha, LocalTime abre, LocalTime cierra) {
}
