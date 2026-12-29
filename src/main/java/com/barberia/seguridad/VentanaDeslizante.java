package com.barberia.seguridad;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Contador de eventos por clave en una ventana deslizante: como máximo {@code max} eventos
 * dentro de {@code ventana}. No es seguro entre hilos: quien lo usa debe sincronizar.
 */
final class VentanaDeslizante {

    private final int max;
    private final Duration ventana;
    private final Map<String, Deque<Instant>> eventos = new HashMap<>();
    private Instant ultimaLimpieza = Instant.MIN;

    VentanaDeslizante(int max, Duration ventana) {
        if (max < 1 || ventana.isNegative() || ventana.isZero()) {
            throw new IllegalArgumentException("El límite y la ventana deben ser positivos");
        }
        this.max = max;
        this.ventana = ventana;
    }

    /** Cuánto falta para que la clave pueda sumar otro evento; cero si ya puede. */
    Duration espera(String clave, Instant ahora) {
        Deque<Instant> lista = eventos.get(clave);
        if (lista == null) {
            return Duration.ZERO;
        }
        descartarViejos(lista, ahora);
        if (lista.isEmpty()) {
            eventos.remove(clave);
            return Duration.ZERO;
        }
        if (lista.size() < max) {
            return Duration.ZERO;
        }
        // Se libera cuando el más antiguo de los últimos "max" eventos sale de la ventana.
        return Duration.between(ahora, lista.peekFirst().plus(ventana));
    }

    void agregar(String clave, Instant ahora) {
        Deque<Instant> lista = eventos.computeIfAbsent(clave, c -> new ArrayDeque<>());
        descartarViejos(lista, ahora);
        lista.addLast(ahora);
        while (lista.size() > max) {
            lista.removeFirst();
        }
    }

    /** Quita un evento concreto (por ejemplo, la reserva de un intento que salió bien). */
    void quitar(String clave, Instant instante) {
        Deque<Instant> lista = eventos.get(clave);
        if (lista != null) {
            lista.removeLastOccurrence(instante);
            if (lista.isEmpty()) {
                eventos.remove(clave);
            }
        }
    }

    void borrar(String clave) {
        eventos.remove(clave);
    }

    void borrarSi(Predicate<String> condicion) {
        eventos.keySet().removeIf(condicion);
    }

    /** Evita que el mapa crezca sin límite con claves que ya no tienen eventos recientes. */
    void limpiarSiToca(Instant ahora) {
        if (ultimaLimpieza.plus(ventana).isAfter(ahora)) {
            return;
        }
        eventos.values().forEach(lista -> descartarViejos(lista, ahora));
        eventos.values().removeIf(Deque::isEmpty);
        ultimaLimpieza = ahora;
    }

    private void descartarViejos(Deque<Instant> lista, Instant ahora) {
        Instant limite = ahora.minus(ventana);
        while (!lista.isEmpty() && !lista.peekFirst().isAfter(limite)) {
            lista.removeFirst();
        }
    }
}
