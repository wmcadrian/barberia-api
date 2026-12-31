package com.barberia.correos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** F1-09: plantilla base con la marca. */
class PlantillaCorreoTest {

    private static final String MALICIOSO = "<script>alert('x')</script> & \"Ana\" {{contact.EMAIL}} {% if x %}";

    private final PlantillaCorreo plantilla = new PlantillaCorreo("Barbería");

    @Test
    void llevaLaMarcaElPieYElDisenoDelPrototipo() {
        ContenidoCorreo contenido = ContenidoCorreo.titulado("Título").parrafo("Uno\nDos").nota("Nota");
        MensajeCorreo m = componer("Asunto", contenido);

        assertThat(m.html()).contains(">BARBERÍA</td>", "Barbería<br>" + PlantillaCorreo.AVISO_PIE, "Uno<br>Dos",
                "#e9e4d8", "#121212", "#c9a24a", "#f5f1e8", "#6b655a", "'Playfair Display'", "lang=\"es\"");
        // Sin recursos externos ni estilos que los clientes de correo quitan
        assertThat(m.html()).doesNotContain("<img", "<link", "<style", "<script", "url(", "http");
        assertThat(m.texto()).isNull();
        assertThat(m.html()).contains("<h1 style=").contains("font-size:26px").doesNotContain("<h3");
        assertThat(plantilla.texto(contenido)).isEqualTo("""
                BARBERÍA

                Título

                Uno
                Dos

                Nota

                --
                Barbería
                Los enlaces de este correo son personales: no los reenvíes.
                """);
    }

    @Test
    void elNombreDeLaMarcaSeCambiaPorConfiguracion() {
        MensajeCorreo m = new PlantillaCorreo("Ñandú & Co").componer("A", ContenidoCorreo.titulado("T"), false);

        assertThat(m.html()).contains("ÑANDÚ &amp; CO").doesNotContain("Barbería");
        assertThat(new PlantillaCorreo("Ñandú & Co").texto(ContenidoCorreo.titulado("T"))).startsWith("ÑANDÚ & CO\n");
        assertThatThrownBy(() -> new PlantillaCorreo("  ")).hasMessageContaining("MARCA_NOMBRE");
        assertThatThrownBy(() -> new PlantillaCorreo("a\nb")).hasMessageContaining("MARCA_NOMBRE");
    }

    @Test
    void escapaTodosLosDatosVariables() {
        ContenidoCorreo contenido = ContenidoCorreo.titulado(MALICIOSO).parrafo(MALICIOSO)
                .boton(MALICIOSO, "https://app.test/a?x=1&y='2'#token=abc").nota(MALICIOSO);
        MensajeCorreo m = componer("Hola " + MALICIOSO, contenido);

        assertThat(m.html()).doesNotContain("<script", "{{", "{%", "alert('x')", "\"Ana\"")
                .contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; &quot;Ana&quot; &#123;&#123;contact.EMAIL")
                .contains("href=\"https://app.test/a?x=1&amp;y=&#39;2&#39;#token=abc\"");
        // Tampoco en el texto ni en el asunto quedan variables que Brevo pueda sustituir
        assertThat(plantilla.texto(contenido)).doesNotContain("{{", "{%").contains("https://app.test/a?x=1&y='2'#token=abc\n");
        assertThat(m.asunto()).doesNotContain("{{", "{%");
    }

    @Test
    void elEnlaceVaEnElBotonYCompletoALaVista() {
        String url = "https://app.test/restablecer#token=AbC_-123";
        String html = componer("A", ContenidoCorreo.titulado("T").boton("Abrir", url)).html();

        assertThat(html).contains("href=\"" + url + "\"").contains(">" + url + "</p>").contains(">Abrir</a>");
    }

    @Test
    void elAsuntoNoPuedeInyectarCabeceras() {
        CorreoSaliente c = new CorreoSaliente(TipoCorreo.RECUPERAR_CONTRASENA, "ana@barberia.test",
                "Hola\r\nBcc: otro@barberia.test\u2028fin", ContenidoCorreo.titulado("T"));

        assertThat(c.asunto()).isEqualTo("Hola Bcc: otro@barberia.test fin");
    }

    @Test
    void rechazaDestinatariosNoValidosSinMostrarlos() {
        for (String malo : new String[] {"", "a@b.pe\r\nBcc: x@y.pe", "a".repeat(255)}) {
            assertThatThrownBy(() -> new CorreoSaliente(TipoCorreo.RECUPERAR_CONTRASENA, malo, "A", ContenidoCorreo.titulado("T")))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Destinatario de correo no válido");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "/ruta", "https://a.test/con espacio", "https://a.test/\"x", "data:text/html,x"})
    void rechazaEnlacesQueNoSonWeb(String url) {
        assertThatThrownBy(() -> ContenidoCorreo.titulado("T").boton("Abrir", url))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining(url);
    }

    @Test
    void losObjetosNoMuestranSuContenidoAlImprimirse() {
        ContenidoCorreo contenido = ContenidoCorreo.titulado("secreto").parrafo("secreto").nota("secreto")
                .boton("secreto", "https://a.pe/#token=secreto");
        CorreoSaliente correo = new CorreoSaliente(TipoCorreo.RECUPERAR_CONTRASENA, "secreto@a.pe", "secreto", contenido);

        assertThat(contenido + " " + correo + " " + componer("secreto", contenido) + " " + contenido.bloques()).doesNotContain("secreto");
    }

    @Test
    void enSoloTextoNoHayHtmlYElEnlaceVaSoloEnSuLinea() {
        MensajeCorreo m = plantilla.componer("A", ContenidoCorreo.titulado("T").parrafo("Abre este enlace:")
                .boton("Abrir", "https://app.test/#token=abc"), true);

        assertThat(m.html()).isNull();
        assertThat(m.texto()).contains("Abre este enlace:\n\nhttps://app.test/#token=abc\n\n").doesNotContain("Abrir");
    }

    private MensajeCorreo componer(String asunto, ContenidoCorreo contenido) {
        return plantilla.componer(asunto, contenido, false);
    }

    @Test
    void elCorreoDeLaContrasenaVaEnSoloTexto() {
        assertThat(TipoCorreo.RECUPERAR_CONTRASENA.soloTexto()).isTrue();
    }
}
