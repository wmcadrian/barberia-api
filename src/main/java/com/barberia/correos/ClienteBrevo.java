package com.barberia.correos;

import com.barberia.correos.ResultadoEnvio.Clase;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F1-09: envía un correo con la API de Brevo ({@code POST /v3/smtp/email}, cabecera {@code api-key}).
 * Contrato: https://developers.brevo.com/reference/send-transac-email (revisado en diciembre de 2026).
 *
 * Cada correo lleva su id como {@code idempotencyKey}: durante 30 minutos Brevo rechaza una repetición con
 * {@code duplicate_parameter} en vez de mandarla otra vez. Esa respuesta cuenta como enviado, porque dice que un intento
 * anterior llegó; si Brevo hubiera registrado la clave y fallado después, el correo podría no haber salido.
 *
 * Los códigos de error salen de dos sitios de esa documentación: los habituales, de la tabla "Error codes" de "Key concepts"
 * (docs/how-it-works); los demás (los que llevan espacios, api-key not found, bad_request, not_acceptable y
 * unprocessable_entity), de los valores permitidos de {@code code} en el error 400 de la referencia del endpoint, que los
 * enumera sin explicarlos: qué significan aquí se deduce de su nombre.
 *
 * De las respuestas solo se usa el código HTTP y el {@code code} del cuerpo, si es uno conocido. El mensaje de Brevo y
 * el de las excepciones no salen de aquí: pueden llevar el destinatario.
 */
@Component
class ClienteBrevo {

    private static final Logger log = LoggerFactory.getLogger(ClienteBrevo.class);

    private static final int MAXIMO_RESPUESTA = 16 * 1024;
    private static final Duration ESPERA_MAXIMA = Duration.ofHours(24);
    private static final Set<String> CODIGOS_DUPLICADO = Set.of("duplicate_parameter", "Request already processed");
    /** Códigos de Brevo que hablan de la cuenta o del remitente, aunque lleguen con un 400. Algunos llevan espacios. */
    private static final Set<String> CODIGOS_CUENTA = Set.of("unauthorized", "permission_denied", "not_enough_credits",
            "account_under_validation", "Insufficient credits", "Authentication failed", "api-key not found",
            "DMARC policy requires domain authentication", "DNS records not properly configured");
    /** Los demás que se registran tal cual. Cualquier otro se omite. */
    private static final Set<String> CODIGOS_CONOCIDOS = Set.of("invalid_parameter", "missing_parameter", "out_of_range",
            "document_not_found", "method_not_allowed", "not_acceptable", "bad_request", "unprocessable_entity",
            "duplicate_request");

    private final String apiKey;
    private final URI destino;
    private final Map<String, String> remitente;
    private final Duration tiempoMaximo;
    private final JsonMapper json;
    private final Clock reloj;
    private final HttpClient http;

    @Autowired
    ClienteBrevo(@Value("${barberia.correos.brevo.api-key:}") String apiKey,
                 @Value("${barberia.correos.brevo.url}") String url,
                 @Value("${barberia.correos.remitente.correo:}") String correoRemitente,
                 @Value("${barberia.correos.remitente.nombre}") String nombreRemitente,
                 @Value("${barberia.correos.brevo.tiempo-maximo}") Duration tiempoMaximo, JsonMapper json,
                 Environment entorno) {
        this(apiKey, url, correoRemitente, nombreRemitente, tiempoMaximo, json, entorno, Clock.systemUTC());
    }

