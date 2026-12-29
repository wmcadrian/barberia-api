package com.barberia.seguridad;

import static com.barberia.seguridad.AutenticacionTest.ipNueva;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

/** F1-03: access token corto, refresh token rotativo en cookie, renovación, cierre de sesión y CORS. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SesionTest {

    private static final String CONTRASENA = "Secreta123";
    private static final String FRONTEND = "http://localhost:4200";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JwtDecoder decoder;

    @Autowired
    LimpiezaTokensRefresco limpieza;

    @Test
    void loginDevuelveAccessTokenDe15MinutosYCookieDeRefresco() throws Exception {
        String email = correoNuevo();
        registrar(email);

        Instant antes = Instant.now();
        MockHttpServletResponse resp = mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(email, CONTRASENA))
                        .with(ipNueva()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.usuario.email").value(email))
                .andExpect(jsonPath("$.refresco").doesNotExist())
                .andReturn().getResponse();

        String body = resp.getContentAsString();
        Jwt jwt = decoder.decode(JsonPath.read(body, "$.token"));
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
        Instant expiraEn = Instant.parse(JsonPath.read(body, "$.expiraEn"));
        assertThat(expiraEn).isBetween(antes.plus(Duration.ofMinutes(14)), Instant.now().plus(Duration.ofMinutes(15)));

        String setCookie = resp.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .startsWith("__Secure-refresco_sesion=")
                .contains("Path=/api/publico/auth")
                .containsPattern("Max-Age=(604800|60479\\d);")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Strict");
        String refresco = valorCookie(resp);
        assertThat(body).doesNotContain(refresco);
    }

    @Test
    void registroIniciaSesionConCookieDeRefresco() throws Exception {
        MockHttpServletResponse resp = mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(correoNuevo()))
                        .with(ipNueva()))
                .andExpect(status().isCreated())
                .andReturn().getResponse();
        assertThat(valorCookie(resp)).isNotBlank();

        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(valorCookie(resp))))
                .andExpect(status().isOk());
    }

    @Test
    void enLaBaseSoloSeGuardaElHashDelRefreshToken() throws Exception {
        String email = correoNuevo();
        String refresco = valorCookie(registrar(email));

        List<String> hashes = jdbc.queryForList(
                "SELECT t.hash FROM token_refresco t JOIN usuario u ON u.id = t.usuario_id WHERE u.email = ?",
                String.class, email);
        assertThat(hashes).containsExactly(SesionService.hash(refresco));
        assertThat(hashes.getFirst()).isNotEqualTo(refresco).hasSize(64);
    }

    @Test
    void renovarRotaElTokenYDevuelveUnAccessTokenNuevo() throws Exception {
        String email = correoNuevo();
        String r1 = valorCookie(registrar(email));

        MockHttpServletResponse resp = mvc.perform(post("/api/publico/auth/renovar")
                        .header(HttpHeaders.ORIGIN, FRONTEND)
                        .cookie(cookie(r1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.expiraEn").isNotEmpty())
                .andExpect(jsonPath("$.usuario.email").value(email))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"))
                .andReturn().getResponse();
        String r2 = valorCookie(resp);
        assertThat(r2).isNotBlank().isNotEqualTo(r1);

        String token = JsonPath.read(resp.getContentAsString(), "$.token");
        mvc.perform(get("/api/yo").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        // El nuevo sigue sirviendo
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r2)))
                .andExpect(status().isOk());
    }

    @Test
    void reutilizarUnRefreshTokenRevocaTodasLasSesionesDelUsuario() throws Exception {
        String email = correoNuevo();
        String r1 = valorCookie(registrar(email));
        String otraSesion = valorCookie(loginOk(email));

        String r2 = valorCookie(mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r1)))
                .andExpect(status().isOk())
                .andReturn().getResponse());

        // Alguien vuelve a presentar r1, usado hace más que el periodo de gracia: 401 y se borra la cookie
        jdbc.update("UPDATE token_refresco SET usado_en = now() - interval '11 seconds' WHERE hash = ?",
                SesionService.hash(r1));
        MockHttpServletResponse reuso = mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r1)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value(SesionInvalidaException.MENSAJE))
                .andReturn().getResponse();
        assertThat(reuso.getHeader(HttpHeaders.SET_COOKIE)).startsWith("__Secure-refresco_sesion=").contains("Max-Age=0");

        // Quedan revocados el token nuevo de esa sesión y las otras sesiones del usuario
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r2)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(otraSesion)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void dentroDelPeriodoDeGraciaUnTokenRecienRotadoDa401SinRevocarNiBorrarCookie() throws Exception {
        String email = correoNuevo();
        String r1 = valorCookie(registrar(email));
        String otraSesion = valorCookie(loginOk(email));

        String r2 = valorCookie(mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r1)))
                .andExpect(status().isOk())
                .andReturn().getResponse());

        // Segunda renovación casi simultánea con r1 (otra pestaña): 401 sin Set-Cookie
        MockHttpServletResponse segunda = mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r1)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(SesionInvalidaException.MENSAJE))
                .andReturn().getResponse();
        assertThat(segunda.getHeader(HttpHeaders.SET_COOKIE)).isNull();

        // No se revocó nada
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r2)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(otraSesion)))
                .andExpect(status().isOk());
    }

    @Test
    void unTokenRevocadoPorSalirDa401SinRevocarLasOtrasSesiones() throws Exception {
        String email = correoNuevo();
        String r1 = valorCookie(registrar(email));
        String otraSesion = valorCookie(loginOk(email));
        mvc.perform(post("/api/publico/auth/salir").cookie(cookie(r1)))
                .andExpect(status().isNoContent());

        // Solo estaba revocado (nunca se rotó): 401 y se borra la cookie, pero no es robo
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r1)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(SesionInvalidaException.MENSAJE))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Max-Age=0")));
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(otraSesion)))
                .andExpect(status().isOk());
    }

    @Test
    void unTokenRotadoYLuegoRevocadoSigueContandoComoReutilizacion() throws Exception {
        String email = correoNuevo();
        String r1 = valorCookie(registrar(email));
        String otraSesion = valorCookie(loginOk(email));
        String r2 = valorCookie(mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r1)))
                .andExpect(status().isOk())
                .andReturn().getResponse());
        mvc.perform(post("/api/publico/auth/salir").cookie(cookie(r2)))
                .andExpect(status().isNoContent());

        // r1 tiene usado_en: presentarlo es reutilización y se revocan todas las sesiones
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r1)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(otraSesion)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void laSesionTieneVencimientoAbsolutoDe30DiasDesdeElLogin() throws Exception {
        String email = correoNuevo();
        String r1 = valorCookie(registrar(email));
        var fila = jdbc.queryForMap(
                "SELECT extract(epoch FROM sesion_vence_en - creado_en) AS segundos FROM token_refresco WHERE hash = ?",
                SesionService.hash(r1));
        assertThat(((Number) fila.get("segundos")).longValue()).isEqualTo(Duration.ofDays(30).toSeconds());

        // Simula una sesión a la que le queda 1 hora: rotar no la extiende
        jdbc.update("UPDATE token_refresco SET sesion_vence_en = now() + interval '1 hour', vence_en = now() + interval '1 hour' "
                + "WHERE hash = ?", SesionService.hash(r1));
        MockHttpServletResponse resp = mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(r1)))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        String r2 = valorCookie(resp);
        Boolean igual = jdbc.queryForObject(
                "SELECT t2.vence_en = t1.sesion_vence_en AND t2.sesion_vence_en = t1.sesion_vence_en "
                        + "FROM token_refresco t1, token_refresco t2 WHERE t1.hash = ? AND t2.hash = ?",
                Boolean.class, SesionService.hash(r1), SesionService.hash(r2));
        assertThat(igual).isTrue();
        assertThat(resp.getHeader(HttpHeaders.SET_COOKIE)).containsPattern("Max-Age=(3600|35\\d\\d);");
    }

    @Test
    void sesionConVencimientoAbsolutoPasadoDevuelve401() throws Exception {
        String refresco = valorCookie(registrar(correoNuevo()));
        jdbc.update("UPDATE token_refresco SET creado_en = now() - interval '31 days', "
                + "sesion_vence_en = now() - interval '1 day', vence_en = now() - interval '1 day' WHERE hash = ?",
                SesionService.hash(refresco));

        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(refresco)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void laLimpiezaBorraVencidosYRevocadosAntiguosPeroConservaLosUsadosVigentes() throws Exception {
        String vencido = valorCookie(registrar(correoNuevo()));
        String revocadoAntiguo = valorCookie(registrar(correoNuevo()));
        String usado = valorCookie(registrar(correoNuevo()));
        String vigente = valorCookie(registrar(correoNuevo()));
        jdbc.update("UPDATE token_refresco SET creado_en = now() - interval '8 days', vence_en = now() - interval '1 day' "
                + "WHERE hash = ?", SesionService.hash(vencido));
        jdbc.update("UPDATE token_refresco SET revocado_en = now() - interval '2 days' WHERE hash = ?",
                SesionService.hash(revocadoAntiguo));
        jdbc.update("UPDATE token_refresco SET usado_en = now() - interval '2 days' WHERE hash = ?",
                SesionService.hash(usado));

        limpieza.limpiar();

        assertThat(existe(vencido)).isFalse();
        assertThat(existe(revocadoAntiguo)).isFalse();
        assertThat(existe(usado)).isTrue();
        assertThat(existe(vigente)).isTrue();
    }

    @Test
    void renovarSinCookieOConTokenDesconocidoDevuelve401() throws Exception {
        mvc.perform(post("/api/publico/auth/renovar"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(SesionInvalidaException.MENSAJE));
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie("no-existe")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokenVencidoDevuelve401() throws Exception {
        String email = correoNuevo();
        String refresco = valorCookie(registrar(email));
        jdbc.update("UPDATE token_refresco SET creado_en = now() - interval '8 days', vence_en = now() - interval '1 day' "
                + "WHERE hash = ?", SesionService.hash(refresco));

        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(refresco)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void usuarioDesactivadoNoPuedeRenovar() throws Exception {
        String email = correoNuevo();
        String refresco = valorCookie(registrar(email));
        jdbc.update("UPDATE usuario SET activo = false WHERE email = ?", email);

        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(refresco)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void salirRevocaLaSesionYBorraLaCookie() throws Exception {
        String email = correoNuevo();
        String refresco = valorCookie(registrar(email));
        String otraSesion = valorCookie(loginOk(email));

        MockHttpServletResponse resp = mvc.perform(post("/api/publico/auth/salir")
                        .header(HttpHeaders.ORIGIN, FRONTEND)
                        .cookie(cookie(refresco)))
                .andExpect(status().isNoContent())
                .andReturn().getResponse();
        assertThat(resp.getHeader(HttpHeaders.SET_COOKIE))
                .startsWith("__Secure-refresco_sesion=;")
                .contains("Max-Age=0")
                .contains("Path=/api/publico/auth");

        // Solo se cierra esa sesión: la del otro dispositivo sigue
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(otraSesion)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(refresco)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void conCookieSeguraSoloSeAceptaElNombreConPrefijoSecure() throws Exception {
        String refresco = valorCookie(registrar(correoNuevo()));

        // El mismo token con el nombre sin prefijo (el de dev) no se lee: como si no hubiera cookie
        mvc.perform(post("/api/publico/auth/renovar").cookie(new Cookie(CookieRefresco.NOMBRE_DEV, refresco)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/publico/auth/renovar").cookie(cookie(refresco)))
                .andExpect(status().isOk());
    }

    @Test
    void salirSinCookieDevuelve204() throws Exception {
        mvc.perform(post("/api/publico/auth/salir"))
                .andExpect(status().isNoContent());
    }

    @Test
    void origenNoPermitidoEsRechazadoEnEndpointsConCookie() throws Exception {
        String refresco = valorCookie(registrar(correoNuevo()));

        mvc.perform(post("/api/publico/auth/renovar")
                        .header(HttpHeaders.ORIGIN, "https://sitio-malicioso.example")
                        .cookie(cookie(refresco)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/publico/auth/salir")
                        .header(HttpHeaders.ORIGIN, "https://sitio-malicioso.example")
                        .cookie(cookie(refresco)))
                .andExpect(status().isForbidden());

        // El token no se consumió: el frontend legítimo puede seguir renovando
        mvc.perform(post("/api/publico/auth/renovar")
                        .header(HttpHeaders.ORIGIN, FRONTEND)
                        .cookie(cookie(refresco)))
                .andExpect(status().isOk());
    }

    @Test
    void preflightCorsPermiteCredencialesAlFrontend() throws Exception {
        mvc.perform(options("/api/publico/auth/renovar")
                        .header(HttpHeaders.ORIGIN, FRONTEND)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));

        mvc.perform(options("/api/publico/auth/renovar")
                        .header(HttpHeaders.ORIGIN, "https://sitio-malicioso.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden());
    }

    // --- ayudas ---

    private boolean existe(String refresco) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM token_refresco WHERE hash = ?", Integer.class,
                SesionService.hash(refresco));
        return n != null && n > 0;
    }

    private MockHttpServletResponse registrar(String email) throws Exception {
        return mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(email))
                        .with(ipNueva()))
                .andExpect(status().isCreated())
                .andReturn().getResponse();
    }

    private MockHttpServletResponse loginOk(String email) throws Exception {
        return mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(email, CONTRASENA))
                        .with(ipNueva()))
                .andExpect(status().isOk())
                .andReturn().getResponse();
    }

    private static String valorCookie(MockHttpServletResponse resp) {
        String setCookie = resp.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).startsWith(CookieRefresco.NOMBRE_SEGURA + "=");
        return setCookie.substring(CookieRefresco.NOMBRE_SEGURA.length() + 1, setCookie.indexOf(';'));
    }

    private static Cookie cookie(String valor) {
        return new Cookie(CookieRefresco.NOMBRE_SEGURA, valor);
    }

    private static String correoNuevo() {
        return "sesion-" + UUID.randomUUID() + "@barberia.test";
    }

    private static String registro(String email) {
        return """
                {"nombre":"Cliente de prueba","email":"%s","telefono":"987654321","contrasena":"%s",
                 "aceptaPrivacidad":true,"aceptaMarketing":false}
                """.formatted(email, CONTRASENA);
    }

    private static String login(String email, String contrasena) {
        return """
                {"email":"%s","contrasena":"%s"}
                """.formatted(email, contrasena);
    }
}
