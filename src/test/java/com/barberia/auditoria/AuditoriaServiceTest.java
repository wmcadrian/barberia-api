package com.barberia.auditoria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.barberia.TestcontainersConfiguration;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** Base de F1-07 usada por F1-06: el registro va en la transacción del cambio. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditoriaServiceTest {

    @Autowired
    AuditoriaService auditoria;

    @Autowired
    TransactionTemplate transaccion;

    @Autowired
    JdbcTemplate jdbc;

    record Valor(String nombre, BigDecimal monto) implements ValorAuditable {
    }

    @Test
    void registraActorEntidadAccionYValoresComoJson() {
        String entidadId = UUID.randomUUID().toString();
        transaccion.executeWithoutResult(t -> auditoria.registrar(Actor.invitado("Invitado de prueba"), "PRUEBA", entidadId,
                AccionAuditoria.ACTUALIZAR, new Valor("antes", new BigDecimal("10.00")), new Valor("después", null)));

        Map<String, Object> fila = jdbc.queryForMap("""
                SELECT usuario_id, actor, accion, valor_anterior->>'nombre' AS anterior,
                       valor_anterior->>'monto' AS monto, valor_nuevo->>'nombre' AS nuevo, creado_en
                FROM auditoria WHERE entidad = 'PRUEBA' AND entidad_id = ?
                """, entidadId);
        assertThat(fila.get("usuario_id")).isNull();
        assertThat(fila.get("actor")).isEqualTo("Invitado de prueba");
        assertThat(fila.get("accion")).isEqualTo("ACTUALIZAR");
        assertThat(fila.get("anterior")).isEqualTo("antes");
        assertThat(fila.get("monto")).isEqualTo("10.00");
        assertThat(fila.get("nuevo")).isEqualTo("después");
        assertThat(fila.get("creado_en")).isNotNull();
    }

    @Test
    void siElCambioSeRevierteLaAuditoriaTambien() {
        String entidadId = UUID.randomUUID().toString();
        transaccion.executeWithoutResult(t -> {
            auditoria.registrar(Actor.sistema(), "PRUEBA", entidadId, AccionAuditoria.CREAR, null, new Valor("a", BigDecimal.ONE));
            t.setRollbackOnly();
        });
        List<Map<String, Object>> filas = jdbc.queryForList("SELECT 1 FROM auditoria WHERE entidad_id = ?", entidadId);
        assertThat(filas).isEmpty();
    }

    @Test
    void sinTransaccionAbiertaNoRegistra() {
        assertThatThrownBy(() -> auditoria.registrar(Actor.sistema(), "PRUEBA", "x", AccionAuditoria.CREAR, null, null))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void elNombreDelActorSeRecortaA120Caracteres() {
        assertThat(Actor.invitado("a".repeat(200)).nombre()).hasSize(120);
        assertThatThrownBy(() -> Actor.invitado(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Actor.usuario(null, "x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unInvitadoNoPuedeUsarUnNombreReservado() {
        for (String reservado : List.of("Sistema", " sistema ", "ADMINISTRADOR", "Barbero")) {
            assertThatThrownBy(() -> Actor.invitado(reservado)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(Actor.invitado("Ana Sistema").nombre()).isEqualTo("Ana Sistema");
        assertThat(Actor.sistema().nombre()).isEqualTo("Sistema");
    }

    @Test
    void laTablaEsDeSoloInsercionEnLaBase() {
        String entidadId = UUID.randomUUID().toString();
        transaccion.executeWithoutResult(t -> auditoria.registrar(Actor.sistema(), "PRUEBA", entidadId,
                AccionAuditoria.CREAR, null, new Valor("x", null)));

        assertThatThrownBy(() -> jdbc.update("UPDATE auditoria SET actor = 'Otro' WHERE entidad_id = ?", entidadId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("solo inserción");
        assertThatThrownBy(() -> jdbc.update("UPDATE auditoria SET usuario_id = NULL WHERE entidad_id = ?", entidadId))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM auditoria WHERE entidad_id = ?", entidadId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("solo inserción");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE auditoria"))
                .isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT actor FROM auditoria WHERE entidad_id = ?", String.class, entidadId))
                .isEqualTo("Sistema");
    }

    @Test
    void alBorrarUnUsuarioSusRegistrosSeConservanSinElVinculo() {
        UUID usuarioId = UUID.randomUUID();
        jdbc.update("INSERT INTO usuario (id, email) VALUES (?, ?)", usuarioId, "auditoria-" + usuarioId + "@barberia.test");
        String entidadId = UUID.randomUUID().toString();
        transaccion.executeWithoutResult(t -> auditoria.registrar(Actor.usuario(usuarioId, "Administrador"), "PRUEBA",
                entidadId, AccionAuditoria.ACTUALIZAR, new Valor("a", null), new Valor("b", null)));

        jdbc.update("DELETE FROM usuario WHERE id = ?", usuarioId);

        Map<String, Object> fila = jdbc.queryForMap(
                "SELECT usuario_id, actor, valor_nuevo->>'nombre' AS nuevo FROM auditoria WHERE entidad_id = ?", entidadId);
        assertThat(fila.get("usuario_id")).isNull();
        assertThat(fila.get("actor")).isEqualTo("Administrador");
        assertThat(fila.get("nuevo")).isEqualTo("b");
    }
}
