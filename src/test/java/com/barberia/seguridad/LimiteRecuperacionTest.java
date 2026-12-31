package com.barberia.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** F1-05: límites para pedir enlaces de recuperación (unitarias, reloj controlado). */
@ExtendWith(OutputCaptureExtension.class)
class LimiteRecuperacionTest {

    private final RelojManual reloj = new RelojManual(Instant.parse("2026-12-04T15:00:00Z"));
    /** Como en producción: 3 por correo cada hora con 2 min entre ellas, 3 por correo e IP cada 24 h, 10 por IP, 30 en total por minuto. */
    private final LimiteRecuperacion limite = new LimiteRecuperacion(3, Duration.ofMinutes(2), 3, 10, 30, 10,
            Duration.ofHours(1), reloj);

    @Test
    void entreDosSolicitudesAlMismoCorreoDebenPasar2Minutos() {
        assertThat(limite.reservarSolicitud("a@b.pe", "1.1.1.1")).isTrue();
        reloj.avanzar(Duration.ofSeconds(119));
        assertThat(limite.reservarSolicitud("a@b.pe", "2.2.2.2")).isFalse();
        reloj.avanzar(Duration.ofSeconds(1));
        assertThat(limite.reservarSolicitud("a@b.pe", "3.3.3.3")).isTrue();
        // Otro correo no espera
        assertThat(limite.reservarSolicitud("otro@b.pe", "1.1.1.1")).isTrue();
    }

    @Test
    void comoMucho3SolicitudesPorCorreoCadaHoraSinResponder429() {
        for (int i = 0; i < 3; i++) {
            assertThat(limite.reservarSolicitud("a@b.pe", "10.0.0." + i)).isTrue();
            reloj.avanzar(Duration.ofMinutes(5));
        }
        // 15:15: la cuarta en la hora se descarta en silencio (sin excepción)
        assertThat(limite.reservarSolicitud("a@b.pe", "10.0.1.1")).isFalse();
        // Las descartadas no cuentan: a las 16:00 sale de la ventana la primera y se puede otra vez
        reloj.avanzar(Duration.ofMinutes(44).plusSeconds(59));
        assertThat(limite.reservarSolicitud("a@b.pe", "10.0.1.2")).isFalse();
        reloj.avanzar(Duration.ofSeconds(1));
        assertThat(limite.reservarSolicitud("a@b.pe", "10.0.1.3")).isTrue();
    }

    @Test
    void unaIpNoPuedeGastarElTopeDiarioDeOtraPersona() {
        int aceptadas = 0;
        for (int hora = 0; hora < 23; hora++) {
            // Con IPv6 no basta con cambiar de dirección dentro del mismo /64
            if (limite.reservarSolicitud("a@b.pe", "2001:db8:1:1::" + (hora + 1))) {
                aceptadas++;
            }
            reloj.avanzar(Duration.ofHours(1));
        }
        assertThat(aceptadas).isEqualTo(3);

        // El dueño, desde otra IP, todavía puede; y la misma IP puede pedir para otro correo
        assertThat(limite.reservarSolicitud("a@b.pe", "2001:db8:1:2::1")).isTrue();
        assertThat(limite.reservarSolicitud("otro@b.pe", "2001:db8:1:1::1")).isTrue();
        // A las 24 h de la primera se libera una
        reloj.avanzar(Duration.ofHours(1));
        assertThat(limite.reservarSolicitud("a@b.pe", "2001:db8:1:1::1")).isTrue();
        reloj.avanzar(Duration.ofMinutes(2));
        assertThat(limite.reservarSolicitud("a@b.pe", "2001:db8:1:1::1")).isFalse();
    }

    @Test
    void laIpQueSuperaSuLimiteRecibe429AunqueSeanCorreosDistintos() {
        for (int i = 0; i < 10; i++) {
            limite.reservarSolicitud("c" + i + "@b.pe", "1.1.1.1");
        }
        assertThatThrownBy(() -> limite.reservarSolicitud("nuevo@b.pe", "1.1.1.1"))
                .isInstanceOfSatisfying(DemasiadosIntentosException.class,
                        e -> assertThat(e.getHeaders().getFirst("Retry-After")).isEqualTo("3600"));
        // El correo no quedó contado: desde otra IP sí se envía
        assertThat(limite.reservarSolicitud("nuevo@b.pe", "2.2.2.2")).isTrue();
    }

    @Test
    void lasSolicitudesDescartadasPorCorreoCuentanParaLaIp() {
        for (int i = 0; i < 10; i++) {
            limite.reservarSolicitud("a@b.pe", "1.1.1.1");
        }
        assertThatThrownBy(() -> limite.reservarSolicitud("a@b.pe", "1.1.1.1"))
                .isInstanceOf(DemasiadosIntentosException.class);
    }

    @Test
    void limiteGlobalDeSolicitudesEncoladasPorMinuto(CapturedOutput salida) {
        for (int i = 0; i < 30; i++) {
            assertThat(limite.reservarSolicitud("c" + i + "@b.pe", "10.0." + i + ".1")).isTrue();
        }
        assertThat(limite.reservarSolicitud("c30@b.pe", "10.0.30.1")).isFalse();
        assertThat(salida.getOut()).contains("Límite global de solicitudes de recuperación");
        assertThat(salida.getOut()).doesNotContain("c30@b.pe");

        // El correo descartado por el límite global no quedó contado
        reloj.avanzar(Duration.ofMinutes(1));
        assertThat(limite.reservarSolicitud("c30@b.pe", "10.0.30.1")).isTrue();
    }

    @Test
    void restablecerTieneSuPropioLimitePorIp() {
        for (int i = 0; i < 10; i++) {
            limite.reservarRestablecer("1.1.1.1");
        }
        assertThatThrownBy(() -> limite.reservarRestablecer("1.1.1.1")).isInstanceOf(DemasiadosIntentosException.class);
        limite.reservarRestablecer("2.2.2.2");
        assertThat(limite.reservarSolicitud("a@b.pe", "1.1.1.1")).isTrue();
    }
}
