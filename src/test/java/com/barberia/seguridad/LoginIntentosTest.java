package com.barberia.seguridad;

import static com.barberia.seguridad.AutenticacionTest.ipNueva;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.TestcontainersConfiguration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * F1-03: límite de intentos de login en 15 minutos: 5 fallos por correo+IP, 20 por correo
 * y 50 por IP; y límite de 10 registros por IP por hora.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LoginIntentosTest {

    private static final String CONTRASENA = "Secreta123";

    @Autowired
    MockMvc mvc;

    @Test
    void cincoFallosDeLaMismaParejaCorreoIpBloqueanAunqueLaContrasenaSeaCorrecta() throws Exception {
        String email = correoNuevo();
        registrar(email);
        RequestPostProcessor ip = ipNueva();
        for (int i = 0; i < 5; i++) {
            intentar(email, "incorrecta", ip).andExpect(status().isUnauthorized());
        }

        intentar(email, CONTRASENA, ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.detail").value(DemasiadosIntentosException.MENSAJE_LOGIN))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        // El mismo correo desde otra IP sí entra
        intentar(email, CONTRASENA, ipNueva()).andExpect(status().isOk());
    }

    @Test
    void veinteFallosDelMismoCorreoDesdeIpsDistintasBloqueanElCorreo() throws Exception {
        String email = correoNuevo();
        registrar(email);
        for (int i = 0; i < 20; i++) {
            intentar(email, "incorrecta", ipNueva()).andExpect(status().isUnauthorized());
        }
        intentar(email, CONTRASENA, ipNueva())
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value(DemasiadosIntentosException.MENSAJE_LOGIN));
    }

    @Test
    void cincuentaFallosDesdeLaMismaIpBloqueanLaIp() throws Exception {
        RequestPostProcessor ip = ipNueva();
        for (int i = 0; i < 50; i++) {
            intentar(correoNuevo(), "incorrecta", ip).andExpect(status().isUnauthorized());
        }
        String email = correoNuevo();
        registrar(email);
        intentar(email, CONTRASENA, ip).andExpect(status().isTooManyRequests());
        intentar(email, CONTRASENA, ipNueva()).andExpect(status().isOk());
    }

    @Test
    void elMensajeDeBloqueoEsElMismoSiElCorreoNoExiste() throws Exception {
        String inexistente = correoNuevo();
        RequestPostProcessor ip = ipNueva();
        for (int i = 0; i < 5; i++) {
            intentar(inexistente, "incorrecta", ip).andExpect(status().isUnauthorized());
        }
        intentar(inexistente, "incorrecta", ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value(DemasiadosIntentosException.MENSAJE_LOGIN));
    }

    @Test
    void unLoginCorrectoReiniciaElContador() throws Exception {
        String email = correoNuevo();
        registrar(email);
        RequestPostProcessor ip = ipNueva();
        for (int i = 0; i < 4; i++) {
            intentar(email, "incorrecta", ip).andExpect(status().isUnauthorized());
        }
        intentar(email, CONTRASENA, ip).andExpect(status().isOk());
        for (int i = 0; i < 4; i++) {
            intentar(email, "incorrecta", ip).andExpect(status().isUnauthorized());
        }
        // 8 fallos en total, pero solo 4 desde el último login correcto
        intentar(email, CONTRASENA, ip).andExpect(status().isOk());
    }

    @Test
    void elCorreoSeCuentaSinImportarMayusculas() throws Exception {
        String email = correoNuevo();
        RequestPostProcessor ip = ipNueva();
        for (int i = 0; i < 5; i++) {
            intentar(i % 2 == 0 ? email : email.toUpperCase(), "incorrecta", ip)
                    .andExpect(status().isUnauthorized());
        }
        intentar(email, "incorrecta", ip).andExpect(status().isTooManyRequests());
    }

    @Test
    void peticionesSimultaneasNoPruebanMasContrasenasDeLasPermitidas() throws Exception {
        String email = correoNuevo();
        registrar(email);
        RequestPostProcessor ip = ipNueva();
        int hilos = 20;
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        try {
            List<Future<Integer>> resultados = new ArrayList<>();
            for (int i = 0; i < hilos; i++) {
                Callable<Integer> tarea = () -> {
                    salida.await();
                    return intentar(email, "incorrecta", ip).andReturn().getResponse().getStatus();
                };
                resultados.add(pool.submit(tarea));
            }
            salida.countDown();
            List<Integer> codigos = new ArrayList<>();
            for (Future<Integer> r : resultados) {
                codigos.add(r.get());
            }
            Map<Integer, Long> porCodigo = codigos.stream()
                    .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
            assertThat(porCodigo).containsEntry(401, 5L).containsEntry(429, 15L).hasSize(2);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void diezRegistrosDesdeLaMismaIpBloqueanElSiguiente() throws Exception {
        RequestPostProcessor ip = ipNueva();
        for (int i = 0; i < 10; i++) {
            registro(correoNuevo(), ip).andExpect(status().isCreated());
        }
        registro(correoNuevo(), ip)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.detail").value(DemasiadosIntentosException.MENSAJE_REGISTRO))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        registro(correoNuevo(), ipNueva()).andExpect(status().isCreated());
    }

    // --- ayudas ---

    private ResultActions intentar(String email, String contrasena, RequestPostProcessor ip) throws Exception {
        return mvc.perform(post("/api/publico/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","contrasena":"%s"}
                        """.formatted(email, contrasena))
                .with(ip));
    }

    private ResultActions registro(String email, RequestPostProcessor ip) throws Exception {
        return mvc.perform(post("/api/publico/auth/registro")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"nombre":"Cliente de prueba","email":"%s","telefono":"987654321","contrasena":"%s",
                         "aceptaPrivacidad":true,"aceptaMarketing":false}
                        """.formatted(email, CONTRASENA))
                .with(ip));
    }

    private void registrar(String email) throws Exception {
        registro(email, ipNueva()).andExpect(status().isCreated());
    }

    private static String correoNuevo() {
        return "intentos-" + UUID.randomUUID() + "@barberia.test";
    }
}
