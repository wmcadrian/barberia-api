package com.barberia.correos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.barberia.TestcontainersConfiguration;
import com.barberia.correos.BrevoSimulado.Peticion;
import com.barberia.seguridad.RelojManual;
import com.jayway.jsonpath.JsonPath;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** F1-09: cola de correos, envío por un Brevo simulado, reintentos, vencimiento, caídas y retención. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class EnvioPendientesTest {

    private static final String API_KEY = "xkeysib-clave-de-prueba";
    private static final String SECRETO = "token-secreto-0123456789";
    private static final String ENLACE = "https://app.barberia.test/restablecer-contrasena#token=" + SECRETO;
    private static final Duration TIEMPO_MAXIMO = Duration.ofSeconds(5);

    @Autowired
    EnvioCorreos envioCorreos;

    @Autowired
    EmailEnviadoRepository correos;

    @Autowired
    PlantillaCorreo plantilla;

    @Autowired
    CifradorCorreos cifrador;

    @Autowired
    JsonMapper json;

    @Autowired
    PlatformTransactionManager transacciones;

    @Autowired
    TransactionTemplate transaccion;

    @Autowired
    JdbcTemplate jdbc;

    private final BrevoSimulado brevo = new BrevoSimulado();
    private final RelojManual reloj = new RelojManual(Instant.now().truncatedTo(ChronoUnit.MILLIS));
    private final String destinatario = "cliente-" + UUID.randomUUID() + "@barberia.test";

    /** Un trabajador toma cualquier pendiente de la tabla: aquí sí hay que empezar sin los de otras pruebas. */
    @BeforeEach
    void vaciarCola() {
        jdbc.update("DELETE FROM email_enviado");
    }

    @AfterEach
    void cerrarBrevo() {
        brevo.close();
    }

    // --- envío correcto ---

    @Test
    void enviaPorLaApiDeBrevoYLoRegistra() throws Exception {
        UUID id = encolar();

        trabajador().procesar();

        assertThat(brevo.peticiones()).hasSize(1);
        Peticion p = brevo.peticiones().getFirst();
        assertThat(p.metodo()).isEqualTo("POST");
        assertThat(p.ruta()).isEqualTo("/v3/smtp/email");
        assertThat(p.cabecera("api-key")).isEqualTo(API_KEY);
        assertThat(p.cabecera("Content-Type")).isEqualTo("application/json");
        assertThat((String) leer(p, "$.sender.email")).isEqualTo("citas@barberia.test");
        assertThat((String) leer(p, "$.sender.name")).isEqualTo("Barbería");
        assertThat((List<?>) leer(p, "$.to")).hasSize(1);
        assertThat((String) leer(p, "$.to[0].email")).isEqualTo(destinatario);
        assertThat((String) leer(p, "$.subject")).isEqualTo("Asunto de prueba");
        assertThat((String) leer(p, "$.headers.idempotencyKey")).isEqualTo(id.toString());
        // Este tipo de correo va en texto plano, y Brevo admite un solo cuerpo por petición
        assertThat((String) leer(p, "$.textContent")).contains("\n" + ENLACE + "\n").doesNotContain("<");
        assertThat((Map<String, ?>) leer(p, "$")).doesNotContainKey("htmlContent");

        assertThat(fila(id)).containsEntry("estado", "ENVIADO").containsEntry("intentos", 1)
                .containsEntry("tipo", "RECUPERAR_CONTRASENA").containsEntry("destinatario", destinatario)
                .containsEntry("error", null).containsEntry("contenido", null)
                .containsEntry("enviado_en", Timestamp.from(reloj.instant()));

        trabajador().procesar();
        assertThat(brevo.peticiones()).hasSize(1);
    }

    @Test
    void unCorreoConPlantillaSeMandaSoloEnHtml() throws Exception {
        MensajeCorreo mensaje = plantilla.componer("Asunto", ContenidoCorreo.titulado("Título").boton("Abrir", ENLACE), false);

        cliente(API_KEY, brevo.url(), TIEMPO_MAXIMO).enviar(UUID.randomUUID(), destinatario, mensaje);

        Peticion p = brevo.peticiones().getFirst();
        assertThat((String) leer(p, "$.htmlContent")).contains("BARBERÍA").contains("href=\"" + ENLACE + "\"");
        assertThat((Map<String, ?>) leer(p, "$")).doesNotContainKey("textContent");
    }

    @Test
    void mientrasEstaPendienteElContenidoEstaCifradoEnLaBase() throws Exception {
        UUID id = encolar();

        String guardado = new String((byte[]) fila(id).get("contenido"), StandardCharsets.ISO_8859_1);
        assertThat(guardado).doesNotContain(SECRETO, "Asunto", "html", "token");
        // Ninguna otra columna lo lleva
        assertThat(jdbc.queryForObject("SELECT (to_jsonb(e) - 'contenido')::text FROM email_enviado e WHERE id = ?",
                String.class, id)).doesNotContain(SECRETO, "Asunto");
    }

    @Test
    void guardaLaCitaALaQueSeRefiere() {
        UUID cita = UUID.randomUUID();
        // La FK con cita demuestra que el id llega a la base
        assertThatThrownBy(() -> encolar(correo().deCita(cita))).hasStackTraceContaining("email_enviado_cita_id_fkey");
        assertThat(cuantos()).isZero();
    }

    // --- transacción de quien llama ---

    @Test
    void siLaTransaccionSeRevierteNoSaleNingunCorreo() throws Exception {
        transaccion.executeWithoutResult(t -> {
            envioCorreos.enviar(correo());
            t.setRollbackOnly();
        });

        trabajador().procesar();

        assertThat(cuantos()).isZero();
        assertThat(brevo.peticiones()).isEmpty();
    }

    @Test
    void encolarYDescartarExigenUnaTransaccion() {
        assertThatThrownBy(() -> envioCorreos.enviar(correo())).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> envioCorreos.descartarPendientes(TipoCorreo.RECUPERAR_CONTRASENA, destinatario))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    // --- fallos temporales ---

    @Test
    void reintentaConEsperaCrecienteYLaMismaClaveDeIdempotencia() throws Exception {
        brevo.responder(503, "").responder(500, "no es json");
        UUID id = encolar();
        EnvioPendientes trabajador = trabajador();

        trabajador.procesar();
        assertThat(fila(id)).containsEntry("estado", "PENDIENTE").containsEntry("intentos", 1)
                .containsEntry("error", "HTTP 503");
        avanzarYProcesar(trabajador, Duration.ofSeconds(29));
        assertThat(brevo.peticiones()).hasSize(1);
        avanzarYProcesar(trabajador, Duration.ofSeconds(1));
        assertThat(brevo.peticiones()).hasSize(2);
        avanzarYProcesar(trabajador, Duration.ofSeconds(59));
        assertThat(brevo.peticiones()).hasSize(2);
        avanzarYProcesar(trabajador, Duration.ofSeconds(1));

        assertThat(brevo.peticiones()).hasSize(3)
                .allSatisfy(p -> assertThat((String) leer(p, "$.headers.idempotencyKey")).isEqualTo(id.toString()));
        assertThat(fila(id)).containsEntry("estado", "ENVIADO").containsEntry("intentos", 3).containsEntry("error", null);
    }

    @Test
    void trasAgotarLosIntentosQuedaFallidoYSinContenido() throws Exception {
        UUID id = encolar();
        EnvioPendientes trabajador = trabajador();
        for (int i = 0; i < EnvioPendientes.MAX_INTENTOS + 3; i++) {
            brevo.responder(502, "");
            avanzarYProcesar(trabajador, Duration.ofHours(1));
        }

        assertThat(brevo.peticiones()).hasSize(EnvioPendientes.MAX_INTENTOS);
        assertThat(fila(id)).containsEntry("estado", "FALLIDO").containsEntry("intentos", EnvioPendientes.MAX_INTENTOS)
                .containsEntry("error", "Agotó los intentos. Último fallo: HTTP 502").containsEntry("contenido", null);
    }

    @Test
    void siBrevoNoContestaATiempoSeReintentaYElDuplicadoCuentaComoEnviado() throws Exception {
        brevo.retener();
        UUID id = encolar();
        EnvioPendientes trabajador = trabajador(API_KEY, brevo.url(), Duration.ofMillis(300));

        trabajador.procesar();
        assertThat(fila(id)).containsEntry("estado", "PENDIENTE").containsEntry("error", "Tiempo de espera agotado");

        brevo.responder(400, "{\"code\":\"duplicate_parameter\",\"message\":\"x\"}");
        avanzarYProcesar(trabajador, Duration.ofSeconds(30));
        assertThat(fila(id)).containsEntry("estado", "ENVIADO").containsEntry("contenido", null)
                .containsEntry("error", "Brevo ya lo había recibido en un intento anterior");
    }

    @Test
    void sinConexionConBrevoSeReintenta() throws Exception {
        int puertoCerrado;
        try (ServerSocket s = new ServerSocket(0)) {
            puertoCerrado = s.getLocalPort();
        }
        UUID id = encolar();

        trabajador(API_KEY, "http://127.0.0.1:" + puertoCerrado, TIEMPO_MAXIMO).procesar();

        assertThat(fila(id)).containsEntry("estado", "PENDIENTE").containsEntry("intentos", 1);
        assertThat((String) fila(id).get("error")).startsWith("Fallo de red (");
    }

    @ParameterizedTest
    @CsvSource({"Retry-After,120", "retry-after,fecha", "x-sib-ratelimit-reset,120"})
    void con429EsperaLoQuePideBrevoSinMandarNingunOtro(String cabecera, String valor) throws Exception {
        brevo.responderCon(429, cabecera, valor.equals("fecha")
                ? DateTimeFormatter.RFC_1123_DATE_TIME.format(
                        reloj.instant().plusSeconds(120).truncatedTo(ChronoUnit.SECONDS).atZone(ZoneOffset.UTC))
                : valor);
        encolar();
        encolar();
        EnvioPendientes trabajador = trabajador();

        trabajador.procesar();
        avanzarYProcesar(trabajador, Duration.ofSeconds(118));
        assertThat(brevo.peticiones()).hasSize(1);
        avanzarYProcesar(trabajador, Duration.ofSeconds(2));

        assertThat(brevo.peticiones()).hasSize(3);
        assertThat(cuantos("ENVIADO")).isEqualTo(2);
    }

    @Test
    void laEsperaCrecienteDeUnCorreoConMuchosIntentosNoFrenaALosDemas(CapturedOutput salida) throws Exception {
        UUID insistente = encolar();
        jdbc.update("UPDATE email_enviado SET intentos = 6 WHERE id = ?", insistente);
        brevo.responderCon(429, "Retry-After", "10");
        EnvioPendientes trabajador = trabajador();
        trabajador.procesar();
        UUID otro = encolar();

        trabajador.procesar();
        assertThat(brevo.peticiones()).hasSize(1);
        avanzarYProcesar(trabajador, Duration.ofSeconds(10));

        assertThat(fila(otro)).containsEntry("estado", "ENVIADO");
        assertThat(fila(insistente)).containsEntry("estado", "PENDIENTE").containsEntry("intentos", 7);
        assertThat(salida.getAll()).contains("Brevo limita las peticiones (HTTP 429): envío de correos en pausa 10 s");
        avanzarYProcesar(trabajador, Duration.ofMinutes(32));
        assertThat(fila(insistente)).containsEntry("estado", "ENVIADO");
    }

    @ParameterizedTest
    @CsvSource({"X-Otra, 1, 30", "Retry-After, 80000, 3600", "Retry-After, 0, 5", "Retry-After, 1, 5",
        "Retry-After, 'Wed, 01 Jan 2020 00:00:00 GMT', 5"})
    void laPausaPor429EsCortaSinCabeceraYDe5SegundosAUnaHora(String cabecera, String valor, int segundos) throws Exception {
        brevo.responderCon(429, cabecera, valor);
        encolar();
        EnvioPendientes trabajador = trabajador();
        trabajador.procesar();
        UUID otro = encolar();

        avanzarYProcesar(trabajador, Duration.ofSeconds(segundos - 1));
        assertThat(fila(otro)).containsEntry("estado", "PENDIENTE");
        avanzarYProcesar(trabajador, Duration.ofSeconds(1));
        assertThat(fila(otro)).containsEntry("estado", "ENVIADO");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "408 |                                                | HTTP 408",
        "400 | {\"code\":\"duplicate_request\"} | HTTP 400 duplicate_request",
    })
    void otrosFallosPasajerosTambienSeReintentan(int codigo, String cuerpo, String motivo) throws Exception {
        brevo.responder(codigo, cuerpo == null ? "" : cuerpo);
        UUID id = encolar();
        EnvioPendientes trabajador = trabajador();

        trabajador.procesar();
        assertThat(fila(id)).containsEntry("estado", "PENDIENTE").containsEntry("error", motivo);
        avanzarYProcesar(trabajador, Duration.ofSeconds(30));
        assertThat(fila(id)).containsEntry("estado", "ENVIADO").containsEntry("intentos", 2);
    }

    @ParameterizedTest
    @CsvSource({"400", "409", "422", "429"})
    void elDuplicadoSeReconocePorSuCodigoEnCualquier4xx(int codigo) throws Exception {
        brevo.responder(503, "").responder(codigo, "{\"code\":\"duplicate_parameter\"}");
        UUID id = encolar();
        EnvioPendientes trabajador = trabajador();

        trabajador.procesar();
        avanzarYProcesar(trabajador, Duration.ofSeconds(30));

        assertThat(fila(id)).containsEntry("estado", "ENVIADO");
    }

    // --- fallos definitivos y de la cuenta ---

    @Test
    void unRechazoDefinitivoNoSeReintentaNiFiltraDatos(CapturedOutput salida) throws Exception {
        brevo.responder(400, "{\"code\":\"invalid_parameter\",\"message\":\"%s no es válido: %s\"}"
                .formatted(destinatario, SECRETO));
        UUID id = encolar();
        EnvioPendientes trabajador = trabajador();

        trabajador.procesar();
        avanzarYProcesar(trabajador, Duration.ofHours(2));

        assertThat(brevo.peticiones()).hasSize(1);
        assertThat(fila(id)).containsEntry("estado", "FALLIDO").containsEntry("contenido", null)
                .containsEntry("error", "Rechazado por Brevo: HTTP 400 invalid_parameter");
        assertThat(salida.getAll()).contains(id.toString()).contains("FALLIDO tras 1 intentos: Rechazado por Brevo: HTTP 400");
        sinDatos(salida);
    }

    @Test
    void unCodigoDesconocidoDeBrevoNoSeRegistra() throws Exception {
        brevo.responder(422, "{\"code\":\"" + destinatario + "\"}");
        UUID id = encolar();

        trabajador().procesar();

        assertThat(fila(id)).containsEntry("error", "Rechazado por Brevo: HTTP 422");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "401 | {\"code\":\"unauthorized\"}             | HTTP 401 unauthorized",
        "402 | {\"code\":\"not_enough_credits\"}       | HTTP 402 not_enough_credits",
        "400 | {\"code\":\"account_under_validation\"} | HTTP 400 account_under_validation",
        "403 | {\"code\":\"permission_denied\"}        | HTTP 403 permission_denied",
        "404 | no es json                              | HTTP 404",
        "400 | {\"code\":\"Insufficient credits\"}     | HTTP 400 Insufficient credits",
        "400 | {\"code\":\"Authentication failed\"}    | HTTP 400 Authentication failed",
        "400 | {\"code\":\"DMARC policy requires domain authentication\"} | HTTP 400 DMARC policy requires domain authentication",
    })
    void siFallaLaCuentaSePausaElEnvioSinPerderNingunCorreo(int codigo, String cuerpo, String motivo,
                                                            CapturedOutput salida) throws Exception {
        brevo.responder(codigo, cuerpo).responder(codigo, cuerpo);
        UUID primero = encolar();
        encolar();
        encolar();
        EnvioPendientes trabajador = trabajador();

        trabajador.procesar();
        // Una sola petición: los demás ni se intentan, y el intento no cuenta
        assertThat(brevo.peticiones()).hasSize(1);
        assertThat(fila(primero)).containsEntry("estado", "PENDIENTE").containsEntry("intentos", 0)
                .containsEntry("error", motivo);
        assertThat(salida.getAll()).contains("Brevo rechaza la cuenta o la configuración (" + motivo + ")");
        sinDatos(salida);

        avanzarYProcesar(trabajador, Duration.ofSeconds(59));
        assertThat(brevo.peticiones()).hasSize(1);
        avanzarYProcesar(trabajador, Duration.ofSeconds(1));
        assertThat(brevo.peticiones()).hasSize(2);
        avanzarYProcesar(trabajador, Duration.ofSeconds(119));
        assertThat(brevo.peticiones()).hasSize(2);
        // Con la cuenta arreglada salen todos
        avanzarYProcesar(trabajador, Duration.ofSeconds(1));
        assertThat(cuantos("ENVIADO")).isEqualTo(3);
    }

    @Test
    void noSigueRedirecciones() throws Exception {
        brevo.responderCon(302, "Location", brevo.url() + "/otro-sitio");
        UUID id = encolar();

        trabajador().procesar();

        assertThat(brevo.peticiones()).hasSize(1);
        assertThat(fila(id)).containsEntry("estado", "PENDIENTE").containsEntry("error", "HTTP 302");
    }

    // --- vencimiento ---

    @Test
    void noEnviaUnCorreoVencido() throws Exception {
        UUID id = encolar(correo().conVencimiento(reloj.instant().plus(Duration.ofMinutes(30))));

        reloj.avanzar(Duration.ofMinutes(30));
        trabajador().procesar();

        assertThat(brevo.peticiones()).isEmpty();
        assertThat(fila(id)).containsEntry("estado", "FALLIDO").containsEntry("contenido", null)
                .containsEntry("error", "Venció sin poder enviarse. Sin respuesta registrada");
    }

    @Test
    void siElSiguienteIntentoSeriaTrasVencerSeDaPorFallidoYa() throws Exception {
        brevo.responderCon(429, "Retry-After", "1800");
        UUID id = encolar(correo().conVencimiento(reloj.instant().plus(Duration.ofMinutes(30))));

        trabajador().procesar();

        assertThat(fila(id)).containsEntry("estado", "FALLIDO").containsEntry("contenido", null)
                .containsEntry("error", "Vence antes del siguiente intento. Último fallo: HTTP 429");
    }

    @Test
    void ningunCorreoEsperaMasDe24Horas() {
        UUID sinLimite = encolar();
        UUID lejano = encolar(correo().conVencimiento(reloj.instant().plus(Duration.ofDays(10))));

        for (UUID id : List.of(sinLimite, lejano)) {
            assertThat(fila(id)).containsEntry("vence_en", Timestamp.from(reloj.instant().plus(Duration.ofHours(24))));
        }
    }

    @Test
    void sinApiKeyQuedanPendientesYAlVencerFallidos(CapturedOutput salida) throws Exception {
        UUID id = encolar(correo().conVencimiento(reloj.instant().plus(Duration.ofMinutes(30))));
        EnvioPendientes trabajador = trabajador("", brevo.url(), TIEMPO_MAXIMO);
        assertThat(salida.getAll()).contains("Falta BREVO_API_KEY: los correos NO se envían");

        trabajador.procesar();
        assertThat(fila(id)).containsEntry("estado", "PENDIENTE").containsEntry("intentos", 0);

        avanzarYProcesar(trabajador, Duration.ofMinutes(30));
        assertThat(fila(id)).containsEntry("estado", "FALLIDO").containsEntry("contenido", null)
                .containsEntry("error", "Venció sin poder enviarse. Falta la API key de Brevo");
        // Al configurar la clave después, no sale nada viejo
        trabajador().procesar();
        assertThat(brevo.peticiones()).isEmpty();
        sinDatos(salida);
    }

    // --- caídas y varios trabajadores ---

    @Test
    void siLaApiSeCierraAMedioEnvioElCorreoSeRecupera() throws Exception {
        CountDownLatch soltar = brevo.retener();
        UUID id = encolar();
        ExecutorService hilo = Executors.newSingleThreadExecutor();
        Future<?> envio = hilo.submit(() -> {
            trabajador().procesar();
            return null;
        });
        brevo.esperarPeticion();
        hilo.shutdownNow();
        assertThatThrownBy(() -> envio.get(30, TimeUnit.SECONDS)).hasCauseInstanceOf(InterruptedException.class);
        soltar.countDown();
        assertThat(fila(id)).containsEntry("estado", "PENDIENTE").containsEntry("intentos", 1);

        // Tras reiniciar: reservado hasta que caduca la reserva; después se repite con la misma clave
        EnvioPendientes nuevo = trabajador();
        avanzarYProcesar(nuevo, EnvioPendientes.RESERVA.minusSeconds(1));
        assertThat(brevo.peticiones()).hasSize(1);
        avanzarYProcesar(nuevo, Duration.ofSeconds(1));
        assertThat(brevo.peticiones()).hasSize(2)
                .allSatisfy(p -> assertThat((String) leer(p, "$.headers.idempotencyKey")).isEqualTo(id.toString()));
        assertThat(fila(id)).containsEntry("estado", "ENVIADO").containsEntry("intentos", 2);
    }

    @Test
    void unaCaidaEnElUltimoIntentoNoLoDejaPendienteParaSiempre() throws Exception {
        UUID id = encolar();
        jdbc.update("UPDATE email_enviado SET intentos = ? WHERE id = ?", EnvioPendientes.MAX_INTENTOS, id);

        trabajador().procesar();

        assertThat(brevo.peticiones()).isEmpty();
        assertThat(fila(id)).containsEntry("estado", "FALLIDO")
                .containsEntry("error", "Agotó los intentos. Sin respuesta registrada");
    }

    @Test
    void otroTrabajadorNoMandaElQueYaSeEstaEnviando() throws Exception {
        CountDownLatch soltar = brevo.retener();
        UUID id = encolar();
        ExecutorService hilo = Executors.newSingleThreadExecutor();
        try {
            Future<?> envio = hilo.submit(() -> {
                trabajador().procesar();
                return null;
            });
            brevo.esperarPeticion();
            trabajador().procesar();
            assertThat(brevo.peticiones()).hasSize(1);
            soltar.countDown();
            envio.get(30, TimeUnit.SECONDS);
        } finally {
            hilo.shutdownNow();
        }
        assertThat(fila(id)).containsEntry("estado", "ENVIADO").containsEntry("intentos", 1);
    }

    @Test
    void variosTrabajadoresALaVezMandanCadaCorreoUnaSolaVez() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            ids.add(encolar().toString());
        }
        int trabajadores = 4;
        CyclicBarrier salida = new CyclicBarrier(trabajadores);
        ExecutorService hilos = Executors.newFixedThreadPool(trabajadores);
        try {
            List<Future<?>> envios = new ArrayList<>();
            for (int i = 0; i < trabajadores; i++) {
                envios.add(hilos.submit(() -> {
                    EnvioPendientes trabajador = trabajador();
                    salida.await(30, TimeUnit.SECONDS);
                    trabajador.procesar();
                    return null;
                }));
            }
            for (Future<?> envio : envios) {
                envio.get(60, TimeUnit.SECONDS);
            }
        } finally {
            hilos.shutdownNow();
        }
        assertThat(brevo.peticiones()).extracting(p -> (String) leer(p, "$.headers.idempotencyKey"))
                .containsExactlyInAnyOrderElementsOf(ids);
        assertThat(cuantos("ENVIADO")).isEqualTo(20);
    }

    /** El primero tarda más que su reserva: otro retoma el correo y su intento falla; después llega el resultado del primero. */
    @ParameterizedTest
    @CsvSource({"201, ENVIADO", "400, PENDIENTE", "401, PENDIENTE"})
    void unResultadoTardioSoloCuentaSiElCorreoSalio(int codigoTardio, String estadoFinal) throws Exception {
        UUID id = encolar();
        brevo.responder(503, "").responder(codigoTardio, "");
        ClienteBrevo lento = new ClienteBrevo(API_KEY, brevo.url(), "citas@barberia.test", "Barbería", TIEMPO_MAXIMO,
                json, new MockEnvironment(), reloj) {
            @Override
            ResultadoEnvio enviar(UUID correo, String para, MensajeCorreo mensaje) throws InterruptedException {
                reloj.avanzar(EnvioPendientes.RESERVA);
                trabajador().procesar();
                return super.enviar(correo, para, mensaje);
            }
        };

        new EnvioPendientes(correos, lento, cifrador, json, transacciones, reloj).procesar();

        assertThat(brevo.peticiones()).hasSize(2);
        assertThat(fila(id)).containsEntry("estado", estadoFinal).containsEntry("intentos", 2)
                .containsEntry("error", estadoFinal.equals("ENVIADO") ? null : "HTTP 503");
    }

    // --- descartar y contar ---

    @Test
    void descartarNoDesconectaLasEntidadesDeQuienLlama() {
        UUID ajeno = encolar(new CorreoSaliente(TipoCorreo.RECUPERAR_CONTRASENA, "otro@barberia.test", "Asunto",
                ContenidoCorreo.titulado("Título")));
        transaccion.executeWithoutResult(t -> {
            EmailEnviado cargado = correos.findById(ajeno).orElseThrow();
            envioCorreos.enviar(correo());
            assertThat(envioCorreos.descartarPendientes(TipoCorreo.RECUPERAR_CONTRASENA, destinatario)).isEqualTo(1);
            // Un cambio posterior en una entidad ya cargada se tiene que guardar
            cargado.reintentar("cambio posterior", reloj.instant());
        });

        assertThat(fila(ajeno)).containsEntry("error", "cambio posterior").containsEntry("estado", "PENDIENTE");
        assertThat(cuantos("FALLIDO")).isEqualTo(1);
    }

    @Test
    void cuentaLosQueGastanCupoYNoLosQueNuncaSeIntentaron() throws Exception {
        encolar();
        trabajador().procesar(); // enviado
        brevo.responder(400, "");
        encolar();
        trabajador().procesar(); // rechazado a la primera: seguro que no salió, no cuenta
        brevo.responder(503, "").responder(400, "");
        encolar();
        EnvioPendientes trabajador = trabajador();
        trabajador.procesar();
        avanzarYProcesar(trabajador, Duration.ofSeconds(30)); // rechazado tras un fallo dudoso: cuenta
        encolar();
        descartar(destinatario); // descartado sin intentarse: no cuenta
        encolar(); // pendiente
        encolar(new CorreoSaliente(TipoCorreo.RECUPERAR_CONTRASENA, "otro@barberia.test", "A", ContenidoCorreo.titulado("T")));
        UUID viejo = encolar();
        Instant desde = reloj.instant().minus(Duration.ofHours(24));
        jdbc.update("UPDATE email_enviado SET creado_en = ? WHERE id = ?", Timestamp.from(desde), viejo);

        transaccion.executeWithoutResult(t -> {
            assertThat(envioCorreos.contarDesde(TipoCorreo.RECUPERAR_CONTRASENA, desde)).isEqualTo(4);
            assertThat(envioCorreos.contarDesde(TipoCorreo.RECUPERAR_CONTRASENA, destinatario.toUpperCase(), desde)).isEqualTo(3);
        });
    }

    @Test
    void descartarSoloAlcanzaALosPendientesDeEseDestinatario() throws Exception {
        UUID descartado = encolar();
        UUID deOtro = encolar(new CorreoSaliente(TipoCorreo.RECUPERAR_CONTRASENA, "otro@barberia.test", "Asunto",
                ContenidoCorreo.titulado("Título")));

        assertThat(descartar(destinatario.toUpperCase())).isEqualTo(1);
        trabajador().procesar();

        assertThat(brevo.peticiones()).hasSize(1);
        assertThat(fila(descartado)).containsEntry("estado", "FALLIDO").containsEntry("contenido", null)
                .containsEntry("error", ColaCorreos.DESCARTADO);
        assertThat(fila(deOtro)).containsEntry("estado", "ENVIADO");
        assertThat(descartar("otro@barberia.test")).isZero();
    }

    @ParameterizedTest
    @CsvSource({"201, ENVIADO", "503, FALLIDO"})
    void siSeDescartaDuranteElEnvioElRegistroDiceLoQuePaso(int codigo, String estadoFinal) throws Exception {
        UUID id = encolar();
        // Descartado justo después de tomarlo y antes de anotar el resultado
        ClienteBrevo cliente = new ClienteBrevo(API_KEY, brevo.url(), "citas@barberia.test", "Barbería", TIEMPO_MAXIMO,
                json, new MockEnvironment(), reloj) {
            @Override
            ResultadoEnvio enviar(UUID correo, String para, MensajeCorreo mensaje) throws InterruptedException {
                descartar(para);
                return super.enviar(correo, para, mensaje);
            }
        };
        brevo.responder(codigo, "");
        EnvioPendientes trabajador = new EnvioPendientes(correos, cliente, cifrador, json, transacciones, reloj);

        trabajador.procesar();
        avanzarYProcesar(trabajador, Duration.ofHours(1));

        assertThat(brevo.peticiones()).hasSize(1);
        assertThat(fila(id)).containsEntry("estado", estadoFinal).containsEntry("contenido", null);
    }

    @Test
    void conOtraClaveDeCifradoElCorreoQuedaFallidoSinEnviarse(CapturedOutput salida) throws Exception {
        UUID id = encolar();
        CifradorCorreos otro = new CifradorCorreos("QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVoxMjM0NTY=", new MockEnvironment());

        new EnvioPendientes(correos, cliente(API_KEY, brevo.url(), TIEMPO_MAXIMO), otro, json, transacciones, reloj)
                .procesar();

        assertThat(brevo.peticiones()).isEmpty();
        assertThat(fila(id)).containsEntry("estado", "FALLIDO");
        assertThat((String) fila(id).get("error")).startsWith("No se pudo descifrar");
        sinDatos(salida);
    }

    // --- retención ---

    @Test
    void laPurgaBorraLoDeMasDe90Dias() throws Exception {
        UUID viejo = encolar();
        UUID justo = encolar();
        UUID reciente = encolar();
        trabajador().procesar();
        String antiguedad = "UPDATE email_enviado SET creado_en = ? WHERE id = ?";
        Instant corte = reloj.instant().minus(Duration.ofDays(90));
        jdbc.update(antiguedad, Timestamp.from(corte.minusMillis(1)), viejo);
        jdbc.update(antiguedad, Timestamp.from(corte), justo);

        int borrados = transaccion.execute(t -> new PurgaCorreos(correos, reloj).purgar());

        assertThat(borrados).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT id FROM email_enviado", UUID.class)).containsExactlyInAnyOrder(justo, reciente);
    }

    // --- ayudas ---

    private EnvioPendientes trabajador() {
        return trabajador(API_KEY, brevo.url(), TIEMPO_MAXIMO);
    }

    private EnvioPendientes trabajador(String apiKey, String url, Duration tiempoMaximo) {
        return new EnvioPendientes(correos, cliente(apiKey, url, tiempoMaximo), cifrador, json, transacciones, reloj);
    }

    private ClienteBrevo cliente(String apiKey, String url, Duration tiempoMaximo) {
        return new ClienteBrevo(apiKey, url, "citas@barberia.test", "Barbería", tiempoMaximo, json, new MockEnvironment(), reloj);
    }

    private void avanzarYProcesar(EnvioPendientes trabajador, Duration tiempo) throws InterruptedException {
        reloj.avanzar(tiempo);
        trabajador.procesar();
    }

    private CorreoSaliente correo() {
        return new CorreoSaliente(TipoCorreo.RECUPERAR_CONTRASENA, destinatario, "Asunto de prueba",
                ContenidoCorreo.titulado("Título").parrafo("Hola:").boton("Abrir", ENLACE));
    }

    private UUID encolar() {
        return encolar(correo());
    }

    /** Con el reloj de la prueba (por eso no usa el bean). Devuelve el id de la fila nueva. */
    private UUID encolar(CorreoSaliente correo) {
        ColaCorreos cola = new ColaCorreos(correos, plantilla, cifrador, json, false, new MockEnvironment(), reloj);
        List<UUID> antes = jdbc.queryForList("SELECT id FROM email_enviado", UUID.class);
        transaccion.executeWithoutResult(t -> cola.enviar(correo));
        List<UUID> nuevos = new ArrayList<>(jdbc.queryForList("SELECT id FROM email_enviado", UUID.class));
        nuevos.removeAll(antes);
        assertThat(nuevos).hasSize(1);
        return nuevos.getFirst();
    }

    private int descartar(String para) {
        return transaccion.execute(t -> envioCorreos.descartarPendientes(TipoCorreo.RECUPERAR_CONTRASENA, para));
    }

    private Map<String, Object> fila(UUID id) {
        return jdbc.queryForMap("SELECT * FROM email_enviado WHERE id = ?", id);
    }

    private int cuantos() {
        return jdbc.queryForObject("SELECT count(*) FROM email_enviado", Integer.class);
    }

    private int cuantos(String estado) {
        return jdbc.queryForObject("SELECT count(*) FROM email_enviado WHERE estado = ?", Integer.class, estado);
    }

    private void sinDatos(CapturedOutput salida) {
        assertThat(salida.getAll()).doesNotContain(destinatario, SECRETO, API_KEY, "Asunto de prueba");
    }

    private static <T> T leer(Peticion p, String ruta) {
        return JsonPath.read(p.cuerpo(), ruta);
    }
}
