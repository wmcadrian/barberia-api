package com.barberia.pagos;

import com.barberia.ZonaNegocio;
import com.barberia.archivos.ArchivosService;
import com.barberia.archivos.LimitePasada;
import com.barberia.archivos.TipoArchivo;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * F1-10: tarea diaria que borra las capturas de pago 30 días después de la cita (llevan datos del cliente).
 *
 * El plazo cuenta desde {@code cita.inicio}, sea cual sea el estado de la cita, también cancelada: se cumple a la misma hora
 * de Lima, 30 días después. La captura se borra en la primera pasada que llega tras cumplirse, nunca antes.
 *
 * Primero se borra el objeto y después se quita {@code captura_key}, sin transacción durante la llamada: si se corta a
 * medias, la siguiente pasada lo repite (borrar algo que ya no existe no es un error). Si falla el almacenamiento o tarda
 * demasiado, la pasada se corta ({@link LimitePasada}). Lo que quede vencido sin borrar se avisa cada día en el log.
 *
 * Usa SQL directo porque las entidades de pagos y citas llegan con sus historias (fase 3).
 */
@Component
public class PurgaCapturas {

    static final int DIAS_RETENCION = 30;

    private static final Logger log = LoggerFactory.getLogger(PurgaCapturas.class);

    private static final String VENCIDAS = """
            FROM pago_adelanto p JOIN cita c ON c.id = p.cita_id
            WHERE p.captura_key IS NOT NULL AND c.inicio <= :limite""";

    private record Captura(UUID id, String clave) {
    }

    private record Pendientes(long cuantas, Timestamp masVieja) {
    }

    private final JdbcClient jdbc;
    private final ArchivosService archivos;
    private final int lote;
    private final Clock reloj;

    @Autowired
    PurgaCapturas(JdbcClient jdbc, ArchivosService archivos, @Value("${barberia.archivos.lote}") int lote) {
        this(jdbc, archivos, lote, Clock.systemUTC());
    }

    PurgaCapturas(JdbcClient jdbc, ArchivosService archivos, int lote, Clock reloj) {
        this.jdbc = jdbc;
        this.archivos = archivos;
        this.lote = lote;
        this.reloj = reloj;
    }

    /** @return cuántas capturas se borraron */
    @Scheduled(cron = "${barberia.archivos.purga-capturas-cron}", zone = ZonaNegocio.ID)
    public int purgar() {
        Instant limite = reloj.instant().atZone(ZonaNegocio.ZONA).minusDays(DIAS_RETENCION).toInstant();
        int borradas = archivos.configurado() ? borrarVencidas(limite) : 0;
        if (borradas > 0) {
            log.info("Purga de capturas de pago: {} borradas, {} días después de su cita", borradas, DIAS_RETENCION);
        }
        avisarSiQuedan(limite);
        return borradas;
    }

    private int borrarVencidas(Instant limite) {
        UUID ultimo = new UUID(0, 0);
        int borradas = 0;
        LimitePasada limitePasada = new LimitePasada(reloj);
        while (!limitePasada.alcanzado()) {
            // Se avanza por id: las que fallan no se repiten hasta la próxima pasada ni frenan a las demás.
            List<Captura> capturas = jdbc.sql("SELECT p.id, p.captura_key AS clave " + VENCIDAS
                            + " AND p.id > :ultimo ORDER BY p.id LIMIT :lote")
                    .param("limite", Timestamp.from(limite)).param("ultimo", ultimo).param("lote", lote)
                    .query(Captura.class).list();
            if (capturas.isEmpty()) {
                break;
            }
            for (Captura captura : capturas) {
                if (limitePasada.alcanzado()) {
                    break;
                }
                try {
                    archivos.borrar(TipoArchivo.CAPTURA_PAGO, captura.clave());
                    jdbc.sql("UPDATE pago_adelanto SET captura_key = NULL WHERE id = :id AND captura_key = :clave")
                            .param("id", captura.id()).param("clave", captura.clave()).update();
                    borradas++;
                    limitePasada.borrado();
                } catch (ResponseStatusException e) {
                    limitePasada.falloDelAlmacen();
                    log.warn("No se pudo purgar la captura del pago {}: falló el almacenamiento", captura.id());
                } catch (RuntimeException e) {
                    log.warn("No se pudo purgar la captura del pago {}: {}", captura.id(), e.getClass().getSimpleName());
                }
            }
            ultimo = capturas.getLast().id();
        }
        return borradas;
    }

    private void avisarSiQuedan(Instant limite) {
        Pendientes quedan = jdbc.sql("SELECT count(*) AS cuantas, min(c.inicio) AS mas_vieja " + VENCIDAS)
                .param("limite", Timestamp.from(limite)).query(Pendientes.class).single();
        if (quedan.cuantas() > 0) {
            log.error("Quedan {} capturas de pago vencidas sin borrar; la más vieja es de una cita de hace {} días. {}",
                    quedan.cuantas(), Duration.between(quedan.masVieja().toInstant(), reloj.instant()).toDays(),
                    archivos.configurado() ? "Se reintentan en la próxima pasada" : "Faltan las variables ARCHIVOS_S3_*");
        }
    }
}
