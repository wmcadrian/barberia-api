package com.barberia;

import java.time.ZoneId;

/**
 * Zona horaria del negocio: única fuente para todo el backend (CLAUDE.md). Es fija: la base la
 * exige con {@code ck_sede_zona_horaria} y no se configura por propiedades ni por la API.
 * En la base todo se guarda en UTC; esta zona solo sirve para calcular fechas y horas locales.
 */
public final class ZonaNegocio {

    /** Constante de compilación para anotaciones (p. ej. {@code @Scheduled(zone = ZonaNegocio.ID)}). */
    public static final String ID = "America/Lima";

    public static final ZoneId ZONA = ZoneId.of(ID);

    private ZonaNegocio() {
    }
}
