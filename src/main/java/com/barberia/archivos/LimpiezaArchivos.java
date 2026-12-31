package com.barberia.archivos;

import com.barberia.ZonaNegocio;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * F1-10: borra del almacenamiento lo que nadie usa: subidas abandonadas o rechazadas, archivos descartados y restos de la
 * zona temporal. Primero los objetos y después la fila: si algo falla, se repite en la siguiente pasada.
 * Si falla el almacenamiento o tarda demasiado, la pasada se corta ({@link LimitePasada}).
 *
 * Es una tarea y no solo una regla de ciclo de vida del bucket porque esa regla borra por prefijo y antigüedad: no
 * distingue un archivo definitivo sin usar de uno en uso.
 */
@Component
class LimpiezaArchivos {

    /** Margen tras {@code borrar_desde}, para no cruzarse con una vinculación que empezó justo antes. */
    static final Duration MARGEN = Duration.ofMinutes(5);

    private static final Logger log = LoggerFactory.getLogger(LimpiezaArchivos.class);

    private final SubidaArchivoRepository subidas;
    private final AlmacenS3 almacen;
    private final TransactionTemplate transaccion;
    private final int lote;
    private final Clock reloj;

    @Autowired
    LimpiezaArchivos(SubidaArchivoRepository subidas, AlmacenS3 almacen, PlatformTransactionManager transacciones,
                     @Value("${barberia.archivos.lote}") int lote) {
        this(subidas, almacen, transacciones, lote, Clock.systemUTC());
    }

    LimpiezaArchivos(SubidaArchivoRepository subidas, AlmacenS3 almacen, PlatformTransactionManager transacciones, int lote,
                     Clock reloj) {
        this.subidas = subidas;
        this.almacen = almacen;
        this.transaccion = new TransactionTemplate(transacciones);
        this.lote = lote;
        this.reloj = reloj;
    }

    /** @return cuántas filas quedaron limpias */
    @Scheduled(cron = "${barberia.archivos.limpieza-cron}", zone = ZonaNegocio.ID)
    int limpiar() {
        if (!almacen.configurado()) {
            return 0;
        }
        Instant limite = reloj.instant().minus(MARGEN);
        UUID ultimo = new UUID(0, 0);
        int limpias = 0;
        int fallos = 0;
        LimitePasada limitePasada = new LimitePasada(reloj);
        while (!limitePasada.alcanzado()) {
            UUID despuesDe = ultimo;
            List<SubidaArchivo> tomadas = transaccion.execute(
                    t -> subidas.buscarParaBorrar(limite, despuesDe, Limit.of(lote)));
            if (tomadas.isEmpty()) {
                break;
            }
            for (SubidaArchivo subida : tomadas) {
                if (limitePasada.alcanzado()) {
                    break;
                }
                try {
                    borrarObjetos(subida);
                    subidas.deleteById(subida.getId());
                    limpias++;
                    limitePasada.borrado();
                } catch (AlmacenNoDisponibleException e) {
                    fallos++;
                    limitePasada.falloDelAlmacen();
                    log.warn("No se pudo limpiar la subida {}: {}", subida.getId(), e.getMessage());
                } catch (RuntimeException e) {
                    fallos++;
                    log.warn("No se pudo limpiar la subida {}: {}", subida.getId(), e.getClass().getSimpleName());
                }
            }
            ultimo = tomadas.getLast().getId();
        }
        if (limitePasada.alcanzado()) {
            log.error("Limpieza de archivos cortada: el almacenamiento falla o tarda demasiado. Sigue en la próxima pasada");
        } else if (fallos > 0) {
            log.error("Limpieza de archivos: {} sin borrar, se reintentan en la próxima pasada", fallos);
        }
        if (limpias > 0) {
            log.info("Limpieza de archivos: {} subidas terminadas, abandonadas o descartadas", limpias);
        }
        return limpias;
    }

    private void borrarObjetos(SubidaArchivo subida) {
        if (subida.getClaveTemporal() != null) {
            almacen.borrar(subida.getClaveTemporal());
        }
        if (subida.getEstado() != EstadoSubida.VINCULADA) {
            almacen.borrar(subida.getClaveDefinitiva());
        }
    }
}
