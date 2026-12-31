package com.barberia.correos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

/** F1-09: lo que se comprueba al arrancar, y el cifrado de los pendientes. */
class ConfiguracionCorreosTest {

    private static final String CLAVE = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVoxMjM0NTY=";
    private static final UUID ID = UUID.randomUUID();
    private static final String PARA = "ana@barberia.test";

    private final MockEnvironment prod = new MockEnvironment();
    private final MockEnvironment dev = new MockEnvironment();

    ConfiguracionCorreosTest() {
        dev.setActiveProfiles("dev");
    }

    @Test
    void laClaveDeCifradoEsObligatoriaYDe32Bytes() {
        assertThatThrownBy(() -> new CifradorCorreos("", prod)).hasMessageContaining("Falta CORREOS_CLAVE_CIFRADO");
        for (String mala : new String[] {"no es base64!", "YWJj", CLAVE.substring(4)}) {
            assertThatThrownBy(() -> new CifradorCorreos(mala, prod)).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("32 bytes").hasMessageNotContaining(mala).hasNoCause();
        }
        new CifradorCorreos(CLAVE, prod);
    }

    @Test
    void laClaveDeDesarrolloSoloSirveEnDev() {
        new CifradorCorreos(CifradorCorreos.CLAVE_DESARROLLO, dev);
        assertThatThrownBy(() -> new CifradorCorreos(CifradorCorreos.CLAVE_DESARROLLO, prod))
                .hasMessageContaining("solo se permite con el perfil dev");
    }

    @Test
    void elCifradoEsDistintoCadaVezYEstaLigadoASuFila() throws Exception {
        CifradorCorreos cifrador = new CifradorCorreos(CLAVE, prod);
        byte[] claro = "contenido".getBytes(StandardCharsets.UTF_8);
        byte[] uno = cifrador.cifrar(claro, ID, TipoCorreo.RECUPERAR_CONTRASENA, PARA);

        assertThat(cifrador.cifrar(claro, ID, TipoCorreo.RECUPERAR_CONTRASENA, PARA)).isNotEqualTo(uno);
        assertThat(cifrador.descifrar(uno, ID, TipoCorreo.RECUPERAR_CONTRASENA, PARA)).isEqualTo(claro);
        assertThatThrownBy(() -> cifrador.descifrar(uno, UUID.randomUUID(), TipoCorreo.RECUPERAR_CONTRASENA, PARA))
                .isInstanceOf(GeneralSecurityException.class);
        assertThatThrownBy(() -> cifrador.descifrar(uno, ID, TipoCorreo.RECUPERAR_CONTRASENA, "otro@barberia.test"))
                .isInstanceOf(GeneralSecurityException.class);
        uno[uno.length - 1] ^= 1;
        assertThatThrownBy(() -> cifrador.descifrar(uno, ID, TipoCorreo.RECUPERAR_CONTRASENA, PARA))
                .isInstanceOf(GeneralSecurityException.class);
        assertThatThrownBy(() -> cifrador.descifrar(new byte[3], ID, TipoCorreo.RECUPERAR_CONTRASENA, PARA))
                .isInstanceOf(GeneralSecurityException.class);
    }

    @Test
    void verElContenidoEnElLogSoloSePermiteEnDev() {
        assertThatThrownBy(() -> new ColaCorreos(null, null, null, null, true, prod, Clock.systemUTC()))
                .hasMessageContaining("CORREOS_LOG_CONTENIDO");
        new ColaCorreos(null, null, null, null, true, dev, Clock.systemUTC());
    }

    @Test
    void sinApiKeyArrancaAunqueFalteElRemitente() {
        assertThat(cliente("", "https://api.brevo.com/v3", "").configurado()).isFalse();
        assertThat(cliente("clave", "https://api.brevo.com/v3/", "citas@barberia.pe").configurado()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "sin-arroba", "a@b", "Ana <ana@barberia.pe>", "a@b.pe\nx"})
    void conApiKeyExigeUnRemitenteValido(String remitente) {
        assertThatThrownBy(() -> cliente("clave", "https://api.brevo.com/v3", remitente))
                .hasMessageContaining("CORREOS_REMITENTE");
    }

    @Test
    void unaApiKeyConCaracteresNoValidosNoSeMuestra() {
        assertThatThrownBy(() -> cliente("cla\nve", "https://api.brevo.com/v3", "citas@barberia.pe"))
                .hasMessageContaining("BREVO_API_KEY").hasMessageNotContaining("cla\nve");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "http://api.brevo.com/v3", "http://localhost.malo.pe", "ftp://localhost", "https://u:c@api.brevo.com",
        "https://api.brevo.com.malo.pe/v3", "https://otro.pe/v3",
        "https://api.brevo.com/v3?x=1", "api.brevo.com"})
    void fueraDeDevLaUrlSoloPuedeSerLaDeBrevoPorHttps(String url) {
        assertThatThrownBy(() -> cliente("", url, "")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BREVO_URL");
    }

    @Test
    void enDevSeAdmiteOtroHostPeroConHttps() {
        cliente("", "https://brevo-simulado.test/v3", "", dev);
        cliente("", "http://localhost:9000/v3", "", prod);
        assertThatThrownBy(() -> cliente("", "http://brevo-simulado.test/v3", "", dev)).hasMessageContaining("BREVO_URL");
    }

    private static ClienteBrevo cliente(String apiKey, String url, String remitente) {
        return cliente(apiKey, url, remitente, new MockEnvironment());
    }

    private static ClienteBrevo cliente(String apiKey, String url, String remitente, MockEnvironment entorno) {
        return new ClienteBrevo(apiKey, url, remitente, "Barbería", Duration.ofSeconds(5), JsonMapper.builder().build(),
                entorno, Clock.systemUTC());
    }
}
