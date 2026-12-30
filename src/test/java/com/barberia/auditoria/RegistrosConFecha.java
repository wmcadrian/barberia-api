package com.barberia.auditoria;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Solo para pruebas: inserta registros de auditoría con una fecha elegida (p. ej. de hace 13 meses).
 *
 * En la base, {@code creado_en} lo pone siempre el trigger {@code tg_auditoria_creado_en} (V8). Para
 * crear filas antiguas, dentro de una sola transacción se desactiva ese trigger, se inserta y se
 * vuelve a activar: {@code ALTER TABLE ... DISABLE TRIGGER} solo lo puede hacer el dueño de la tabla
 * (en las pruebas, el usuario del contenedor, que también corre las migraciones). En producción la
 * API usa un rol que no es dueño (README, "Roles de base de datos en producción"), así que esta vía
 * no existe para ella, y no hay ninguna función ni variable en la base que la abra. Al ser DDL
 * transaccional, si algo falla el trigger queda como estaba.
 */
final class RegistrosConFecha {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaccion;

    RegistrosConFecha(JdbcTemplate jdbc, TransactionTemplate transaccion) {
        this.jdbc = jdbc;
        this.transaccion = transaccion;
    }

    /** Inserta con {@code creado_en} = la expresión SQL dada (p. ej. {@code now() - interval '13 months'}). */
    void insertarConExpresion(String entidad, String entidadId, String actor, String expresionFecha) {
        sinTriggerDeFecha(() -> jdbc.update("""
                INSERT INTO auditoria (actor, entidad, entidad_id, accion, valor_nuevo, creado_en)
                VALUES (?, ?, ?, 'CREAR', '{}'::jsonb, %s)
                """.formatted(expresionFecha), actor, entidad, entidadId));
    }

    void insertar(UUID usuarioId, String actor, String entidad, String entidadId, String accion,
                  String anterior, String nuevo, Instant fecha) {
        sinTriggerDeFecha(() -> jdbc.update("""
                INSERT INTO auditoria (usuario_id, actor, entidad, entidad_id, accion, valor_anterior, valor_nuevo, creado_en)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?)
                """, usuarioId, actor, entidad, entidadId, accion, anterior, nuevo, Timestamp.from(fecha)));
    }

    private void sinTriggerDeFecha(Runnable insercion) {
        transaccion.executeWithoutResult(t -> {
            jdbc.execute("ALTER TABLE auditoria DISABLE TRIGGER tg_auditoria_creado_en");
            insercion.run();
            jdbc.execute("ALTER TABLE auditoria ENABLE TRIGGER tg_auditoria_creado_en");
        });
    }
}
