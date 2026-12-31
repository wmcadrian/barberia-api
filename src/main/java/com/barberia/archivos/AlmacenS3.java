package com.barberia.archivos;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.MetadataDirective;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * F1-10: cliente del bucket privado de Cloudflare R2, por su API compatible con S3.
 *
 * Ajustes que pide R2 (https://developers.cloudflare.com/r2/examples/aws/aws-sdk-java/ y /r2/api/s3/api/, revisadas en
 * diciembre de 2026): región {@code auto}, bucket en la ruta y sin {@code chunkedEncoding}. Los checksums que el SDK añade
 * por defecto desde la 2.30 se dejan solo para cuando la operación los exija: R2 no los admite todos.
 *
 * Los mensajes del SDK no salen de aquí: pueden llevar la clave del objeto o el nombre del bucket. Solo salen el
 * código HTTP y el código de error de S3.
 */
@Component
class AlmacenS3 implements AutoCloseable {

    record Objeto(long tamano, String etag) {
    }

    private static final Logger log = LoggerFactory.getLogger(AlmacenS3.class);
    private static final String HOST_R2 = "[0-9a-f]{32}(\\.[a-z]+)?\\.r2\\.cloudflarestorage\\.com";

    private final String bucket;
    /** Los dos son null si no está configurado. */
    private final S3Client cliente;
    private final S3Presigner firmador;

