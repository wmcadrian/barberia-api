package com.barberia.archivos;

import com.barberia.ServidorS3;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.PlatformTransactionManager;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/** Un S3 simulado para todas las pruebas, el cliente real contra él y un navegador de mentira. */
public final class AlmacenDePrueba {

    static final String BUCKET = "imagenes-prueba";
    static final String ID_CLAVE = "acceso-imagenes";
    static final String SECRETO = "secreto-imagenes-5521";

    private static AlmacenDePrueba instancia;

    private final HttpClient navegador = HttpClient.newHttpClient();
    private final String url;
    private final S3Client directo;
    final AlmacenS3 almacen;

    private AlmacenDePrueba() {
        ServidorS3 servidor = new ServidorS3(BUCKET, ID_CLAVE, SECRETO);
        servidor.start(); // Testcontainers lo elimina al terminar
        url = servidor.url();
        almacen = cliente(url, SECRETO);
        directo = S3Client.builder().endpointOverride(URI.create(url)).region(Region.of("auto")).forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(ID_CLAVE, SECRETO)))
                .build();
    }

    public static synchronized AlmacenDePrueba obtener() {
        if (instancia == null) {
            instancia = new AlmacenDePrueba();
        }
        return instancia;
    }

    static AlmacenS3 cliente(String url, String secreto) {
        return new AlmacenS3(url, BUCKET, ID_CLAVE, secreto, Duration.ofSeconds(10), new MockEnvironment());
    }

    String url() {
        return url;
    }

    AlmacenS3 conOtroSecreto() {
        return cliente(url, "no-es-el-secreto");
    }

    /** Un servicio de verdad contra el S3 simulado, para las pruebas de otros módulos. */
    public ArchivosService servicio(PlatformTransactionManager transacciones) {
        return new ArchivosService(almacen, null, transacciones, Clock.systemUTC());
    }

    /** Guarda un objeto sin pasar por una URL prefirmada. */
    public void poner(String clave, byte[] contenido) {
        directo.putObject(o -> o.bucket(BUCKET).key(clave).contentType("text/html"), RequestBody.fromBytes(contenido));
    }

    public boolean existe(String clave) {
        return almacen.buscar(clave).isPresent();
    }

    byte[] leer(String clave) {
        return directo.getObjectAsBytes(o -> o.bucket(BUCKET).key(clave)).asByteArray();
    }

    String tipoContenido(String clave) {
        return directo.headObject(o -> o.bucket(BUCKET).key(clave)).contentType();
    }


    int subir(String url, String tipoContenido, byte[] cuerpo) throws IOException, InterruptedException {
        return navegador.send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type", tipoContenido)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(cuerpo)).build(), HttpResponse.BodyHandlers.discarding())
                .statusCode();
    }

    HttpResponse<byte[]> ver(String url) throws IOException, InterruptedException {
        return navegador.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    static byte[] imagen(FormatoImagen formato, int tamano) {
        return conInicio(switch (formato) {
            case JPEG -> "\u00FF\u00D8\u00FF\u00E0";
            case PNG -> "\u0089PNG\r\n\u001A\n";
            case WEBP -> "RIFF\0\0\0\0WEBP";
        }, tamano);
    }

    static byte[] conInicio(String inicio, int tamano) {
        return Arrays.copyOf(inicio.getBytes(StandardCharsets.ISO_8859_1), tamano);
    }
}
