package com.barberia.barberos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.barberia.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** F2-01: V11 sobre una base con servicios, la semilla dev después de V11, y las reglas en la propia base. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MigracionServiciosTest {

    @Autowired
    PostgreSQLContainer postgres;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void v11LimpiaLosNombresAceptaLaSemillaYLimitaDuracionYNombre() {
        jdbc.execute("CREATE DATABASE migracion_v11");
        DriverManagerDataSource datos = new DriverManagerDataSource(
                postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/migracion_v11"),
                postgres.getUsername(), postgres.getPassword());
        JdbcTemplate base = new JdbcTemplate(datos);
        Flyway.configure().dataSource(datos).locations("classpath:db/migration").target("10").load().migrate();
        insertar(base, "  Tinte\u00a0  básico ", 45);

        Flyway.configure().dataSource(datos).locations("classpath:db/migration", "classpath:db/seed").load().migrate();

        assertThat(base.queryForList("SELECT nombre FROM servicio", String.class))
                .containsExactlyInAnyOrder("Tinte básico", "Corte clásico", "Fade", "Barba", "Corte + barba");

        for (int duracion : new int[] {0, 7, 245}) {
            assertThatThrownBy(() -> insertar(base, "Duración " + duracion, duracion))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        for (String nombre : new String[] {"", " ", " Otro", "Otro ", "Otro  más", "Otro\u00a0más"}) {
            assertThatThrownBy(() -> insertar(base, nombre, 30)).hasMessageContaining("ck_servicio_nombre");
        }
        // Sin distinguir mayúsculas, también con tilde
        assertThatThrownBy(() -> insertar(base, "CORTE CLÁSICO", 30)).hasMessageContaining("ux_servicio_nombre");
        base.update("UPDATE servicio SET activo = false WHERE nombre = 'Fade'");
        assertThatThrownBy(() -> insertar(base, "fade", 30)).hasMessageContaining("ux_servicio_nombre");
        insertar(base, "Mínimo", 5);
        insertar(base, "Máximo", 240);
    }

    private static void insertar(JdbcTemplate base, String nombre, int duracion) {
        base.update("INSERT INTO servicio (sede_id, nombre, duracion_min, precio) SELECT id, ?, ?, 25 FROM sede",
                nombre, duracion);
    }
}
