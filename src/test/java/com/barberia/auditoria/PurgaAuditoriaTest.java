package com.barberia.auditoria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.barberia.TestcontainersConfiguration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** F1-07: los registros se conservan 12 meses y solo la purga de la base los borra. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PurgaAuditoriaTest {

    @Autowired
    PurgaAuditoria purga;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transaccion;

    @Test
    void borraLoDeMasDe12MesesYConservaLoDe12MesesOMenos() {
        String id = UUID.randomUUID().toString();
        insertar(id, "13 meses", "now() - interval '13 months'");
        insertar(id, "12 meses y 1 día", "now() - interval '12 months' - interval '1 day'");
        insertar(id, "12 meses menos 1 hora", "now() - interval '12 months' + interval '1 hour'");
        insertar(id, "1 mes", "now() - interval '1 month'");
        insertar(id, "hoy", "now()");

        long borrados = purga.purgar();

        assertThat(borrados).isGreaterThanOrEqualTo(2);
        assertThat(jdbc.queryForList("SELECT actor FROM auditoria WHERE entidad_id = ? ORDER BY creado_en", String.class, id))
                .containsExactly("12 meses menos 1 hora", "1 mes", "hoy");
        // Sin nada viejo, no borra nada
        assertThat(purga.purgar()).isZero();
    }

    @Test
    void unDeleteDirectoSigueFallandoAunqueElRegistroSeaViejo() {
        String id = UUID.randomUUID().toString();
        insertar(id, "viejo", "now() - interval '13 months'");
        insertar(id, "reciente", "now()");

        assertThatThrownBy(() -> jdbc.update("DELETE FROM auditoria WHERE entidad_id = ?", id))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("solo inserción");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE auditoria")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE auditoria SET actor = 'x' WHERE entidad_id = ?", id))
                .isInstanceOf(DataAccessException.class);
        assertThat(cuantos(id)).isEqualTo(2);
    }

    @Test
    void aunConLaVariableDePurgaNoSeBorraNadaDe12MesesOMenos() {
        String id = UUID.randomUUID().toString();
        insertar(id, "reciente", "now() - interval '11 months'");

        assertThatThrownBy(() -> transaccion.executeWithoutResult(t -> {
            jdbc.execute("SET LOCAL barberia.purga_auditoria = 'on'");
            jdbc.update("DELETE FROM auditoria WHERE entidad_id = ?", id);
        })).isInstanceOf(DataAccessException.class).hasMessageContaining("solo inserción");
        assertThat(cuantos(id)).isEqualTo(1);
    }

    @Test
    void trasLaPurgaLaVariableNoQuedaActivaEnLaTransaccion() {
        String id = UUID.randomUUID().toString();
        assertThatThrownBy(() -> transaccion.executeWithoutResult(t -> {
            jdbc.queryForObject("SELECT purgar_auditoria()", Long.class);
            insertar(id, "viejo", "now() - interval '13 months'");
            jdbc.update("DELETE FROM auditoria WHERE entidad_id = ?", id);
        })).isInstanceOf(DataAccessException.class).hasMessageContaining("solo inserción");
    }

    @Test
    void laFechaDelRegistroLaPoneLaBaseAunqueSeEnvieOtra() {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO auditoria (actor, entidad, entidad_id, accion, valor_nuevo, creado_en)
                VALUES ('falso viejo', 'PRUEBA', ?, 'CREAR', '{}'::jsonb, now() - interval '13 months')
                """, id);
        jdbc.update("""
                INSERT INTO auditoria (actor, entidad, entidad_id, accion, valor_nuevo, creado_en)
                VALUES ('falso futuro', 'PRUEBA', ?, 'CREAR', '{}'::jsonb, now() + interval '1 year')
                """, id);

        Integer cercaDeAhora = jdbc.queryForObject("""
                SELECT count(*) FROM auditoria
                WHERE entidad_id = ? AND creado_en BETWEEN now() - interval '1 minute' AND now() + interval '1 minute'
                """, Integer.class, id);
        assertThat(cercaDeAhora).isEqualTo(2);
        purga.purgar();
        assertThat(cuantos(id)).isEqualTo(2);
    }

    @Test
    void elCorteDe12MesesSeCalculaEnUtc() {
        for (String funcion : List.of("purgar_auditoria", "auditoria_solo_insercion")) {
            String[] config = jdbc.queryForObject("SELECT proconfig FROM pg_proc WHERE proname = ?",
                    (rs, n) -> (String[]) rs.getArray(1).getArray(), funcion);
            assertThat(config).as(funcion).contains("TimeZone=UTC");
        }
    }

    /** Con la fecha elegida (sin el trigger que la fija; ver {@link RegistrosConFecha}). */
    private void insertar(String entidadId, String actor, String creadoEn) {
        new RegistrosConFecha(jdbc, transaccion).insertarConExpresion("PRUEBA", entidadId, actor, creadoEn);
    }

    private int cuantos(String entidadId) {
        return jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ?", Integer.class, entidadId);
    }
}
