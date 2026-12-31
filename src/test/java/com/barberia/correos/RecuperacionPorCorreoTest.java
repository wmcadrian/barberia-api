package com.barberia.correos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.TestcontainersConfiguration;
import com.barberia.correos.BrevoSimulado.Peticion;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** F1-09 con F1-05, de punta a punta: con la tarea programada real, el enlace llega intacto a Brevo y sirve. */
@SpringBootTest(properties = {
    "barberia.correos.envio-cron=* * * * * *",
    "barberia.correos.brevo.api-key=xkeysib-de-prueba",
    "barberia.correos.remitente.correo=citas@barberia.test"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext // la tarea programada no debe seguir corriendo durante las demás pruebas
class RecuperacionPorCorreoTest {

    private static final BrevoSimulado BREVO = new BrevoSimulado();

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @DynamicPropertySource
    static void usarBrevoSimulado(DynamicPropertyRegistry propiedades) {
        propiedades.add("barberia.correos.brevo.url", BREVO::url);
    }

    @AfterAll
    static void cerrarBrevo() {
        BREVO.close();
    }

    @Test
    void elEnlaceDelCorreoLlegaIntactoYCambiaLaContrasena(CapturedOutput salida) throws Exception {
        String email = "correo-" + UUID.randomUUID() + "@barberia.test";
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO usuario (id, email, hash_contrasena, verificado) VALUES (?, ?, '{bcrypt}x', true)", id, email);
        jdbc.update("INSERT INTO usuario_rol (usuario_id, rol) VALUES (?, 'CLIENTE')", id);

        mvc.perform(post("/api/publico/auth/recuperar-contrasena").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\"}".formatted(email))).andExpect(status().isAccepted());

        Peticion p = BREVO.esperarPeticion();
        assertThat((String) JsonPath.read(p.cuerpo(), "$.subject")).isEqualTo("Restablece tu contraseña");
        String texto = JsonPath.read(p.cuerpo(), "$.textContent");
        Matcher m = Pattern.compile("https://app\\.barberia\\.test/restablecer-contrasena#token=([A-Za-z0-9_-]{43})\n")
                .matcher(texto);
        assertThat(m.find()).isTrue();
        String enlace = m.group().strip();
        // El correo entero, en texto plano y sin HTML: Brevo reescribiría el enlace
        assertThat(texto).isEqualTo("""
                BARBERÍA

                Restablece tu contraseña

                Hola:

                Recibimos una solicitud para restablecer la contraseña de tu cuenta en la barbería.
                Para elegir una nueva, abre este enlace (vence en 30 minutos y solo se puede usar una vez):

                %s

                Si no fuiste tú, ignora este correo: tu contraseña no cambiará.

                --
                Barbería
                Los enlaces de este correo son personales: no los reenvíes.
                """.formatted(enlace));
        assertThat(p.cuerpo()).doesNotContain("htmlContent");

        mvc.perform(post("/api/publico/auth/restablecer-contrasena").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"%s\",\"contrasena\":\"OtraClave456\"}".formatted(m.group(1))))
                .andExpect(status().isNoContent());
        assertThat(salida.getAll()).doesNotContain(email, m.group(1), "xkeysib-de-prueba");
    }
}
