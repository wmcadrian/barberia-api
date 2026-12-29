package com.barberia.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** F1-03 (registro y login con JWT) y F1-04 (acceso por rol). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AutenticacionTest {

    private static final String CONTRASENA = "Secreta123";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    JwtEncoder jwtEncoder;

    @Autowired
    JwtDecoder decoder;

    @Test
    void registroCreaClienteYDevuelveSesion() throws Exception {
        String email = correoNuevo();
        String body = mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(email, "987654321"))
                        .with(ipNueva()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.usuario.roles[0]").value("CLIENTE"))
                .andExpect(jsonPath("$.usuario.nombre").value("Cliente de prueba"))
                .andReturn().getResponse().getContentAsString();

        String token = JsonPath.read(body, "$.token");
        mvc.perform(get("/api/yo").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.nombre").value("Cliente de prueba"))
                .andExpect(jsonPath("$.verificado").value(false));

        Integer clientes = jdbc.queryForObject(
                "SELECT count(*) FROM cliente c JOIN usuario u ON u.id = c.usuario_id WHERE u.email = ?",
                Integer.class, email);
        assertThat(clientes).isEqualTo(1);
    }

    @Test
    void registroConElCorreoDeUnInvitadoCreaUnaFichaPropiaYNoTocaLaDelInvitado() throws Exception {
        String email = correoNuevo();
        UUID idInvitado = UUID.randomUUID();
        jdbc.update("INSERT INTO cliente (id, email, nombre, telefono, fecha_nacimiento, visitas, beneficios_disponibles) "
                + "VALUES (?, ?, 'Invitado', '911111111', DATE '1980-01-01', 4, 1)", idInvitado, email);
        var antes = jdbc.queryForMap("SELECT * FROM cliente WHERE id = ?", idInvitado);

        String body = mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(email.toUpperCase(), "922222222")
                                .replace("\"fechaNacimiento\":\"1995-05-20\",", ""))
                        .with(ipNueva()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.usuario.nombre").value("Cliente de prueba"))
                .andReturn().getResponse().getContentAsString();

        // La ficha del invitado queda exactamente igual y sin cuenta
        assertThat(jdbc.queryForMap("SELECT * FROM cliente WHERE id = ?", idInvitado)).isEqualTo(antes);
        assertThat(antes.get("usuario_id")).isNull();

        // La cuenta tiene su propia ficha, sin nada copiado del invitado
        var propia = jdbc.queryForMap(
                "SELECT c.id, c.nombre, c.telefono, c.fecha_nacimiento, c.visitas, c.beneficios_disponibles "
                        + "FROM cliente c JOIN usuario u ON u.id = c.usuario_id WHERE u.email = ?", email);
        assertThat(propia.get("id")).isNotEqualTo(idInvitado);
        assertThat(propia.get("nombre")).isEqualTo("Cliente de prueba");
        assertThat(propia.get("telefono")).isEqualTo("922222222");
        assertThat(propia.get("fecha_nacimiento")).isNull();
        assertThat(propia.get("visitas")).isEqualTo(0);
        assertThat(propia.get("beneficios_disponibles")).isEqualTo(0);

        // Con su sesión ve sus datos, no los del invitado
        String token = JsonPath.read(body, "$.token");
        mvc.perform(get("/api/yo").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Cliente de prueba"));
    }

    @Test
    void registroDuplicadoDevuelve409() throws Exception {
        String email = correoNuevo();
        registrar(email);
        mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(email, "987654321"))
                        .with(ipNueva()))
                .andExpect(status().isConflict());
    }

    @Test
    void registroConDatosInvalidosDevuelve400() throws Exception {
        mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(correoNuevo(), "12345"))
                        .with(ipNueva()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void loginCorrectoEIncorrecto() throws Exception {
        String email = correoNuevo();
        registrar(email);

        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(email, CONTRASENA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(email, "otra-cosa"))
                        .with(ipNueva()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(CuentaService.CREDENCIALES_INVALIDAS));

        // Correo inexistente: el mismo mensaje, no revela si la cuenta existe
        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(correoNuevo(), CONTRASENA))
                        .with(ipNueva()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(CuentaService.CREDENCIALES_INVALIDAS));
    }

    @Test
    void elAccessTokenNoLlevaElCorreo() throws Exception {
        String token = registrar(correoNuevo());
        Jwt jwt = decoder.decode(token);
        assertThat(jwt.getClaims()).doesNotContainKey("email");
        assertThat(jwt.getSubject()).isNotBlank();
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("CLIENTE");
    }

    @Test
    void sinTokenOTokenInvalidoDevuelve401() throws Exception {
        mvc.perform(get("/api/yo")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/yo").header("Authorization", "Bearer no-es-un-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cadaRolSoloEntraASusRutas() throws Exception {
        String cliente = registrar(correoNuevo());
        String barbero = tokenDeUsuarioConRoles("BARBERO");
        String admin = tokenDeUsuarioConRoles("ADMIN");

        esperar(cliente, "/api/cliente/prueba", 200);
        esperar(cliente, "/api/barbero/prueba", 403);
        esperar(cliente, "/api/admin/prueba", 403);

        esperar(barbero, "/api/barbero/prueba", 200);
        esperar(barbero, "/api/admin/prueba", 403);
        esperar(barbero, "/api/cliente/prueba", 403);

        esperar(admin, "/api/admin/prueba", 200);
        esperar(admin, "/api/barbero/prueba", 200);
    }

    @Test
    void usuarioDesactivadoNoPuedeIniciarSesion() throws Exception {
        String email = correoNuevo();
        registrar(email);
        jdbc.update("UPDATE usuario SET activo = false WHERE email = ?", email);

        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(email, CONTRASENA))
                        .with(ipNueva()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(CuentaService.CREDENCIALES_INVALIDAS));
    }

    @Test
    void yoDevuelveNombreNuloSiLaCuentaNoTieneFichaDeCliente() throws Exception {
        String admin = tokenDeUsuarioConRoles("ADMIN");
        mvc.perform(get("/api/yo").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.roles[0]").value("ADMIN"));
    }

    @Test
    void tokenFirmadoConOtroEmisorDevuelve401() throws Exception {
        Instant ahora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("otro-emisor")
                .subject(UUID.randomUUID().toString())
                .issuedAt(ahora)
                .expiresAt(ahora.plusSeconds(600))
                .claim("roles", List.of("ADMIN"))
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();

        mvc.perform(get("/api/admin/prueba").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginConCorreoOContrasenaDemasiadoLargosDevuelve400() throws Exception {
        String correoLargo = "a".repeat(250) + "@b.pe";
        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(correoLargo, CONTRASENA))
                        .with(ipNueva()))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(correoNuevo(), "x".repeat(73)))
                        .with(ipNueva()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sinSecretoJwtLaAppNoArranca() {
        MockEnvironment produccion = new MockEnvironment();
        assertThatThrownBy(() -> new JwtConfig("", produccion))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new JwtConfig("corto", produccion))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void elSecretoDeDesarrolloSoloSePermiteEnElPerfilDev() {
        assertThatThrownBy(() -> new JwtConfig(JwtConfig.SECRETO_DESARROLLO, new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("perfil dev");
        MockEnvironment dev = new MockEnvironment();
        dev.setActiveProfiles("dev");
        assertThatCode(() -> new JwtConfig(JwtConfig.SECRETO_DESARROLLO, dev)).doesNotThrowAnyException();
    }

    @Test
    void laCookieSinSecureSoloSePermiteEnElPerfilDev() {
        assertThatThrownBy(() -> new CookieRefresco(false, new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("REFRESCO_COOKIE_SEGURA");
        MockEnvironment dev = new MockEnvironment();
        dev.setActiveProfiles("dev");
        assertThatCode(() -> new CookieRefresco(false, dev)).doesNotThrowAnyException();
        assertThatCode(() -> new CookieRefresco(true, new MockEnvironment())).doesNotThrowAnyException();
    }

    @Test
    void laCookieSeguraLlevaElPrefijoSecureYLaDeDevNo() {
        CookieRefresco segura = new CookieRefresco(true, new MockEnvironment());
        assertThat(segura.crear("abc", Instant.now().plusSeconds(60)).toString())
                .startsWith("__Secure-refresco_sesion=abc;").contains("; Secure").contains("HttpOnly");

        MockEnvironment dev = new MockEnvironment();
        dev.setActiveProfiles("dev");
        CookieRefresco sinSecure = new CookieRefresco(false, dev);
        assertThat(sinSecure.crear("abc", Instant.now().plusSeconds(60)).toString())
                .startsWith("refresco_sesion=abc;").doesNotContain("Secure");

        // Cada configuración lee solo su propio nombre
        MockHttpServletRequest peticion = new MockHttpServletRequest();
        peticion.setCookies(new jakarta.servlet.http.Cookie("refresco_sesion", "dev"));
        assertThat(sinSecure.leer(peticion)).isEqualTo("dev");
        assertThat(segura.leer(peticion)).isNull();
        peticion.setCookies(new jakarta.servlet.http.Cookie("__Secure-refresco_sesion", "prod"));
        assertThat(segura.leer(peticion)).isEqualTo("prod");
        assertThat(sinSecure.leer(peticion)).isNull();
    }

    @Test
    void elPerfilDevNoArrancaEnRailway() {
        MockEnvironment devEnRailway = new MockEnvironment().withProperty("RAILWAY_ENVIRONMENT", "production");
        devEnRailway.setActiveProfiles("dev");
        assertThatThrownBy(() -> ProteccionPerfilDev.verificar(devEnRailway))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("perfil dev")
                .hasMessageContaining("Railway");

        MockEnvironment dev = new MockEnvironment();
        dev.setActiveProfiles("dev");
        assertThatCode(() -> ProteccionPerfilDev.verificar(dev)).doesNotThrowAnyException();
        assertThatCode(() -> ProteccionPerfilDev.verificar(new MockEnvironment().withProperty("RAILWAY_ENVIRONMENT", "production")))
                .doesNotThrowAnyException();
    }

    @Test
    void contrasenaDeMasDe72BytesDevuelve400EnRegistroYLogin() throws Exception {
        String contrasena = "ñ".repeat(40); // 40 caracteres, 80 bytes en UTF-8
        mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(correoNuevo(), "987654321").replace(CONTRASENA, contrasena))
                        .with(ipNueva()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("contrasena"))
                .andExpect(jsonPath("$.errores[0].mensaje").value(
                        "es demasiado larga: máximo 72 bytes (las letras con tilde y la ñ cuentan doble)"));
        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(correoNuevo(), contrasena))
                        .with(ipNueva()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("contrasena"));
    }

    @Test
    void registrosSimultaneosConElMismoCorreoDanUn201YElResto409() throws Exception {
        String email = correoNuevo();
        int hilos = 6;
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        try {
            List<Future<Integer>> resultados = new ArrayList<>();
            for (int i = 0; i < hilos; i++) {
                RequestPostProcessor ip = ipNueva();
                resultados.add(pool.submit(() -> {
                    salida.await();
                    return mvc.perform(post("/api/publico/auth/registro")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(registro(email, "987654321"))
                                    .with(ip))
                            .andReturn().getResponse().getStatus();
                }));
            }
            salida.countDown();
            List<Integer> codigos = new ArrayList<>();
            for (Future<Integer> r : resultados) {
                codigos.add(r.get());
            }
            assertThat(codigos).containsOnly(201, 409);
            assertThat(codigos).filteredOn(c -> c == 201).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        Integer cuentas = jdbc.queryForObject("SELECT count(*) FROM usuario WHERE lower(email) = ?", Integer.class, email);
        assertThat(cuentas).isEqualTo(1);
    }

    // --- ayudas ---

    private void esperar(String token, String ruta, int codigo) throws Exception {
        mvc.perform(get(ruta).header("Authorization", "Bearer " + token))
                .andExpect(status().is(codigo));
    }

    private String registrar(String email) throws Exception {
        String body = mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(email, "987654321"))
                        .with(ipNueva()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private String tokenDeUsuarioConRoles(String rol) throws Exception {
        String email = correoNuevo();
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO usuario (id, email, hash_contrasena, verificado) VALUES (?, ?, ?, true)",
                id, email, encoder.encode(CONTRASENA));
        jdbc.update("INSERT INTO usuario_rol (usuario_id, rol) VALUES (?, ?)", id, rol);
        String body = mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(email, CONTRASENA)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    /** IP distinta por petición para que el límite de intentos por IP no cruce pruebas. */
    static RequestPostProcessor ipNueva() {
        String ip = "10." + ThreadLocalRandom.current().nextInt(256) + "." + ThreadLocalRandom.current().nextInt(256)
                + "." + ThreadLocalRandom.current().nextInt(1, 255);
        return peticion -> {
            peticion.setRemoteAddr(ip);
            return peticion;
        };
    }

    private static String correoNuevo() {
        return "prueba-" + UUID.randomUUID() + "@barberia.test";
    }

    private static String registro(String email, String telefono) {
        return """
                {"nombre":"Cliente de prueba","email":"%s","telefono":"%s","contrasena":"%s",
                 "fechaNacimiento":"1995-05-20","aceptaPrivacidad":true,"aceptaMarketing":false}
                """.formatted(email, telefono, CONTRASENA);
    }

    private static String login(String email, String contrasena) {
        return """
                {"email":"%s","contrasena":"%s"}
                """.formatted(email, contrasena);
    }
}
