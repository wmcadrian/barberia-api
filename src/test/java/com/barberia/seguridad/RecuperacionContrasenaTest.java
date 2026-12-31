package com.barberia.seguridad;

import static com.barberia.seguridad.AutenticacionTest.ipNueva;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.TestcontainersConfiguration;
import com.barberia.correos.CorreosDePrueba;
import com.barberia.correos.CorreosDePrueba.CorreoRecibido;
import com.barberia.correos.TipoCorreo;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** F1-05: recuperar la contraseña con un enlace de un solo uso, válido 30 minutos. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class RecuperacionContrasenaTest {

    private static final String CONTRASENA = "Secreta123";
    private static final String NUEVA = "OtraClave456";
    private static final String PREFIJO_ENLACE = "https://app.barberia.test/restablecer-contrasena#token=";
    private static final Pattern TOKEN = Pattern.compile(Pattern.quote(PREFIJO_ENLACE) + "([A-Za-z0-9_-]{43})");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    UsuarioRepository usuarios;

    @Autowired
    CorreosDePrueba correos;

    @Autowired
    ColaRecuperacion cola;

    @Autowired
    LimpiezaTokensRecuperacion limpieza;

    @Autowired
    RecuperacionService recuperacion;

    @Autowired
    JwtEncoder jwtEncoder;

    // --- pedir el enlace ---

    @Test
    void conCorreoRegistradoSeEnviaUnEnlaceQueVenceEn30Minutos() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");

        solicitar(email)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.mensaje").value(RecuperacionService.MENSAJE_SOLICITUD));
        esperarCola();

        List<CorreoRecibido> enviados = correos.enviadosA(email);
        assertThat(enviados).hasSize(1);
        CorreoRecibido correo = enviados.getFirst();
        assertThat(correo.tipo()).isEqualTo(TipoCorreo.RECUPERAR_CONTRASENA);
        assertThat(correo.asunto()).isEqualTo(RecuperacionService.ASUNTO);
        assertThat(correo.texto()).contains(PREFIJO_ENLACE).contains("30 minutos");
        String token = token(correo);

        // En la base solo está el hash, y vence 30 minutos después de crearse
        var fila = jdbc.queryForMap("SELECT t.hash, extract(epoch FROM t.vence_en - t.creado_en) AS segundos "
                + "FROM token_recuperacion t JOIN usuario u ON u.id = t.usuario_id WHERE u.email = ?", email);
        assertThat(fila.get("hash")).isEqualTo(TokenOpaco.hash(token)).isNotEqualTo(token);
        assertThat(((Number) fila.get("segundos")).longValue()).isEqualTo(Duration.ofMinutes(30).toSeconds());
    }

    @Test
    void laRespuestaEsIdenticaExistaONoLaCuenta() throws Exception {
        String registrado = correoNuevo();
        crearUsuario(registrado, "CLIENTE");
        String desactivado = correoNuevo();
        crearUsuario(desactivado, "CLIENTE");
        jdbc.update("UPDATE usuario SET activo = false WHERE email = ?", desactivado);
        String sinContrasena = correoNuevo();
        UUID idSinContrasena = UUID.randomUUID();
        jdbc.update("INSERT INTO usuario (id, email) VALUES (?, ?)", idSinContrasena, sinContrasena);
        jdbc.update("INSERT INTO usuario_rol (usuario_id, rol) VALUES (?, 'BARBERO')", idSinContrasena);
        String inexistente = correoNuevo();

        String esperado = respuestaSolicitud(registrado);
        assertThat(respuestaSolicitud(desactivado)).isEqualTo(esperado);
        assertThat(respuestaSolicitud(sinContrasena)).isEqualTo(esperado);
        assertThat(respuestaSolicitud(inexistente)).isEqualTo(esperado);
        esperarCola();

        assertThat(correos.enviadosA(registrado)).hasSize(1);
        assertThat(correos.enviadosA(desactivado)).isEmpty();
        assertThat(correos.enviadosA(sinContrasena)).isEmpty();
        assertThat(correos.enviadosA(inexistente)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM token_recuperacion t JOIN usuario u ON u.id = t.usuario_id "
                + "WHERE u.email IN (?, ?)", Integer.class, desactivado, sinContrasena)).isZero();
    }

    @Test
    void elCorreoSeNormalizaSinDistinguirMayusculas() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");

        solicitar(email.toUpperCase()).andExpect(status().isAccepted());
        esperarCola();

        assertThat(correos.enviadosA(email)).hasSize(1);
        assertThat(correos.enviadosA(email).getFirst().destinatario()).isEqualTo(email);
    }

    @Test
    void solicitudConCorreoInvalidoDevuelve400() throws Exception {
        mvc.perform(post("/api/publico/auth/recuperar-contrasena")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"no-es-correo\"}")
                        .with(ipNueva()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("email"));
    }

    // --- restablecer ---

    @Test
    void restablecerDescartaElCorreoQueAunNoSalio() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String token = pedirEnlace(email);

        restablecer(token, NUEVA).andExpect(status().isNoContent());

        assertThat(correos.enviadosA(email)).isEmpty();
        assertThat(jdbc.queryForMap("SELECT estado, contenido FROM email_enviado WHERE destinatario = ?", email))
                .containsEntry("estado", "FALLIDO").containsEntry("contenido", null);
    }

    @Test
    void alSuperarElTopeDiarioPorCorreoNoSeCreaEnlaceYElAnteriorSigueValiendo(CapturedOutput salida) throws Exception {
        String email = correoNuevo();
        UUID id = crearUsuario(email, "CLIENTE");
        for (int i = 0; i < 5; i++) {
            recuperacion.procesarSolicitud(email);
            // Como si ya hubiera salido: los que se descartan sin intentarse no cuentan
            jdbc.update("UPDATE email_enviado SET intentos = 1 WHERE destinatario = ?", email);
        }
        String ultimo = token(correos.enviadosA(email).getLast());

        assertThat(respuestaSolicitud(email)).isEqualTo(respuestaSolicitud(correoNuevo()));
        esperarCola();
        recuperacion.procesarSolicitud(email);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_enviado WHERE destinatario = ?", Integer.class, email))
                .isEqualTo(5);
        assertThat(salida.getAll()).containsOnlyOnce("alcanzado por el usuario " + id).doesNotContain(email);
        restablecer(ultimo, NUEVA).andExpect(status().isNoContent());
    }

    @Test
    void unRegistroDuplicadoNoDejaElCorreoEnElLog(CapturedOutput salida) {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");

        // Lo que pasa cuando dos registros con el mismo correo llegan a la vez y el índice único rechaza el segundo
        assertThatThrownBy(() -> usuarios.saveAndFlush(new Usuario(email, "x", Rol.CLIENTE)))
                .hasStackTraceContaining("ux_usuario_email")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(email));

        assertThat(salida.getAll()).contains("ux_usuario_email").doesNotContain(email);
    }

    @Test
    void siNoSePuedeEncolarElCorreoElEnlaceAnteriorSigueValiendo(CapturedOutput salida) throws Exception {
        String email = correoNuevo();
        UUID id = crearUsuario(email, "CLIENTE");
        String token = pedirEnlace(email);
        jdbc.execute("ALTER TABLE email_enviado ADD CONSTRAINT ck_prueba CHECK (destinatario <> '" + email + "') NOT VALID");
        try {
            assertThatThrownBy(() -> recuperacion.procesarSolicitud(email)).isInstanceOf(RuntimeException.class);
        } finally {
            jdbc.execute("ALTER TABLE email_enviado DROP CONSTRAINT ck_prueba");
        }
        assertThat(salida.getAll()).contains("ck_prueba").doesNotContain(email);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM token_recuperacion WHERE usuario_id = ?", Integer.class, id))
                .isEqualTo(1);
        restablecer(token, NUEVA).andExpect(status().isNoContent());
    }

    @Test
    void restablecerCambiaLaContrasenaYNoIniciaSesion() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String token = pedirEnlace(email);

        MockHttpServletResponse resp = restablecer(token, NUEVA)
                .andExpect(status().isNoContent())
                .andReturn().getResponse();
        assertThat(resp.getContentAsString()).isEmpty();
        // No abre sesión: solo borra la cookie de refresco que pudiera tener este navegador
        assertThat(resp.getHeader(HttpHeaders.SET_COOKIE)).startsWith(CookieRefresco.NOMBRE_SEGURA + "=;").contains("Max-Age=0");

        login(email, CONTRASENA).andExpect(status().isUnauthorized());
        login(email, NUEVA).andExpect(status().isOk());
        String hash = jdbc.queryForObject("SELECT hash_contrasena FROM usuario WHERE email = ?", String.class, email);
        assertThat(hash).startsWith("$2");
    }

    @ParameterizedTest
    @ValueSource(strings = {"BARBERO", "ADMIN"})
    void elMismoFlujoSirveParaBarberosYAdmins(String rol) throws Exception {
        String email = correoNuevo();
        crearUsuario(email, rol);

        String token = pedirEnlace(email);
        restablecer(token, NUEVA).andExpect(status().isNoContent());

        login(email, NUEVA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.roles[0]").value(rol));
    }

    @Test
    void elEnlaceEsDeUnSoloUso() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String token = pedirEnlace(email);

        restablecer(token, NUEVA).andExpect(status().isNoContent());
        restablecer(token, "Tercera789")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(RecuperacionService.ENLACE_INVALIDO));

        login(email, NUEVA).andExpect(status().isOk());
    }

    @Test
    void elEnlaceVencidoNoSirve() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String token = pedirEnlace(email);
        jdbc.update("UPDATE token_recuperacion SET creado_en = now() - interval '31 minutes', "
                + "vence_en = now() - interval '1 minute' WHERE hash = ?", TokenOpaco.hash(token));

        restablecer(token, NUEVA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(RecuperacionService.ENLACE_INVALIDO));
        login(email, CONTRASENA).andExpect(status().isOk());
    }

    @Test
    void elEnlaceConPocosSegundosRestantesTodaviaSirve() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String token = pedirEnlace(email);
        jdbc.update("UPDATE token_recuperacion SET creado_en = now() - interval '29 minutes 55 seconds', "
                + "vence_en = now() + interval '5 seconds' WHERE hash = ?", TokenOpaco.hash(token));

        restablecer(token, NUEVA).andExpect(status().isNoContent());
        login(email, NUEVA).andExpect(status().isOk());
    }

    @Test
    void dosRestablecerSimultaneosConElMismoEnlaceDanUn204YUn400() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String token = pedirEnlace(email);

        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<MockHttpServletResponse>> resultados = new ArrayList<>();
            for (String contrasena : List.of(NUEVA, "Tercera789")) {
                RequestPostProcessor ip = ipNueva();
                resultados.add(pool.submit(() -> {
                    salida.await();
                    return restablecer(token, contrasena, ip).andReturn().getResponse();
                }));
            }
            salida.countDown();
            List<Integer> codigos = new ArrayList<>();
            for (Future<MockHttpServletResponse> r : resultados) {
                MockHttpServletResponse resp = r.get(30, TimeUnit.SECONDS);
                codigos.add(resp.getStatus());
                if (resp.getStatus() == 400) {
                    assertThat(resp.getContentAsString()).contains(RecuperacionService.ENLACE_INVALIDO);
                }
            }
            assertThat(codigos).containsExactlyInAnyOrder(204, 400);
        } finally {
            pool.shutdownNow();
        }
        // La versión de credenciales subió una sola vez
        assertThat(jdbc.queryForObject("SELECT version_credenciales FROM usuario WHERE email = ?", Integer.class, email))
                .isEqualTo(1);
    }

    @Test
    void pedirUnEnlaceNuevoInvalidaElAnterior() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String primero = pedirEnlace(email);
        // Sin esperar los 2 minutos entre solicitudes al mismo correo: directo a la cola
        recuperacion.procesarSolicitud(email);
        String segundo = token(correos.enviadosA(email).getLast());
        assertThat(segundo).isNotEqualTo(primero);
        // El correo con el enlace invalidado, que aún no había salido, ya no se enviará
        assertThat(correos.enviadosA(email)).hasSize(1);

        restablecer(primero, NUEVA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(RecuperacionService.ENLACE_INVALIDO));
        restablecer(segundo, NUEVA).andExpect(status().isNoContent());
    }

    @Test
    void tokenDesconocidoDevuelve400ConElMismoMensaje() throws Exception {
        restablecer("token-que-no-existe", NUEVA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(RecuperacionService.ENLACE_INVALIDO))
                .andExpect(jsonPath("$.errores").doesNotExist());
    }

    @Test
    void siLaCuentaSeDesactivoElEnlaceNoSirve() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String token = pedirEnlace(email);
        jdbc.update("UPDATE usuario SET activo = false WHERE email = ?", email);

        restablecer(token, NUEVA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(RecuperacionService.ENLACE_INVALIDO));
    }

    @Test
    void restablecerRevocaTodasLasSesionesDelUsuario() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String sesion1 = valorCookie(login(email, CONTRASENA).andExpect(status().isOk()).andReturn().getResponse());
        String sesion2 = valorCookie(login(email, CONTRASENA).andExpect(status().isOk()).andReturn().getResponse());

        restablecer(pedirEnlace(email), NUEVA).andExpect(status().isNoContent());

        for (String refresco : List.of(sesion1, sesion2)) {
            mvc.perform(post("/api/publico/auth/renovar").cookie(new Cookie(CookieRefresco.NOMBRE_SEGURA, refresco)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value(SesionInvalidaException.MENSAJE));
        }
    }

    @Test
    void elAccessTokenEmitidoAntesDeRestablecerDejaDeServirAlMomento() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String acceso = JsonPath.read(login(email, CONTRASENA).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.token");
        // Con la versión ya guardada en la caché de memoria
        yo(acceso).andExpect(status().isOk());

        restablecer(pedirEnlace(email), NUEVA).andExpect(status().isNoContent());

        yo(acceso).andExpect(status().isUnauthorized());
        // El token de un login con la contraseña nueva sí sirve
        String nuevo = JsonPath.read(login(email, NUEVA).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.token");
        yo(nuevo).andExpect(status().isOk());
    }

    @Test
    void unRefreshTokenCreadoAntesDelCambioYaNoRenuevaAunqueNoEsteRevocado() throws Exception {
        // Simula la carrera con restablecer: un login simultáneo deja un refresh token con la
        // versión anterior que la revocación de restablecer no alcanzó a ver.
        String email = correoNuevo();
        UUID id = crearUsuario(email, "CLIENTE");
        String refresco = valorCookie(login(email, CONTRASENA).andExpect(status().isOk()).andReturn().getResponse());
        jdbc.update("UPDATE usuario SET version_credenciales = version_credenciales + 1 WHERE id = ?", id);

        MockHttpServletResponse resp = mvc.perform(post("/api/publico/auth/renovar")
                        .cookie(new Cookie(CookieRefresco.NOMBRE_SEGURA, refresco)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(SesionInvalidaException.MENSAJE))
                .andReturn().getResponse();
        assertThat(resp.getHeader(HttpHeaders.SET_COOKIE)).startsWith(CookieRefresco.NOMBRE_SEGURA + "=;")
                .contains("Max-Age=0");
        // Y su sesión queda revocada
        assertThat(jdbc.queryForObject("SELECT count(*) FROM token_refresco WHERE usuario_id = ? AND revocado_en IS NULL",
                Integer.class, id)).isZero();
    }

    @Test
    void elAccessTokenSinVersionDeCredencialesNoSirve() throws Exception {
        String email = correoNuevo();
        UUID id = crearUsuario(email, "CLIENTE");
        Instant ahora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(TokenService.EMISOR)
                .subject(id.toString())
                .issuedAt(ahora)
                .expiresAt(ahora.plusSeconds(600))
                .claim(TokenService.CLAIM_ROLES, List.of("CLIENTE"))
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();

        yo(token).andExpect(status().isUnauthorized());
    }

    @Test
    void restablecerReiniciaLosFallosDeLoginDelCorreo() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        RequestPostProcessor ip = ipFija();
        for (int i = 0; i < 5; i++) {
            login(email, "Incorrecta1", ip).andExpect(status().isUnauthorized());
        }
        login(email, CONTRASENA, ip).andExpect(status().isTooManyRequests());

        restablecer(pedirEnlace(email), NUEVA).andExpect(status().isNoContent());

        login(email, NUEVA, ip).andExpect(status().isOk());
    }

    @Test
    void siFallaElEnvioElLogNoLlevaElMensajeNiElDestinatario(CapturedOutput salida) {
        cola.ejecutar(TipoCorreo.RECUPERAR_CONTRASENA, () -> {
            throw new IllegalStateException("No se pudo enviar a secreto-del-log@barberia.test");
        });
        esperarCola();

        assertThat(salida.getOut()).contains("No se pudo preparar un correo RECUPERAR_CONTRASENA")
                .contains("java.lang.IllegalStateException")
                .doesNotContain("secreto-del-log@barberia.test");
    }

    @Test
    void contrasenaNuevaConLasReglasDelRegistro() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String token = pedirEnlace(email);

        restablecer(token, "corta")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("contrasena"))
                .andExpect(jsonPath("$.errores[0].mensaje").value("debe tener entre 8 y 72 caracteres"));
        // 72 caracteres pero más de 72 bytes en UTF-8
        restablecer(token, "ñ".repeat(40))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("contrasena"));
        mvc.perform(post("/api/publico/auth/restablecer-contrasena")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contrasena\":\"" + NUEVA + "\"}")
                        .with(ipNueva()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("token"));

        // Los errores de validación no consumen el enlace
        restablecer(token, NUEVA).andExpect(status().isNoContent());
    }

    // --- límites ---

    @Test
    void elLimitePorCorreoRespondeElMismo202SinEnviarOtroCorreo() throws Exception {
        String email = correoNuevo();
        crearUsuario(email, "CLIENTE");
        String esperado = respuestaSolicitud(email);
        // Antes de 2 minutos (y más allá de 3 por hora): misma respuesta, ningún correo nuevo
        for (int i = 0; i < 5; i++) {
            assertThat(respuestaSolicitud(email)).isEqualTo(esperado);
        }
        esperarCola();

        assertThat(esperado).startsWith("202 ");
        assertThat(correos.enviadosA(email)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM token_recuperacion t JOIN usuario u ON u.id = t.usuario_id "
                + "WHERE u.email = ?", Integer.class, email)).isEqualTo(1);
    }

    @Test
    void demasiadasSolicitudesDesdeLaMismaIpDevuelven429() throws Exception {
        RequestPostProcessor ip = ipFija();
        for (int i = 0; i < 10; i++) {
            solicitar(correoNuevo(), ip).andExpect(status().isAccepted());
        }
        solicitar(correoNuevo(), ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.detail").value(DemasiadosIntentosException.MENSAJE_RECUPERACION));
    }

    @Test
    void demasiadosIntentosDeRestablecerDesdeLaMismaIpDevuelven429() throws Exception {
        RequestPostProcessor ip = ipFija();
        for (int i = 0; i < 10; i++) {
            restablecer("token-falso-" + i, NUEVA, ip).andExpect(status().isBadRequest());
        }
        restablecer("token-falso", NUEVA, ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.detail").value(DemasiadosIntentosException.MENSAJE_RESTABLECER));
    }

    // --- limpieza y configuración ---

    @Test
    void laLimpiezaBorraLosEnlacesVencidos() throws Exception {
        String email1 = correoNuevo();
        crearUsuario(email1, "CLIENTE");
        String vencido = pedirEnlace(email1);
        String email2 = correoNuevo();
        crearUsuario(email2, "CLIENTE");
        String vigente = pedirEnlace(email2);
        jdbc.update("UPDATE token_recuperacion SET creado_en = now() - interval '2 hours', "
                + "vence_en = now() - interval '90 minutes' WHERE hash = ?", TokenOpaco.hash(vencido));

        limpieza.limpiar();

        assertThat(existe(vencido)).isFalse();
        assertThat(existe(vigente)).isTrue();
    }

    @Test
    void laBaseImpideDosEnlacesVigentesYVencimientosDeMasDe30Minutos() {
        String email = correoNuevo();
        UUID id = crearUsuario(email, "CLIENTE");
        String insertar = "INSERT INTO token_recuperacion (id, usuario_id, hash, creado_en, vence_en) "
                + "VALUES (gen_random_uuid(), ?, ?, now(), now() + ?::interval)";
        jdbc.update(insertar, id, TokenOpaco.hash(UUID.randomUUID().toString()), "30 minutes");

        assertThatThrownBy(() -> jdbc.update(insertar, id, TokenOpaco.hash(UUID.randomUUID().toString()), "10 minutes"))
                .hasMessageContaining("ux_token_recuperacion_vigente");
        jdbc.update("UPDATE token_recuperacion SET invalidado_en = now() WHERE usuario_id = ?", id);
        assertThatThrownBy(() -> jdbc.update(insertar, id, TokenOpaco.hash(UUID.randomUUID().toString()), "31 minutes"))
                .hasMessageContaining("check");
    }

    @Test
    void laUrlDelFrontendEsObligatoriaYHttpsFueraDeDev() {
        MockEnvironment prod = new MockEnvironment();
        MockEnvironment dev = new MockEnvironment();
        dev.setActiveProfiles("dev");

        assertThat(RecuperacionService.validarUrlFrontend("https://app.barberia.pe/", prod)).isEqualTo("https://app.barberia.pe");
        assertThat(RecuperacionService.validarUrlFrontend("http://localhost:4200", dev)).isEqualTo("http://localhost:4200");
        assertThatThrownBy(() -> RecuperacionService.validarUrlFrontend("", prod)).hasMessageContaining("FRONTEND_URL");
        assertThatThrownBy(() -> RecuperacionService.validarUrlFrontend("http://app.barberia.pe", prod)).hasMessageContaining("https");
        assertThatThrownBy(() -> RecuperacionService.validarUrlFrontend("https://app.barberia.pe/#x", prod)).hasMessageContaining("https");
        assertThatThrownBy(() -> RecuperacionService.validarUrlFrontend("app.barberia.pe", prod)).hasMessageContaining("https");
    }

    // --- ayudas ---

    private UUID crearUsuario(String email, String rol) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO usuario (id, email, hash_contrasena, verificado) VALUES (?, ?, ?, true)",
                id, email, encoder.encode(CONTRASENA));
        jdbc.update("INSERT INTO usuario_rol (usuario_id, rol) VALUES (?, ?)", id, rol);
        return id;
    }

    /** Pide un enlace, espera a que se procese y devuelve el token del último correo recibido. */
    private String pedirEnlace(String email) throws Exception {
        solicitar(email).andExpect(status().isAccepted());
        esperarCola();
        return token(correos.enviadosA(email).getLast());
    }

    private String respuestaSolicitud(String email) throws Exception {
        MockHttpServletResponse resp = solicitar(email).andReturn().getResponse();
        return resp.getStatus() + " " + resp.getContentAsString() + " " + resp.getHeader(HttpHeaders.SET_COOKIE);
    }

    private ResultActions solicitar(String email) throws Exception {
        return solicitar(email, ipNueva());
    }

    private ResultActions solicitar(String email, RequestPostProcessor ip) throws Exception {
        return mvc.perform(post("/api/publico/auth/recuperar-contrasena")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\"}".formatted(email))
                .with(ip));
    }

    private ResultActions restablecer(String token, String contrasena) throws Exception {
        return restablecer(token, contrasena, ipNueva());
    }

    private ResultActions restablecer(String token, String contrasena, RequestPostProcessor ip) throws Exception {
        return mvc.perform(post("/api/publico/auth/restablecer-contrasena")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"%s\",\"contrasena\":\"%s\"}".formatted(token, contrasena))
                .with(ip));
    }

    private ResultActions login(String email, String contrasena) throws Exception {
        return login(email, contrasena, ipNueva());
    }

    private ResultActions login(String email, String contrasena, RequestPostProcessor ip) throws Exception {
        return mvc.perform(post("/api/publico/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"contrasena\":\"%s\"}".formatted(email, contrasena))
                .with(ip));
    }

    private ResultActions yo(String acceso) throws Exception {
        return mvc.perform(get("/api/yo").header("Authorization", "Bearer " + acceso));
    }

    /** Espera a que la cola procese lo encolado hasta ahora (es FIFO de un solo hilo). */
    private void esperarCola() {
        CountDownLatch listo = new CountDownLatch(1);
        cola.ejecutar(TipoCorreo.RECUPERAR_CONTRASENA, listo::countDown);
        try {
            assertThat(listo.await(30, TimeUnit.SECONDS)).as("la cola terminó a tiempo").isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private boolean existe(String token) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM token_recuperacion WHERE hash = ?", Integer.class,
                TokenOpaco.hash(token));
        return n != null && n > 0;
    }

    private static String token(CorreoRecibido correo) {
        Matcher m = TOKEN.matcher(correo.texto());
        assertThat(m.find()).as("el correo lleva el enlace").isTrue();
        return m.group(1);
    }

    private static String valorCookie(MockHttpServletResponse resp) {
        String setCookie = resp.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).startsWith(CookieRefresco.NOMBRE_SEGURA + "=");
        return setCookie.substring(CookieRefresco.NOMBRE_SEGURA.length() + 1, setCookie.indexOf(';'));
    }

    /** IPv6 de un /64 propio de la prueba: no comparte contador con {@code ipNueva()} (10.x.x.x). */
    private static RequestPostProcessor ipFija() {
        String ip = "2001:db8:%x:%x::1".formatted(ThreadLocalRandom.current().nextInt(0x10000),
                ThreadLocalRandom.current().nextInt(0x10000));
        return peticion -> {
            peticion.setRemoteAddr(ip);
            return peticion;
        };
    }

    private static String correoNuevo() {
        return "recuperar-" + UUID.randomUUID() + "@barberia.test";
    }
}
