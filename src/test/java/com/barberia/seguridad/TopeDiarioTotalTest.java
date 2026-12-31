package com.barberia.seguridad;

import static com.barberia.seguridad.AutenticacionTest.ipNueva;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.barberia.TestcontainersConfiguration;
import com.barberia.correos.TipoCorreo;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/** F1-09: tope diario total de correos de contraseña, de la petición HTTP a la base (contexto propio, con tope 2). */
@SpringBootTest(properties = "barberia.recuperacion.max-diario-total=2")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class TopeDiarioTotalTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ColaRecuperacion cola;

    @Test
    void alLlegarAlTotalSeRespondeIgualSinCrearEnlacesNiCorreos(CapturedOutput salida) throws Exception {
        List<String> respuestas = new ArrayList<>();
        List<String> emails = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String email = "tope-" + UUID.randomUUID() + "@barberia.test";
            emails.add(email);
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO usuario (id, email, hash_contrasena, verificado) VALUES (?, ?, 'x', true)", id, email);
            jdbc.update("INSERT INTO usuario_rol (usuario_id, rol) VALUES (?, 'CLIENTE')", id);
            MockHttpServletResponse r = mvc.perform(post("/api/publico/auth/recuperar-contrasena")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"%s\"}".formatted(email)).with(ipNueva()))
                    .andReturn().getResponse();
            respuestas.add(r.getStatus() + r.getContentAsString());
        }
        CountDownLatch procesadas = new CountDownLatch(1);
        cola.ejecutar(TipoCorreo.RECUPERAR_CONTRASENA, procesadas::countDown);
        assertThat(procesadas.await(30, TimeUnit.SECONDS)).isTrue();

        assertThat(respuestas).allMatch(r -> r.startsWith("202")).containsOnly(respuestas.getFirst());
        assertThat(jdbc.queryForList("SELECT destinatario FROM email_enviado", String.class))
                .containsExactlyInAnyOrderElementsOf(emails.subList(0, 2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM token_recuperacion", Integer.class)).isEqualTo(2);
        assertThat(salida.getAll()).containsOnlyOnce("Tope diario de correos").doesNotContain(emails.get(2), emails.get(3));
    }
}
