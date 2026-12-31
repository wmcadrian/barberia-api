package com.barberia.citas;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.barberia.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * F1-02 / F3-03: la base de datos impide que un barbero tenga dos citas activas
 * que se solapen, incluido el margen entre citas.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SolapamientoCitasTest {

    private static final String SEDE = "00000000-0000-0000-0000-000000000001";
    private static final String CLIENTE = "00000000-0000-0000-0000-000000000401";
    private static final String BARBERO = "00000000-0000-0000-0000-000000000201";
    private static final String SERVICIO = "00000000-0000-0000-0000-000000000101";

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void preparar() {
        jdbc.update("DELETE FROM cita");
        jdbc.update("INSERT INTO sede (id, nombre) VALUES (?::uuid, 'Sede de prueba') ON CONFLICT DO NOTHING", SEDE);
        jdbc.update("""
                INSERT INTO cliente (id, email, nombre, telefono)
                VALUES (?::uuid, 'cliente@prueba.pe', 'Cliente', '999999999') ON CONFLICT DO NOTHING""", CLIENTE);
        jdbc.update("""
                INSERT INTO barbero (id, sede_id, nombre, yape_numero)
                VALUES (?::uuid, ?::uuid, 'Barbero', '987654321') ON CONFLICT DO NOTHING""", BARBERO, SEDE);
        jdbc.update("""
                INSERT INTO servicio (id, sede_id, nombre, duracion_min, precio)
                VALUES (?::uuid, ?::uuid, 'Corte de SolapamientoCitasTest', 30, 25) ON CONFLICT DO NOTHING""", SERVICIO, SEDE);
    }

    private void crearCita(String codigo, String inicio, String fin, String estado, String canceladaPor) {
        jdbc.update("""
                INSERT INTO cita (codigo, sede_id, cliente_id, barbero_id, servicio_id, inicio, fin, ocupa_hasta,
                                  precio, estado, origen, modo_adelanto, cancelada_por)
                VALUES (?, ?::uuid, ?::uuid, ?::uuid, ?::uuid, ?::timestamptz, ?::timestamptz,
                        ?::timestamptz + interval '10 minutes', 25, ?, 'INVITADO', 'EN_LINEA', ?)""",
                codigo, SEDE, CLIENTE, BARBERO, SERVICIO, inicio, fin, fin, estado, canceladaPor);
    }

    @Test
    void rechazaUnaCitaQueSeSolapaConOtraActiva() {
        crearCita("111111", "2026-12-07T10:00:00-05:00", "2026-12-07T10:30:00-05:00", "CONFIRMADA", null);

        assertThatThrownBy(() ->
                crearCita("222222", "2026-12-07T10:30:00-05:00", "2026-12-07T11:00:00-05:00", "PENDIENTE_PAGO", null))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aceptaUnaCitaDespuesDelMargen() {
        crearCita("111111", "2026-12-07T10:00:00-05:00", "2026-12-07T10:30:00-05:00", "CONFIRMADA", null);

        assertThatCode(() ->
                crearCita("333333", "2026-12-07T10:40:00-05:00", "2026-12-07T11:10:00-05:00", "PENDIENTE_PAGO", null))
            .doesNotThrowAnyException();
    }

    @Test
    void unaCitaCanceladaNoOcupaElHorario() {
        crearCita("111111", "2026-12-07T10:00:00-05:00", "2026-12-07T10:30:00-05:00", "CANCELADA", "CLIENTE");

        assertThatCode(() ->
                crearCita("444444", "2026-12-07T10:00:00-05:00", "2026-12-07T10:30:00-05:00", "CONFIRMADA", null))
            .doesNotThrowAnyException();
    }
}
