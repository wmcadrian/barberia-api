package com.barberia.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** F1-03: ventanas del límite de intentos de login y de registros (unitarias, reloj controlado). */
class LimiteIntentosLoginTest {

    private final RelojManual reloj = new RelojManual(Instant.parse("2026-12-04T15:00:00Z"));
    private final LimiteIntentosLogin limite = new LimiteIntentosLogin(5, 20, 50, Duration.ofMinutes(15), reloj);

    @Test
    void reiniciarElCorreoBorraSusFallosPeroNoLosDeLaIp() {
        for (int i = 0; i < 5; i++) {
            limite.reservar("a@b.pe", "1.1.1.1");
        }
        for (int i = 0; i < 15; i++) {
            limite.reservar("a@b.pe", "10.0.0." + i);
        }
        for (int i = 0; i < 45; i++) {
            limite.reservar("otro" + i + "@b.pe", "2.2.2.2");
        }
        assertThatThrownBy(() -> limite.reservar("a@b.pe", "1.1.1.1")).isInstanceOf(DemasiadosIntentosException.class);

        limite.reiniciarCorreo("a@b.pe");

        // Pareja y correo reiniciados
        limite.reservar("a@b.pe", "1.1.1.1");
        // La IP 2.2.2.2 conserva sus 45 fallos: 5 más y se bloquea
        for (int i = 0; i < 5; i++) {
            limite.reservar("x" + i + "@b.pe", "2.2.2.2");
        }
        assertThatThrownBy(() -> limite.reservar("y@b.pe", "2.2.2.2")).isInstanceOf(DemasiadosIntentosException.class);
    }

    @Test
    void elBloqueoDuraHastaQueVenceLaVentana() {
        for (int i = 0; i < 5; i++) {
            limite.reservar("a@b.pe", "1.1.1.1");
            reloj.avanzar(Duration.ofMinutes(1));
        }
        // Primer fallo a las 15:00, ahora son las 15:05: faltan 10 minutos
        assertThatThrownBy(() -> limite.reservar("a@b.pe", "1.1.1.1"))
                .isInstanceOfSatisfying(DemasiadosIntentosException.class,
                        e -> assertThat(e.getHeaders().getFirst("Retry-After")).isEqualTo("600"));

        reloj.avanzar(Duration.ofMinutes(9).plusSeconds(59));
        assertThatThrownBy(() -> limite.reservar("a@b.pe", "1.1.1.1")).isInstanceOf(DemasiadosIntentosException.class);

        reloj.avanzar(Duration.ofSeconds(1));
        limite.reservar("a@b.pe", "1.1.1.1");
    }

    @Test
    void fallosFueraDeLaVentanaNoCuentan() {
        for (int i = 0; i < 4; i++) {
            limite.reservar("a@b.pe", "1.1.1.1");
        }
        reloj.avanzar(Duration.ofMinutes(16));
        for (int i = 0; i < 5; i++) {
            limite.reservar("a@b.pe", "1.1.1.1");
        }
        assertThatThrownBy(() -> limite.reservar("a@b.pe", "1.1.1.1")).isInstanceOf(DemasiadosIntentosException.class);
    }

    @Test
    void elCorreoSeBloqueaA20FallosDesdeCualquierIp() {
        for (int i = 0; i < 20; i++) {
            limite.reservar("a@b.pe", "10.0.0." + i);
        }
        assertThatThrownBy(() -> limite.reservar("a@b.pe", "10.0.1.1")).isInstanceOf(DemasiadosIntentosException.class);
        limite.reservar("otro@b.pe", "10.0.1.1");
    }

    @Test
    void laIpSeBloqueaA50FallosConCualquierCorreo() {
        for (int i = 0; i < 50; i++) {
            limite.reservar("correo" + i + "@b.pe", "1.1.1.1");
        }
        assertThatThrownBy(() -> limite.reservar("nuevo@b.pe", "1.1.1.1")).isInstanceOf(DemasiadosIntentosException.class);
        limite.reservar("nuevo@b.pe", "3.3.3.3");
    }

    @Test
    void unExitoNoBorraLosFallosDelCorreoDesdeOtrasIps() {
        for (int i = 0; i < 19; i++) {
            limite.reservar("a@b.pe", "10.0.0." + i);
        }
        Instant reserva = limite.reservar("a@b.pe", "1.1.1.1");
        limite.exito("a@b.pe", "1.1.1.1", reserva);
        // Quedan los 19 fallos de otras IPs: uno más llega a 20 y el siguiente se bloquea
        limite.reservar("a@b.pe", "10.0.1.1");
        assertThatThrownBy(() -> limite.reservar("a@b.pe", "10.0.1.2")).isInstanceOf(DemasiadosIntentosException.class);
    }

    @Test
    void unExitoReiniciaLaParejaCorreoIp() {
        for (int i = 0; i < 4; i++) {
            limite.reservar("a@b.pe", "1.1.1.1");
        }
        Instant reserva = limite.reservar("a@b.pe", "1.1.1.1");
        limite.exito("a@b.pe", "1.1.1.1", reserva);
        for (int i = 0; i < 5; i++) {
            limite.reservar("a@b.pe", "1.1.1.1");
        }
        assertThatThrownBy(() -> limite.reservar("a@b.pe", "1.1.1.1")).isInstanceOf(DemasiadosIntentosException.class);
    }

    @Test
    void unExitoNoCuentaParaLaIp() {
        for (int i = 0; i < 49; i++) {
            limite.reservar("otro" + i + "@b.pe", "1.1.1.1");
        }
        Instant reserva = limite.reservar("a@b.pe", "1.1.1.1");
        limite.exito("a@b.pe", "1.1.1.1", reserva);
        // La IP sigue con 49: una más se permite, la siguiente no
        limite.reservar("x@b.pe", "1.1.1.1");
        assertThatThrownBy(() -> limite.reservar("y@b.pe", "1.1.1.1")).isInstanceOf(DemasiadosIntentosException.class);
    }

    @Test
    void reservasConcurrentesNoSuperanElLimite() throws Exception {
        int hilos = 32;
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        try {
            List<Future<Boolean>> resultados = new ArrayList<>();
            for (int i = 0; i < hilos; i++) {
                resultados.add(pool.submit(() -> {
                    salida.await();
                    try {
                        limite.reservar("a@b.pe", "1.1.1.1");
                        return true;
                    } catch (DemasiadosIntentosException e) {
                        return false;
                    }
                }));
            }
            salida.countDown();
            int permitidos = 0;
            for (Future<Boolean> r : resultados) {
                if (r.get()) {
                    permitidos++;
                }
            }
            assertThat(permitidos).isEqualTo(5);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void registrosPorIpConVentanaDeUnaHora() {
        LimiteRegistros registros = new LimiteRegistros(10, Duration.ofHours(1), reloj);
        for (int i = 0; i < 10; i++) {
            registros.reservar("1.1.1.1");
        }
        assertThatThrownBy(() -> registros.reservar("1.1.1.1")).isInstanceOf(DemasiadosIntentosException.class);
        registros.reservar("2.2.2.2");
        reloj.avanzar(Duration.ofHours(1));
        registros.reservar("1.1.1.1");
    }
}
