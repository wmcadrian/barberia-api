package com.barberia.archivos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;

/** F1-10: lo que se comprueba al arrancar, las URLs firmadas y cómo se reconoce cada formato. */
@ExtendWith(OutputCaptureExtension.class)
class ConfiguracionArchivosTest {

    private static final String R2 = "https://0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com";
    private static final String SECRETO = "secreto-de-prueba-123";
    private static final Duration TIEMPO = Duration.ofSeconds(5);

    private final MockEnvironment prod = new MockEnvironment();

    @Test
    void sinNingunaVariableArrancaSinConfigurar() {
        assertThat(almacen("", "", "", "").configurado()).isFalse();
        assertThat(almacen(R2 + "/", "imagenes", "id", SECRETO).configurado()).isTrue();
    }

    @Test
    void conLaConfiguracionAMediasNoArranca() {
        for (int falta : IntStream.range(0, 4).toArray()) {
            String[] v = {R2, "imagenes", "id", SECRETO};
            v[falta] = " ";
            assertThatThrownBy(() -> almacen(v[0], v[1], v[2], v[3])).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("a medias").hasMessageNotContaining(SECRETO);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com",
        "https://0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com/imagenes",
        "https://0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com.malo.pe", "https://otro.pe",
        "http://localhost.malo.pe", "ftp://localhost", "https://u:c@localhost", "https://localhost?x=1", "no es una url"})
    void fueraDeDevElEndpointSoloPuedeSerElDeR2PorHttps(String endpoint) {
        assertThatThrownBy(() -> almacen(endpoint, "imagenes", "id", SECRETO)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ARCHIVOS_S3_ENDPOINT").hasNoCause();
    }

    @Test
    void enDevSeAdmiteOtroHostPeroConHttps() {
        prod.setActiveProfiles("dev");
        almacen("https://s3.prueba.test", "imagenes", "id", SECRETO);
        assertThatThrownBy(() -> almacen("http://s3.prueba.test", "imagenes", "id", SECRETO))
                .hasMessageContaining("ARCHIVOS_S3_ENDPOINT");
    }

    @Test
    void rechazaUnBucketUnaClaveOUnTiempoNoValidosSinMostrarElSecreto() {
        assertThatThrownBy(() -> almacen(R2, "Mis Imágenes", "id", SECRETO)).hasMessageContaining("ARCHIVOS_S3_BUCKET");
        assertThatThrownBy(() -> almacen(R2, "imagenes", "id", "sec\nreto")).hasMessageContaining("ARCHIVOS_S3_SECRET")
                .hasMessageNotContaining("sec\nreto");
        assertThatThrownBy(() -> new AlmacenS3(R2, "imagenes", "id", SECRETO, Duration.ofMinutes(1), prod))
                .hasMessageContaining("ARCHIVOS_S3_TIEMPO_MAXIMO");
    }

    /** R2 no admite todos los checksums que el SDK añade por defecto, y el navegador no los mandaría. */
    @Test
    void laUrlDeSubidaFirmaTipoYTamanoYNoLlevaChecksums() {
        String url = almacen(R2, "imagenes", "id", SECRETO)
                .firmarSubida("temporal/fotos/x", FormatoImagen.PNG, 100, Duration.ofMinutes(5));

        assertThat(url).startsWith(R2 + "/imagenes/temporal/fotos/x?").contains("X-Amz-Expires=300")
                .contains("X-Amz-SignedHeaders=content-length%3Bcontent-type%3Bhost").contains("%2Fauto%2Fs3%2F")
                .doesNotContainIgnoringCase("checksum").doesNotContain(SECRETO);
    }

    @ParameterizedTest
    @EnumSource(FormatoImagen.class)
    void reconoceCadaFormatoPorSusPrimerosBytes(FormatoImagen formato) {
        assertThat(FormatoImagen.detectar(AlmacenDePrueba.imagen(formato, FormatoImagen.BYTES_FIRMA))).contains(formato);
        assertThat(FormatoImagen.declarado(" " + formato.tipoContenido().toUpperCase())).contains(formato);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "GIF89a......", "<html><script>", "%PDF-1.7....", "RIFF\0\0\0\0WAVE", "\0\0\0\30ftypheic"})
    void loDemasNoEsUnaImagenAdmitida(String inicio) {
        byte[] bytes = AlmacenDePrueba.conInicio(inicio, inicio.length());
        assertThat(FormatoImagen.detectar(bytes)).isEmpty();
        assertThat(FormatoImagen.pareceHeic(bytes)).isEqualTo(inicio.endsWith("heic"));
    }

    @Test
    void siElBucketNoExisteLoAvisaAlArrancar(CapturedOutput salida) {
        AlmacenDePrueba s3 = AlmacenDePrueba.obtener();
        s3.almacen.comprobarBucket();
        assertThat(salida).doesNotContain("bucket de imágenes");

        almacen(s3.url(), "no-existe", AlmacenDePrueba.ID_CLAVE, AlmacenDePrueba.SECRETO).comprobarBucket();

        assertThat(salida).contains("No se puede usar el bucket de imágenes (HTTP 404 NoSuchBucket)");
    }

    /** Un almacenamiento que acepta la conexión y no contesta. */
    @Test
    void comprobarElBucketNoRetrasaElArranque(CapturedOutput salida) throws Exception {
        almacen("", "", "", "").alArrancar();
        try (ServerSocket mudo = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            AlmacenS3 lento = new AlmacenS3("http://127.0.0.1:" + mudo.getLocalPort(), "imagenes", "id", SECRETO,
                    Duration.ofSeconds(2), prod);
            long inicio = System.nanoTime();

            lento.alArrancar();

            assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(1));
            assertThat(salida).doesNotContain("bucket de imágenes");
            await().atMost(Duration.ofSeconds(20)).untilAsserted(
                    () -> assertThat(salida).contains("No se puede usar el bucket de imágenes"));
        }
    }

    private AlmacenS3 almacen(String endpoint, String bucket, String idClave, String secreto) {
        return new AlmacenS3(endpoint, bucket, idClave, secreto, TIEMPO, prod);
    }
}
