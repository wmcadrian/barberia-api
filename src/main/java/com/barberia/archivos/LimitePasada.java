package com.barberia.archivos;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Cuándo dejar una pasada de borrado para la próxima. Con el almacenamiento lento o caído, cada fila gastaría el tiempo
 * máximo de una llamada y la tarea ocuparía durante horas un hilo del planificador, que comparte con los correos.
 *
 * Solo cuentan los fallos del almacenamiento: los propios de una fila (una clave no válida) no deben frenar a las demás.
 */
public final class LimitePasada {

    static final int MAX_FALLOS_SEGUIDOS = 3;
    static final Duration DURACION_MAXIMA = Duration.ofMinutes(5);

    private final Clock reloj;
    private final Instant fin;
    private int fallosSeguidos;

    public LimitePasada(Clock reloj) {
        this.reloj = reloj;
        this.fin = reloj.instant().plus(DURACION_MAXIMA);
    }

    /** Se pregunta antes de cada fila. */
    public boolean alcanzado() {
        return fallosSeguidos >= MAX_FALLOS_SEGUIDOS || !reloj.instant().isBefore(fin);
    }

    public void borrado() {
        fallosSeguidos = 0;
    }

    public void falloDelAlmacen() {
        fallosSeguidos++;
    }
}
