package com.barberia.auditoria;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Quién hizo el cambio que se audita. {@code usuarioId} es nulo si no hay cuenta (invitado o sistema).
 * {@code nombre} es el nombre visible que se guarda en la columna {@code actor}: nunca un dato de
 * contacto (correo, teléfono).
 */
public record Actor(UUID usuarioId, String nombre) {

    static final int MAX_NOMBRE = 120;
    static final String SISTEMA = "Sistema";
    /** Nombres que solo pone el backend: un invitado no puede hacerse pasar por ellos. */
    static final Set<String> RESERVADOS = Set.of("sistema", "administrador", "barbero");

    public Actor {
        if (nombre == null || nombre.isBlank()) {
            throw new IllegalArgumentException("El nombre del actor es obligatorio");
        }
        nombre = nombre.strip();
        if (nombre.length() > MAX_NOMBRE) {
            nombre = nombre.substring(0, MAX_NOMBRE);
        }
    }

    /**
     * Un usuario con cuenta (admin, barbero o cliente). El nombre lo da
     * {@code CuentaService.nombreVisible}, nunca la petición.
     */
    public static Actor usuario(UUID usuarioId, String nombre) {
        if (usuarioId == null) {
            throw new IllegalArgumentException("El id del usuario es obligatorio");
        }
        return new Actor(usuarioId, nombre);
    }

    /**
     * Un invitado sin cuenta (p. ej. al gestionar su reserva por enlace).
     *
     * El nombre debe salir de datos ya guardados (el nombre de la cita o de su ficha), nunca del
     * cuerpo ni de los parámetros de la petición en curso. No puede ser un nombre reservado
     * ("Sistema", "Administrador", "Barbero").
     */
    public static Actor invitado(String nombre) {
        if (nombre != null && RESERVADOS.contains(nombre.strip().toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("El nombre del invitado no puede ser un nombre reservado");
        }
        return new Actor(null, nombre);
    }

    /** Procesos automáticos (vencimientos, tareas programadas). */
    public static Actor sistema() {
        return new Actor(null, SISTEMA);
    }
}