    ClienteBrevo(String apiKey, String url, String correoRemitente, String nombreRemitente, Duration tiempoMaximo,
                 JsonMapper json, Environment entorno, Clock reloj) {
        this.apiKey = apiKey.strip();
        this.destino = URI.create(validarUrl(url, entorno) + "/smtp/email");
        this.tiempoMaximo = tiempoMaximo;
        this.json = json;
        this.reloj = reloj;
        if (tiempoMaximo.compareTo(Duration.ofMillis(100)) < 0 || tiempoMaximo.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalStateException("barberia.correos.brevo.tiempo-maximo (BREVO_TIEMPO_MAXIMO) debe estar entre "
                    + "100ms y 30s");
        }
        if (configurado()) {
            validarCuenta(correoRemitente, nombreRemitente);
        } else {
            log.warn("Falta BREVO_API_KEY: los correos NO se envían. Quedan pendientes en email_enviado y, al vencer, "
                    + "pasan a FALLIDO.");
        }
        this.remitente = Map.of("email", correoRemitente.strip(), "name", nombreRemitente.strip());
        this.http = HttpClient.newBuilder()
                .connectTimeout(tiempoMaximo)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** Sin API key la aplicación funciona, pero no envía correos. */
    boolean configurado() {
        return !apiKey.isEmpty();
    }

    /**
     * Hace un intento de envío. No lanza excepciones por fallos de Brevo o de la red.
     *
     * @throws InterruptedException si la aplicación se está cerrando: no se sabe si el correo salió
     */
    ResultadoEnvio enviar(UUID id, String destinatario, MensajeCorreo mensaje) throws InterruptedException {
        Map<String, Object> correo = new HashMap<>(Map.of(
                "sender", remitente,
                "to", List.of(Map.of("email", destinatario)),
                "subject", mensaje.asunto(),
                "headers", Map.of("idempotencyKey", id.toString())));
        // Brevo admite un solo tipo de cuerpo por petición.
        if (mensaje.html() != null) {
            correo.put("htmlContent", mensaje.html());
        } else {
            correo.put("textContent", mensaje.texto());
        }
        HttpRequest peticion = HttpRequest.newBuilder(destino)
                .header("api-key", apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(correo)))
                .build();
        ByteArrayOutputStream cuerpo = new ByteArrayOutputStream();
        CompletableFuture<HttpResponse<Void>> envio = http.sendAsync(peticion,
                HttpResponse.BodyHandlers.ofByteArrayConsumer(trozo -> trozo.ifPresent(b -> acumular(cuerpo, b))));
        try {
            // El límite es para todo, también para leer el cuerpo.
            HttpResponse<Void> respuesta = envio.get(tiempoMaximo.toMillis(), TimeUnit.MILLISECONDS);
            return clasificar(respuesta.statusCode(), codigoBrevo(cuerpo.toByteArray()), respuesta.headers());
        } catch (TimeoutException e) {
            return ResultadoEnvio.de(Clase.TEMPORAL, "Tiempo de espera agotado");
        } catch (ExecutionException e) {
            return ResultadoEnvio.de(Clase.TEMPORAL, "Fallo de red (" + e.getCause().getClass().getSimpleName() + ")");
        } finally {
            envio.cancel(true);
        }
    }

    private ResultadoEnvio clasificar(int http, String codigo, HttpHeaders cabeceras) {
        String motivo = "HTTP " + http + (codigo == null ? "" : " " + codigo);
        if (http >= 200 && http < 300) {
            return ResultadoEnvio.de(Clase.ENVIADO, null);
        }
        if (http >= 400 && http < 500 && codigo != null && CODIGOS_DUPLICADO.contains(codigo)) {
            return ResultadoEnvio.de(Clase.DUPLICADO, motivo);
        }
        if (http == 429) {
            return new ResultadoEnvio(Clase.LIMITE, motivo, esperaPedida(cabeceras).orElse(null));
        }
        // duplicate_request: "petición idéntica demasiado seguida". Se repite más tarde con la misma clave.
        if (http >= 500 || http == 408 || http == 425 || "duplicate_request".equals(codigo)) {
            return ResultadoEnvio.de(Clase.TEMPORAL, motivo);
        }
        boolean cuenta = http < 400 || http == 401 || http == 402 || http == 403 || http == 404 || http == 405
                || http == 407 || (codigo != null && CODIGOS_CUENTA.contains(codigo));
        return ResultadoEnvio.de(cuenta ? Clase.CUENTA : Clase.RECHAZADO, motivo);
    }

