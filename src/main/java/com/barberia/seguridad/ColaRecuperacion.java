package com.barberia.seguridad;

import com.barberia.correos.TipoCorreo;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * F1-05: procesa en segundo plano las solicitudes de enlace para restablecer la contraseña.
 *
 * Así la respuesta HTTP tarda lo mismo exista o no la cuenta: buscarla, crear el enlace y
 * encolar el correo pasan después de responder. No sobra con la cola de correos de F1-09: aquella guarda
 * los correos y esta evita que el trabajo previo (que solo existe si hay cuenta) se note en la respuesta.
 *
 * Un solo hilo y una cola acotada: las tareas se procesan en orden, una a la vez. Si la cola
 * se llena (lo que ya impiden los límites de {@link LimiteRecuperacion}) la solicitud se
 * descarta y se registra un aviso; la respuesta al usuario es la misma.
 *
 * Si una tarea falla, el log lleva solo el tipo de correo y la clase de la excepción: el
 * mensaje podría incluir el destinatario o el enlace.
 */
@Component
public class ColaRecuperacion {

    private static final Logger log = LoggerFactory.getLogger(ColaRecuperacion.class);
    private static final int CAPACIDAD = 200;

    private final ThreadPoolExecutor ejecutor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(CAPACIDAD), r -> {
                Thread hilo = new Thread(r, "recuperacion-contrasena");
                hilo.setDaemon(true);
                return hilo;
            });

    void ejecutar(TipoCorreo tipo, Runnable tarea) {
        try {
            ejecutor.execute(() -> {
                try {
                    tarea.run();
                } catch (RuntimeException e) {
                    log.error("No se pudo preparar un correo {}: {}", tipo, e.getClass().getName());
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("Cola de solicitudes {} llena: se descartó una solicitud", tipo);
        }
    }

    @PreDestroy
    void cerrar() throws InterruptedException {
        ejecutor.shutdown();
        if (!ejecutor.awaitTermination(10, TimeUnit.SECONDS)) {
            ejecutor.shutdownNow();
        }
    }
}
