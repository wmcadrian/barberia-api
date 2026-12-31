package com.barberia.correos;

import static org.assertj.core.api.Assertions.assertThat;

import com.barberia.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** F1-09: V9 sobre una base que ya tenía filas en email_enviado (en otra base del mismo servidor). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MigracionColaCorreosTest {

    @Autowired
    PostgreSQLContainer postgres;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void lasFilasAnterioresSeConservanYLasPendientesPasanAFallido() {
        jdbc.execute("CREATE DATABASE migracion_v9");
        DriverManagerDataSource base = new DriverManagerDataSource(
                postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/migracion_v9"),
                postgres.getUsername(), postgres.getPassword());
        FluentConfiguration flyway = Flyway.configure().dataSource(base).locations("classpath:db/migration");
        flyway.target("8").load().migrate();
        JdbcTemplate vieja = new JdbcTemplate(base);
        vieja.update("""
                INSERT INTO email_enviado (tipo, destinatario, estado, intentos, error, enviado_en) VALUES
                ('PENDIENTE', 'a@barberia.test', 'PENDIENTE', 0, NULL, NULL),
                ('ENVIADO', 'b@barberia.test', 'ENVIADO', 1, NULL, now()),
                ('FALLIDO', 'c@barberia.test', 'FALLIDO', 3, 'motivo', NULL)""");

        flyway.target("9").load().migrate();

        assertThat(vieja.queryForList("SELECT tipo || ':' || estado || ':' || coalesce(error, '-') FROM email_enviado "
                + "WHERE contenido IS NULL ORDER BY destinatario", String.class)).containsExactly(
                "PENDIENTE:FALLIDO:Pendiente anterior a F1-09, sin contenido", "ENVIADO:ENVIADO:-", "FALLIDO:FALLIDO:motivo");
    }
}
