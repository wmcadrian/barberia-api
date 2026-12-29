package com.barberia;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Errores 400 en Problem Details con el detail y los mensajes por campo en español. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ManejadorErroresTest {

    @Autowired
    MockMvc mvc;

    @Test
    void validacionDevuelve400ConDetailEnEspanolYErroresPorCampo() throws Exception {
        mvc.perform(post("/api/publico/auth/registro")
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "en-US")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"","email":"no-es-correo","telefono":"12345","contrasena":"Secreta123",
                                 "aceptaPrivacidad":false,"aceptaMarketing":false}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value(
                        "Revisa los datos enviados. aceptaPrivacidad: debes aceptar la política de privacidad; "
                                + "email: debe ser un correo válido; nombre: es obligatorio; "
                                + "telefono: debe ser un celular de 9 dígitos que empieza con 9"))
                .andExpect(jsonPath("$.errores", hasSize(4)))
                .andExpect(jsonPath("$.errores[0].campo").value("aceptaPrivacidad"))
                .andExpect(jsonPath("$.errores[0].mensaje").value("debes aceptar la política de privacidad"))
                .andExpect(jsonPath("$.errores[1].campo").value("email"))
                .andExpect(jsonPath("$.errores[1].mensaje").value("debe ser un correo válido"))
                .andExpect(jsonPath("$.errores[2].campo").value("nombre"))
                .andExpect(jsonPath("$.errores[2].mensaje").value("es obligatorio"));
    }

    @Test
    void tamanoMaximoTieneMensajeEnEspanol() throws Exception {
        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"a@b.pe","contrasena":"%s"}
                                """.formatted("x".repeat(73))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("contrasena"))
                .andExpect(jsonPath("$.errores[0].mensaje").value("debe tener como máximo 72 caracteres"));
    }

    @Test
    void unFalloDeConversionNoExponeElValorNiNombresDeClases() throws Exception {
        String body = mvc.perform(get("/api/publico/prueba-errores").param("pagina", "<script>abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("pagina"))
                .andExpect(jsonPath("$.errores[0].mensaje").value(ManejadorErrores.TIPO_INCORRECTO))
                .andExpect(jsonPath("$.detail").value("Revisa los datos enviados. pagina: tiene un tipo incorrecto"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("script").doesNotContain("java.").doesNotContain("Integer");

        // Una regla de validación normal sigue mostrando su mensaje
        mvc.perform(get("/api/publico/prueba-errores").param("pagina", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].mensaje").value("debe ser mayor o igual que 1"));
    }

    @Test
    void jsonMalFormadoDevuelve400EnEspanol() throws Exception {
        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": "))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(ManejadorErrores.CUERPO_INVALIDO));
    }

    @Test
    void losDemasErroresSiguenEnProblemDetails() throws Exception {
        // ResponseStatusException (401 de credenciales) sigue pasando por el manejador
        mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"nadie-%s@barberia.test","contrasena":"Secreta123"}
                                """.formatted(System.nanoTime()))
                        .with(r -> {
                            r.setRemoteAddr("10.250.250." + (1 + Math.floorMod(System.nanoTime(), 250)));
                            return r;
                        }))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail", containsString("incorrectos")));
    }
}