    /** Retry-After (segundos o fecha) o, si falta, la cabecera propia de Brevo, en segundos. */
    private Optional<Duration> esperaPedida(HttpHeaders cabeceras) {
        return cabeceras.firstValue("Retry-After").flatMap(this::leerEspera)
                .or(() -> cabeceras.firstValue("x-sib-ratelimit-reset").flatMap(this::leerEspera))
                .map(d -> d.isNegative() ? Duration.ZERO : d)
                .map(d -> d.compareTo(ESPERA_MAXIMA) > 0 ? ESPERA_MAXIMA : d);
    }

    private Optional<Duration> leerEspera(String valor) {
        String limpio = valor.strip();
        if (limpio.matches("\\d{1,9}")) {
            return Optional.of(Duration.ofSeconds(Long.parseLong(limpio)));
        }
        try {
            Instant fecha = ZonedDateTime.parse(limpio, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return Optional.of(Duration.between(reloj.instant(), fecha));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    private String codigoBrevo(byte[] cuerpo) {
        try {
            JsonNode raiz = json.readTree(cuerpo);
            String codigo = raiz == null ? "" : raiz.path("code").asString("");
            return CODIGOS_CONOCIDOS.contains(codigo) || CODIGOS_CUENTA.contains(codigo)
                    || CODIGOS_DUPLICADO.contains(codigo) ? codigo : null;
        } catch (JacksonException e) {
            return null;
        }
    }

    private static void acumular(ByteArrayOutputStream cuerpo, byte[] trozo) {
        int cabe = Math.min(trozo.length, MAXIMO_RESPUESTA - cuerpo.size());
        if (cabe > 0) {
            cuerpo.write(trozo, 0, cabe);
        }
    }

    private void validarCuenta(String correoRemitente, String nombreRemitente) {
        if (!apiKey.chars().allMatch(c -> c > ' ' && c < 127)) {
            throw new IllegalStateException("BREVO_API_KEY (barberia.correos.brevo.api-key) tiene caracteres no válidos");
        }
        if (!correoRemitente.strip().matches("[^\\s@<>,;\"]+@[^\\s@<>,;\"]+\\.[^\\s@<>,;\"]+")) {
            throw new IllegalStateException("Con BREVO_API_KEY hace falta CORREOS_REMITENTE (barberia.correos.remitente.correo): "
                    + "el correo del remitente verificado en Brevo");
        }
        String nombre = nombreRemitente.strip();
        if (nombre.isEmpty() || nombre.length() > 70 || nombre.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalStateException("CORREOS_REMITENTE_NOMBRE (barberia.correos.remitente.nombre) debe tener entre 1 y "
                    + "70 caracteres, en una sola línea");
        }
    }

    /**
     * Solo la API de Brevo, por https: ahí van la clave y los correos. O la propia máquina (un Brevo simulado), también
     * por http. El perfil dev admite cualquier otro host con https.
     */
    private static String validarUrl(String url, Environment entorno) {
        String limpia = url.strip().replaceAll("/+$", "");
        try {
            URI uri = new URI(limpia);
            boolean local = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost());
            boolean permitido = local || "api.brevo.com".equals(uri.getHost())
                    || (uri.getHost() != null && entorno.matchesProfiles("dev"));
            if (permitido && ("https".equals(uri.getScheme()) || ("http".equals(uri.getScheme()) && local))
                    && uri.getRawUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null) {
                return limpia;
            }
        } catch (URISyntaxException e) {
            // Se informa abajo, sin el valor.
        }
        throw new IllegalStateException("BREVO_URL (barberia.correos.brevo.url) debe ser https://api.brevo.com/v3 (o un "
                + "servidor simulado en localhost; otro host https, solo con el perfil dev)");
    }
}