    AlmacenS3(@Value("${barberia.archivos.s3.endpoint:}") String endpoint,
              @Value("${barberia.archivos.s3.bucket:}") String bucket,
              @Value("${barberia.archivos.s3.access-key-id:}") String idClave,
              @Value("${barberia.archivos.s3.secret-access-key:}") String secreto,
              @Value("${barberia.archivos.s3.tiempo-maximo}") Duration tiempoMaximo, Environment entorno) {
        this.bucket = bucket.strip();
        if (tiempoMaximo.compareTo(Duration.ofMillis(100)) < 0 || tiempoMaximo.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalStateException("barberia.archivos.s3.tiempo-maximo (ARCHIVOS_S3_TIEMPO_MAXIMO) debe estar entre "
                    + "100ms y 30s");
        }
        if (Stream.of(endpoint, bucket, idClave, secreto).allMatch(String::isBlank)) {
            log.warn("Faltan las variables ARCHIVOS_S3_*: no se pueden subir ni ver imágenes.");
            this.cliente = null;
            this.firmador = null;
            return;
        }
        if (Stream.of(endpoint, bucket, idClave, secreto).anyMatch(String::isBlank)) {
            throw new IllegalStateException("La configuración de imágenes está a medias: hacen falta las cuatro variables "
                    + "ARCHIVOS_S3_ENDPOINT, ARCHIVOS_S3_BUCKET, ARCHIVOS_S3_ACCESS_KEY_ID y ARCHIVOS_S3_SECRET_ACCESS_KEY "
                    + "(o ninguna)");
        }
        if (!this.bucket.matches("[a-z0-9][a-z0-9-]{1,61}[a-z0-9]")) {
            throw new IllegalStateException("ARCHIVOS_S3_BUCKET no es un nombre de bucket válido");
        }
        if (!(idClave.strip() + secreto.strip()).chars().allMatch(c -> c > ' ' && c < 127)) {
            throw new IllegalStateException("ARCHIVOS_S3_ACCESS_KEY_ID o ARCHIVOS_S3_SECRET_ACCESS_KEY tiene caracteres "
                    + "no válidos");
        }
        URI destino = validarEndpoint(endpoint, entorno);
        var credenciales = StaticCredentialsProvider.create(AwsBasicCredentials.create(idClave.strip(), secreto.strip()));
        var ajustes = S3Configuration.builder().pathStyleAccessEnabled(true).chunkedEncodingEnabled(false).build();
        this.cliente = S3Client.builder()
                .endpointOverride(destino)
                .region(Region.of("auto"))
                .credentialsProvider(credenciales)
                .serviceConfiguration(ajustes)
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(tiempoMaximo).socketTimeout(tiempoMaximo))
                .overrideConfiguration(c -> c.apiCallTimeout(tiempoMaximo))
                .build();
        this.firmador = S3Presigner.builder()
                .endpointOverride(destino)
                .region(Region.of("auto"))
                .credentialsProvider(credenciales)
                .serviceConfiguration(ajustes)
                .build();
    }

    boolean configurado() {
        return cliente != null;
    }

    /** URL para un PUT con ese tipo y ese tamaño exactos: van en la firma. No llama al almacenamiento. */
    String firmarSubida(String clave, FormatoImagen formato, long tamano, Duration duracion) {
        return firmador.presignPutObject(p -> p.signatureDuration(duracion).putObjectRequest(o -> o
                .bucket(bucket).key(clave).contentType(formato.tipoContenido()).contentLength(tamano))).url().toString();
    }

    /**
     * URL para un GET. No llama al almacenamiento ni comprueba que el objeto exista. La respuesta lleva un nombre genérico
     * y, si es una captura, la orden de no guardarla: tiene datos del cliente y el equipo del local puede ser compartido.
     */
    String firmarLectura(TipoArchivo tipo, String clave, Duration duracion) {
        String nombre = tipo.nombreVisible() + clave.substring(clave.lastIndexOf('.'));
        String cache = tipo == TipoArchivo.CAPTURA_PAGO ? "private, no-store" : null;
        return firmador.presignGetObject(p -> p.signatureDuration(duracion).getObjectRequest(o -> o
                .bucket(bucket).key(clave).responseCacheControl(cache)
                .responseContentDisposition("inline; filename=\"" + nombre + "\""))).url().toString();
    }

    /** En segundo plano: ni retrasa ni impide el arranque. */
    @EventListener(ApplicationReadyEvent.class)
    void alArrancar() {
        if (configurado()) {
            Thread.ofVirtual().name("comprobar-bucket").start(this::comprobarBucket);
        }
    }

    /**
     * Avisa en el log si no se puede usar el bucket. Hace falta porque {@link #buscar} no distingue un bucket que no existe
     * de un archivo sin subir: S3 responde 404 a los dos. Se listan objetos y no se usa HeadBucket porque su respuesta no
     * lleva el código del error, y listar es un permiso del token de R2.
     */
    void comprobarBucket() {
        try {
            llamar(() -> cliente.listObjectsV2(o -> o.bucket(bucket).maxKeys(1)));
        } catch (ObjetoCambiadoException | AlmacenNoDisponibleException e) {
            log.error("No se puede usar el bucket de imágenes ({}): revisa las variables ARCHIVOS_S3_*",
                    e instanceof AlmacenNoDisponibleException ? e.getMessage() : "HTTP 404");
        }
    }

    Optional<Objeto> buscar(String clave) {
        try {
            HeadObjectResponse r = llamar(() -> cliente.headObject(o -> o.bucket(bucket).key(clave)));
            return Optional.of(new Objeto(r.contentLength(), r.eTag()));
        } catch (ObjetoCambiadoException e) {
            return Optional.empty();
        }
    }

    /** Los primeros bytes, solo si el objeto sigue siendo el de ese ETag. */
    byte[] leerInicio(String clave, String etag, int bytes) throws ObjetoCambiadoException {
        return llamar(() -> cliente.getObjectAsBytes(o -> o
                .bucket(bucket).key(clave).ifMatch(etag).range("bytes=0-" + (bytes - 1)))).asByteArray();
    }

    /** Copia dentro del bucket, solo si el origen sigue siendo el de ese ETag. El tipo es el comprobado. */
    void copiar(String origen, String etag, String destino, FormatoImagen formato) throws ObjetoCambiadoException {
        llamar(() -> cliente.copyObject(o -> o
                .sourceBucket(bucket).sourceKey(origen).copySourceIfMatch(etag)
                .destinationBucket(bucket).destinationKey(destino)
                .metadataDirective(MetadataDirective.REPLACE).contentType(formato.tipoContenido())));
    }

    /** Borrar algo que no existe no es un error. */
    void borrar(String clave) {
        try {
            llamar(() -> cliente.deleteObject(o -> o.bucket(bucket).key(clave)));
        } catch (ObjetoCambiadoException e) {
            // Ya no estaba.
        }
    }

    private static <T> T llamar(Supplier<T> operacion) throws ObjetoCambiadoException {
        try {
            return operacion.get();
        } catch (S3Exception e) {
            String codigo = codigo(e);
            if (e.statusCode() == 412 || (e.statusCode() == 404 && !"NoSuchBucket".equals(codigo))) {
                throw new ObjetoCambiadoException();
            }
            throw new AlmacenNoDisponibleException("HTTP " + e.statusCode() + " " + codigo);
        } catch (SdkException e) {
            throw new AlmacenNoDisponibleException(e.getClass().getSimpleName());
        }
    }

    private static String codigo(AwsServiceException e) {
        String codigo = e.awsErrorDetails() == null ? null : e.awsErrorDetails().errorCode();
        return codigo != null && codigo.matches("[A-Za-z]{1,60}") ? codigo : "";
    }

    /**
     * Solo la API de R2, por https: ahí van las imágenes de los clientes. O la propia máquina (un S3 simulado),
     * también por http. El perfil dev admite cualquier otro host con https.
     */
    private static URI validarEndpoint(String endpoint, Environment entorno) {
        try {
            URI uri = new URI(endpoint.strip().replaceAll("/+$", ""));
            String host = uri.getHost() == null ? "" : uri.getHost();
            boolean local = host.equals("localhost") || host.equals("127.0.0.1");
            boolean permitido = local || host.matches(HOST_R2) || (!host.isEmpty() && entorno.matchesProfiles("dev"));
            if (permitido && ("https".equals(uri.getScheme()) || ("http".equals(uri.getScheme()) && local))
                    && uri.getRawUserInfo() == null && uri.getRawPath().isEmpty()
                    && uri.getRawQuery() == null && uri.getRawFragment() == null) {
                return uri;
            }
        } catch (URISyntaxException e) {
            // Se informa abajo, sin el valor.
        }
        throw new IllegalStateException("ARCHIVOS_S3_ENDPOINT debe ser https://<ID_DE_CUENTA>.r2.cloudflarestorage.com, sin el "
                + "nombre del bucket al final (o un servidor simulado en localhost; otro host https, solo con el perfil dev)");
    }

    @Override
    public void close() {
        if (cliente != null) {
            cliente.close();
            firmador.close();
        }
    }
}
