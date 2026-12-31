package com.barberia.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.barberia.correos.EnvioCorreos;
import com.barberia.correos.TipoCorreo;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** F1-09: tope diario de correos para restablecer la contraseña. El recuento se prueba en EnvioPendientesTest. */
@ExtendWith(OutputCaptureExtension.class)
class TopeDiarioRecuperacionTest {

    private static final TipoCorreo TIPO = TipoCorreo.RECUPERAR_CONTRASENA;
    private static final String EMAIL = "ana@barberia.test";

    private final RelojManual reloj = new RelojManual(Instant.parse("2027-01-10T15:00:00Z"));
    private final EnvioCorreos correos = mock();
    private final TopeDiarioRecuperacion tope = new TopeDiarioRecuperacion(correos, 100, 5, reloj);
    private final UUID usuario = UUID.randomUUID();

    @Test
    void permiteHastaLlegarACadaTope() {
        conTotales(99, 4);
        assertThat(tope.permite(usuario, EMAIL)).isTrue();
        conTotales(100, 0);
        assertThat(tope.permite(usuario, EMAIL)).isFalse();
        conTotales(5, 5);
        assertThat(tope.permite(usuario, EMAIL)).isFalse();
    }

    @Test
    void cuentaLasUltimas24Horas() {
        Instant hace24h = reloj.instant().minus(Duration.ofHours(24));
        when(correos.contarDesde(TIPO, hace24h)).thenReturn(100L);

        assertThat(tope.permite(usuario, EMAIL)).isFalse();
    }

    @Test
    void elErrorDelTopeGlobalSaleUnaVezPorHora(CapturedOutput salida) {
        conTotales(100, 0);
        for (int i = 0; i < 10; i++) {
            tope.permite(UUID.randomUUID(), EMAIL);
        }
        assertThat(salida.getAll()).containsOnlyOnce("ERROR").containsOnlyOnce("Tope diario").doesNotContain(EMAIL);

        reloj.avanzar(Duration.ofHours(1));
        tope.permite(usuario, EMAIL);
        assertThat(salida.getAll().split("Tope diario")).hasSize(3);
    }

    @Test
    void elAvisoPorDestinatarioSaleUnaVezAlDiaYSinSuCorreo(CapturedOutput salida) {
        conTotales(5, 5);
        for (int i = 0; i < 10; i++) {
            tope.permite(usuario, EMAIL);
        }

        assertThat(salida.getAll()).containsOnlyOnce("alcanzado por el usuario " + usuario).contains("WARN")
                .doesNotContain(EMAIL);
    }

    @Test
    void losTopesDebenSerPositivos() {
        assertThatThrownBy(() -> new TopeDiarioRecuperacion(correos, 0, 5, reloj)).hasMessageContaining("RECUPERACION_MAX_DIARIO");
    }

    private void conTotales(long total, long delCorreo) {
        when(correos.contarDesde(eq(TIPO), any())).thenReturn(total);
        when(correos.contarDesde(eq(TIPO), eq(EMAIL), any())).thenReturn(delCorreo);
    }
}
