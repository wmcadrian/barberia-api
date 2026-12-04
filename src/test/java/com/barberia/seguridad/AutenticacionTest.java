package com.barberia.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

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

    @Test
    void registroCreaClienteYDevuelveSesion() throws Exception {
        String email = correoNuevo();
        String body = mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(email, "987654321")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.usuario.roles[0]").value("CLIENTE"))
                .andReturn().getResponse().getContentAsString();

        String token = JsonPath.read(body, "$.token");
        mvc.perform(get("/api/yo").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.verificado").value(false));

        Integer clientes = jdbc.queryForObject(
                "SELECT count(*) FROM cliente c JOIN usuario u ON u.id = c.usuario_id WHERE u.email = ?",
                Integer.class, email);
        assertThat(clientes).isEqualTo(1);
    }

    @Test
    void registroVinculaLaFichaDeUnInvitado() throws Exception {
        String email = correoNuevo();
        UUID idInvitado = UUID.randomUUID();
        jdbc.update("INSERT INTO cliente (id, email, nombre, telefono, visitas) VALUES (?, ?, 'Invitado', '911111111', 4)",
                idInvitado, email);

        mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(email.toUpperCase(), "922222222")))
                .andExpect(status().isCreated());

        var fila = jdbc.queryForMap("SELECT usuario_id, telefono, visitas FROM cliente WHERE id = ?", idInvitado);
        assertThat(fila.get("usuario_id")).isNotNull();
        assertThat(fila.get("telefono")).isEqualTo("922222222");
        assertThat(fila.get("visitas")).isEqualTo(4);
    }

    @Test
    void registroDuplicadoDevuelve409() throws Exception {
        String email = correoNuevo();
        registrar(email);
        mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(email, "987654321")))
                .andExpect(status().isConflict());
    }

    @Test
    void registroConDatosInvalidosDevuelve400() throws Exception {
        mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(correoNuevo(), "12345")))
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
                        .content(login(email, "otra-cosa")))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(correoNuevo(), CONTRASENA)))
                .andExpect(status().isUnauthorized());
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
                        .content(login(email, CONTRASENA)))
                .andExpect(status().isForbidden());
    }

    // --- ayudas ---

    private void esperar(String token, String ruta, int codigo) throws Exception {
        mvc.perform(get(ruta).header("Authorization", "Bearer " + token))
                .andExpect(status().is(codigo));
    }

    private String registrar(String email) throws Exception {
        String body = mvc.perform(post("/api/publico/auth/registro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registro(email, "987654321")))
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
