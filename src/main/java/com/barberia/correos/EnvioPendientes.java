package com.barberia.correos;

import com.barberia.ZonaNegocio;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * F1-09: manda por Brevo los correos pendientes, uno a uno y con reintentos.
 *
 * Cada correo pasa por dos transacciones cortas, con la llamada HTTP entre ellas (nunca dentro): en la primera se toma
 * (cuenta el intento y queda reservado {@link #RESERVA}, con {@code SKIP LOCKED} para que dos trabajadores no
 * tomen el mismo); en la segunda se anota el resultado. Si la API muere a medias, la reserva caduca y el
 * correo se vuelve a intentar.
 *
 * Duplicados: si Brevo aceptó el correo pero no llegamos a saberlo (caída o tiempo agotado), se repite con el
 * mismo {@code idempotencyKey} y Brevo lo descarta. Esa protección dura 30 minutos: un reintento posterior podría
 * llegar dos veces. Se prefiere eso a perder el correo. "Duplicado" se registra como ENVIADO.
 *
 * Los logs solo llevan tipo, id y motivo propio; nunca el mensaje de una excepción.
 */
@Component
class EnvioPendientes {

    /** Muy por encima del tiempo máximo de una llamada (30 s). */
    static final Duration RESERVA = Duration.ofMinutes(2);
    static final int MAX_INTENTOS = 8;
    /** Pausas de todo el envío cuando falla la cuenta. */
    static final Duration PAUSA_INICIAL = Duration.ofMinutes(1);
    static final Duration PAUSA_MAXIMA = Duration.ofMinutes(15);

    /** Sin cabecera de espera en un 429. */
    static final Duration PAUSA_LIMITE = Duration.ofSeconds(30);
    /** Si Brevo pide esperar 0 s (o hasta una fecha ya pasada), que no se le siga llamando sin parar. */
    static final Duration PAUSA_LIMITE_MINIMA = Duration.ofSeconds(5);
    static final Duration PAUSA_LIMITE_MAXIMA = Duration.ofHours(1);

    /** Comienzo del motivo de un rechazo definitivo; el recuento del tope diario lo usa para no contarlo. */
    static final String RECHAZADO = "Rechazado por Brevo: ";

    private static final Logger log = LoggerFactory.getLogger(EnvioPendientes.class);
    private static final Duration ESPERA_INICIAL = Duration.ofSeconds(30);
    private static final int LOTE = 100;

    private final EmailEnviadoRepository correos;
    private final ClienteBrevo brevo;
    private final CifradorCorreos cifrador;
    private final JsonMapper json;
    private final TransactionTemplate transaccion;
    private final Clock reloj;

    /** Pausa de todo el envío. En memoria: tras reiniciar (por ejemplo, con otra clave) se prueba enseguida. */
    private Instant pausadoHasta = Instant.MIN;
    private int fallosDeCuenta;

    @Autowired
    EnvioPendientes(EmailEnviadoRepository correos, ClienteBrevo brevo, CifradorCorreos cifrador, JsonMapper json,
                    PlatformTransactionManager transacciones) {
        this(correos, brevo, cifrador, json, transacciones, Clock.systemUTC());
    }

    EnvioPendientes(EmailEnviadoRepository correos, ClienteBrevo brevo, CifradorCorreos cifrador, JsonMapper json,
                    PlatformTransactionManager transacciones, Clock reloj) {
        this.correos = correos;
        this.brevo = brevo;
        this.cifrador = cifrador;
        this.json = json;
        this.transaccion = new TransactionTemplate(transacciones);
        this.reloj = reloj;
    }

    @Scheduled(cron = "${barberia.correos.envio-cron}", zone = ZonaNegocio.ID)
    void ejecutar() {
        try {
            procesar();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.error("Falló el envío de correos pendientes: {}", e.getClass().getName());
        }
    }

    /** Una pasada: cierra los que ya no se enviarán y manda los que toquen (como mucho {@link #LOTE}). */
    synchronized void procesar() throws InterruptedException {
        cerrarSinSalida();
        for (int i = 0; i < LOTE && brevo.configurado() && !reloj.instant().isBefore(pausadoHasta); i++) {
            EmailEnviado correo = transaccion.execute(t -> tomarSiguiente());
            if (correo == null) {
                return;
            }
            enviar(correo);
        }
    }

    private void cerrarSinSalida() {
        transaccion.executeWithoutResult(t -> {
            Instant ahora = reloj.instant();
            for (EmailEnviado correo : correos.buscarSinSalida(ahora, MAX_INTENTOS, Limit.of(LOTE))) {
                String ultimo = correo.getError() != null ? "Último fallo: " + correo.getError()
                        : brevo.configurado() ? "Sin respuesta registrada" : "Falta la API key de Brevo";
                boolean vencido = !correo.getVenceEn().isAfter(ahora);
                fallar(correo, (vencido ? "Venció sin poder enviarse. " : "Agotó los intentos. ") + ultimo);
            }
        });
    }

    private EmailEnviado tomarSiguiente() {
        Instant ahora = reloj.instant();
        List<EmailEnviado> siguiente = correos.buscarParaEnviar(ahora, MAX_INTENTOS, Limit.of(1));
        if (siguiente.isEmpty()) {
            return null;
        }
        siguiente.getFirst().tomar(ahora.plus(RESERVA));
        return siguiente.getFirst();
    }

    private void enviar(EmailEnviado tomado) throws InterruptedException {
        MensajeCorreo mensaje;
        try {
            mensaje = json.readValue(cifrador.descifrar(tomado.getContenido(), tomado.getId(), tomado.getTipo(),
                    tomado.getDestinatario()), MensajeCorreo.class);
        } catch (GeneralSecurityException | JacksonException e) {
            siSigueTomado(tomado, c -> fallar(c, "No se pudo descifrar: otra CORREOS_CLAVE_CIFRADO o fila alterada"));
            return;
        }
        ResultadoEnvio resultado = brevo.enviar(tomado.getId(), tomado.getDestinatario(), mensaje);
        if (resultado.clase() != ResultadoEnvio.Clase.CUENTA) {
            fallosDeCuenta = 0;
        }
        switch (resultado.clase()) {
            case ENVIADO -> anotarEnviado(tomado, null);
            case DUPLICADO -> {
                if (tomado.getIntentos() > 1) {
                    anotarEnviado(tomado, "Brevo ya lo había recibido en un intento anterior");
                } else {
                    siSigueTomado(tomado, c -> fallar(c, "Duplicado sin intento anterior: " + resultado.motivo()));
                }
            }
            case RECHAZADO -> siSigueTomado(tomado, c -> fallar(c, RECHAZADO + resultado.motivo()));
            case TEMPORAL -> siSigueTomado(tomado, c -> reintentar(c, resultado));
            case LIMITE -> {
                siSigueTomado(tomado, c -> reintentar(c, resultado));
                // Solo lo que pide Brevo: la espera creciente es de ese correo y no debe frenar a los demás.
                Duration pedida = resultado.espera() == null ? PAUSA_LIMITE : resultado.espera();
                Duration pausa = pedida.compareTo(PAUSA_LIMITE_MINIMA) < 0 ? PAUSA_LIMITE_MINIMA
                        : pedida.compareTo(PAUSA_LIMITE_MAXIMA) > 0 ? PAUSA_LIMITE_MAXIMA : pedida;
                pausadoHasta = reloj.instant().plus(pausa);
                log.warn("Brevo limita las peticiones ({}): envío de correos en pausa {} s", resultado.motivo(), pausa.toSeconds());
            }
            case CUENTA -> {
                siSigueTomado(tomado, c -> c.devolver(resultado.motivo(), reloj.instant()));
                Duration pausa = creciente(PAUSA_INICIAL, ++fallosDeCuenta, PAUSA_MAXIMA);
                pausadoHasta = reloj.instant().plus(pausa);
                log.error("Brevo rechaza la cuenta o la configuración ({}): envío de correos en pausa {} s. Revisa "
                        + "BREVO_API_KEY, las IP autorizadas, los créditos y BREVO_URL", resultado.motivo(), pausa.toSeconds());
            }
        }
    }

    /** Un correo que Brevo aceptó queda ENVIADO pase lo que pase entretanto (vencido o descartado a la vez). */
    private void anotarEnviado(EmailEnviado tomado, String observacion) {
        transaccion.executeWithoutResult(t -> correos.buscarParaActualizar(tomado.getId())
                .filter(c -> c.getEstado() != EstadoCorreo.ENVIADO)
                .ifPresent(c -> c.marcarEnviado(reloj.instant(), observacion)));
        log.info("Correo {} {} enviado (intento {})", tomado.getTipo(), tomado.getId(), tomado.getIntentos());
    }

    /** Anota un fallo solo si nadie lo cerró ni lo volvió a tomar mientras duró la llamada. */
    private void siSigueTomado(EmailEnviado tomado, Consumer<EmailEnviado> anotar) {
        transaccion.executeWithoutResult(t -> correos.buscarParaActualizar(tomado.getId())
                .filter(c -> c.getEstado() == EstadoCorreo.PENDIENTE && c.getIntentos() == tomado.getIntentos())
                .ifPresent(anotar));
    }

    private void reintentar(EmailEnviado correo, ResultadoEnvio resultado) {
        Instant proximo = reloj.instant().plus(espera(correo.getIntentos(), resultado));
        if (correo.getIntentos() >= MAX_INTENTOS) {
            fallar(correo, "Agotó los intentos. Último fallo: " + resultado.motivo());
        } else if (!proximo.isBefore(correo.getVenceEn())) {
            fallar(correo, "Vence antes del siguiente intento. Último fallo: " + resultado.motivo());
        } else {
            correo.reintentar(resultado.motivo(), proximo);
            log.warn("Correo {} {}: {}. Intento {} de {}, el siguiente después de {}", correo.getTipo(), correo.getId(),
                    resultado.motivo(), correo.getIntentos(), MAX_INTENTOS, proximo);
        }
    }

    private static void fallar(EmailEnviado correo, String motivo) {
        correo.darPorFallido(motivo);
        log.error("Correo {} {} FALLIDO tras {} intentos: {}", correo.getTipo(), correo.getId(), correo.getIntentos(), motivo);
    }

    /** 30 s, 1 min, 2 min, 4 min... (la séptima, 32 min); nunca menos de lo que pida Brevo. */
    private static Duration espera(int intento, ResultadoEnvio resultado) {
        Duration propia = creciente(ESPERA_INICIAL, intento, Duration.ofHours(1));
        Duration pedida = resultado.espera();
        return pedida != null && pedida.compareTo(propia) > 0 ? pedida : propia;
    }

    private static Duration creciente(Duration inicial, int vez, Duration maxima) {
        Duration duracion = inicial.multipliedBy(1L << Math.min(vez - 1, 10));
        return duracion.compareTo(maxima) > 0 ? maxima : duracion;
    }
}
