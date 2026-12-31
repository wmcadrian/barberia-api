package com.barberia.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.barberia.TestcontainersConfiguration;
import com.barberia.archivos.AlmacenDePrueba;
import com.barberia.archivos.ArchivosService;
import com.barberia.archivos.TipoArchivo;
import com.barberia.seguridad.RelojManual;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

/** F1-10: las capturas de pago se borran 30 días después de la cita, contra un S3 simulado. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class PurgaCapturasTest {

    /** De noche en Lima ya es el día siguiente en UTC. */
    private static final OffsetDateTime CITA = OffsetDateTime.parse("2026-11-30T21:30:00-05:00");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JdbcClient cliente;

    @Autowired
    PlatformTransactionManager transacciones;

    /** La de la aplicación: en las pruebas arranca sin almacenamiento. */
    @Autowired
    PurgaCapturas sinConfigurar;

    private final AlmacenDePrueba s3 = AlmacenDePrueba.obtener();
    private final RelojManual reloj = new RelojManual(CITA.plusDays(30).toInstant());
    private ArchivosService archivos;
    private UUID barbero;
    private UUID clienteId;
    private UUID servicio;
    private int numero;

    @BeforeEach
    void preparar() {
        archivos = spy(s3.servicio(transacciones));
        jdbc.update("DELETE FROM cita");
        UUID sede = jdbc.queryForObject("SELECT id FROM sede", UUID.class);
        barbero = UUID.randomUUID();
        clienteId = UUID.randomUUID();
        servicio = UUID.randomUUID();
        jdbc.update("INSERT INTO cliente (id, email, nombre, telefono) VALUES (?, ?, 'Cliente', '999999999')", clienteId,
                clienteId + "@barberia.test");
        jdbc.update("INSERT INTO barbero (id, sede_id, nombre) VALUES (?, ?, 'Barbero')", barbero, sede);
        jdbc.update("INSERT INTO servicio (id, sede_id, nombre, duracion_min, precio) VALUES (?, ?, ?, 30, 25)",
                servicio, sede, "Corte " + servicio);
    }

    @Test
    void borraALos30DiasExactosDeLaCitaYNoAntes() {
        UUID pago = pagoConCaptura(CITA, "COMPLETADA");
        String clave = clave(pago);
        reloj.avanzar(Duration.ofSeconds(-1));

        assertThat(purga().purgar()).isZero();
        assertThat(clave(pago)).isEqualTo(clave);
        assertThat(s3.existe(clave)).isTrue();

        reloj.avanzar(Duration.ofSeconds(1));
        assertThat(purga().purgar()).isEqualTo(1);
        assertThat(clave(pago)).isNull();
        assertThat(s3.existe(clave)).isFalse();

        assertThat(purga().purgar()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDIENTE_PAGO", "PAGO_POR_VALIDAR", "PAGO_OBSERVADO", "CONFIRMADA", "COMPLETADA", "NO_ASISTIO",
        "SIN_CERRAR", "CANCELADA"})
    void cuentaDesdeLaCitaEnTodosLosEstados(String estado) {
        UUID vencida = pagoConCaptura(CITA, estado);
        UUID reciente = pagoConCaptura(CITA.plusDays(1), estado);

        assertThat(purga().purgar()).isEqualTo(1);

        assertThat(clave(vencida)).isNull();
        assertThat(clave(reciente)).isNotNull();
        assertThat(s3.existe(clave(reciente))).isTrue();
    }

    @Test
    void soloQuitaLaCapturaDelPago() {
        UUID pago = pagoConCaptura(CITA, "COMPLETADA");
        String antes = sinCaptura(pago);

        purga().purgar();

        assertThat(sinCaptura(pago)).isEqualTo(antes);
    }

    @Test
    void unFalloNoDetieneLasDemasYSeReintenta(CapturedOutput salida) {
        List<UUID> pagos = pagosVencidos(5);
        String mala = clave(pagos.get(2));
        doThrow(new IllegalStateException("simulado")).when(archivos).borrar(TipoArchivo.CAPTURA_PAGO, mala);

        assertThat(purga().purgar()).isEqualTo(4);
        assertThat(pagos).filteredOn(p -> clave(p) != null).containsExactly(pagos.get(2));
        assertThat(s3.existe(mala)).isTrue();
        assertThat(salida).contains("Quedan 1 capturas de pago vencidas sin borrar; la más vieja es de una cita de hace 30 días")
                .doesNotContain(mala);

        Mockito.reset(archivos);
        assertThat(purga().purgar()).isEqualTo(1);
        assertThat(s3.existe(mala)).isFalse();
    }

    @Test
    void conElAlmacenamientoCaidoSeCortaTrasTresFallosSeguidos(CapturedOutput salida) {
        pagosVencidos(7);
        ResponseStatusException caido = new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        doThrow(caido, caido).doCallRealMethod().doThrow(caido).when(archivos).borrar(any(), any());

        assertThat(purga().purgar()).isEqualTo(1);

        verify(archivos, times(6)).borrar(any(), any());
        assertThat(salida).contains("Quedan 6 capturas de pago vencidas");
    }

    /** Si contaran, tres filas malas impedirían para siempre llegar a las siguientes. */
    @Test
    void lasClavesNoValidasNoCortanLaPasada() {
        List<UUID> pagos = pagosVencidos(6);
        pagos.stream().sorted(Comparator.comparing(UUID::toString)).limit(4)
                .forEach(p -> jdbc.update("UPDATE pago_adelanto SET captura_key = 'rara' WHERE id = ?", p));

        assertThat(purga().purgar()).isEqualTo(2);
    }

    @Test
    void seCortaAlPasarSuTiempoMaximo() {
        pagosVencidos(5);
        Mockito.doAnswer(i -> {
            reloj.avanzar(Duration.ofMinutes(2));
            return i.callRealMethod();
        }).when(archivos).borrar(any(), any());

        assertThat(purga().purgar()).isEqualTo(3);
    }

    @Test
    void sinCapturasVencidasNoEscribeNadaEnElLog(CapturedOutput salida) {
        pagoConCaptura(CITA.plusDays(1), "CONFIRMADA");
        purga().purgar();
        jdbc.update("DELETE FROM cita");
        sinConfigurar.purgar();

        assertThat(salida).doesNotContain("PurgaCapturas");
    }

    /** Se cortó después de borrar el objeto y antes de quitar la clave. */
    @Test
    void siElObjetoYaNoExisteQuitaLaClave() {
        UUID pago = pagoConCaptura(CITA, "CANCELADA");
        archivos.borrar(TipoArchivo.CAPTURA_PAGO, clave(pago));

        assertThat(purga().purgar()).isEqualTo(1);
        assertThat(clave(pago)).isNull();
    }

    @Test
    void borraPrimeroElObjetoYSinTransaccionAbierta() {
        UUID pago = pagoConCaptura(CITA, "COMPLETADA");
        AtomicBoolean comprobado = new AtomicBoolean();
        Mockito.doAnswer(i -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(clave(pago)).isNotNull();
            comprobado.set(true);
            return i.callRealMethod();
        }).when(archivos).borrar(any(), any());

        assertThat(purga().purgar()).isEqualTo(1);
        assertThat(comprobado).isTrue();
    }

    @Test
    void sinAlmacenamientoNoTocaNadaPeroAvisa(CapturedOutput salida) {
        UUID pago = pagoConCaptura(CITA.minusYears(1), "COMPLETADA");

        assertThat(sinConfigurar.purgar()).isZero();

        assertThat(clave(pago)).isNotNull();
        assertThat(salida).contains("Quedan 1 capturas de pago vencidas", "Faltan las variables ARCHIVOS_S3_*");
    }

    private List<UUID> pagosVencidos(int cuantos) {
        List<UUID> pagos = new ArrayList<>();
        for (int i = 0; i < cuantos; i++) {
            pagos.add(pagoConCaptura(CITA.minusHours(i + 1), "COMPLETADA"));
        }
        return pagos;
    }

    private PurgaCapturas purga() {
        return new PurgaCapturas(cliente, archivos, 2, reloj);
    }

    private UUID pagoConCaptura(OffsetDateTime inicio, String estado) {
        UUID cita = UUID.randomUUID();
        UUID pago = UUID.randomUUID();
        String clave = "capturas/" + UUID.randomUUID() + ".jpg";
        String unico = "%06d".formatted(++numero);
        s3.poner(clave, new byte[] {1, 2, 3});
        jdbc.update("""
                INSERT INTO cita (id, codigo, sede_id, cliente_id, barbero_id, servicio_id, inicio, fin, ocupa_hasta, precio,
                                  estado, origen, modo_adelanto, cancelada_por, cancelada_en)
                SELECT ?, ?, id, ?, ?, ?, ?, ?, ?, 25, ?, 'INVITADO', 'EN_LINEA', ?, ? FROM sede""",
                cita, unico, clienteId, barbero, servicio, inicio, inicio.plusMinutes(30), inicio.plusMinutes(40), estado,
                estado.equals("CANCELADA") ? "CLIENTE" : null, estado.equals("CANCELADA") ? inicio.minusDays(9) : null);
        jdbc.update("""
                INSERT INTO pago_adelanto (id, cita_id, intento, nro_operacion, captura_key, monto, estado)
                VALUES (?, ?, 1, ?, ?, 10, 'POR_VALIDAR')""", pago, cita, unico, clave);
        return pago;
    }

    private String clave(UUID pago) {
        return jdbc.queryForObject("SELECT captura_key FROM pago_adelanto WHERE id = ?", String.class, pago);
    }

    private String sinCaptura(UUID pago) {
        return jdbc.queryForObject("SELECT (to_jsonb(p) - 'captura_key')::text FROM pago_adelanto p WHERE id = ?", String.class,
                pago);
    }
}
