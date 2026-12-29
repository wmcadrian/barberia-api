package com.barberia.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** F1-03: clave de IP de los límites de intentos (IPv6 agrupada por /64). */
class ClaveIpTest {

    @Test
    void ipv4SeUsaTalCual() {
        assertThat(ClaveIp.de("203.0.113.7")).isEqualTo("203.0.113.7");
        assertThat(ClaveIp.de(" 203.0.113.7 ")).isEqualTo("203.0.113.7");
    }

    @Test
    void ipv6SeAgrupaPorSuPrefijo64() {
        String a = ClaveIp.de("2001:db8:abcd:12:1:2:3:4");
        String b = ClaveIp.de("2001:0db8:abcd:0012:ffff:ffff:ffff:ffff");
        String c = ClaveIp.de("[2001:db8:abcd:12::99]");
        assertThat(a).isEqualTo("2001:db8:abcd:12::/64").isEqualTo(b).isEqualTo(c);
        assertThat(ClaveIp.de("2001:db8:abcd:13::1")).isEqualTo("2001:db8:abcd:13::/64");
        assertThat(ClaveIp.de("::1")).isEqualTo("0:0:0:0::/64");
    }

    @Test
    void ipv4MapeadaCuentaComoLaIpv4() {
        assertThat(ClaveIp.de("::ffff:203.0.113.7")).isEqualTo("203.0.113.7");
    }

    @Test
    void valoresRarosNoFallan() {
        assertThat(ClaveIp.de(null)).isEqualTo("desconocida");
        assertThat(ClaveIp.de("")).isEqualTo("desconocida");
        assertThat(ClaveIp.de("no:es:ip:zz")).isEqualTo("no:es:ip:zz");
    }

    @Test
    void ipv6DelMismo64CompartenElLimiteDeLogin() {
        LimiteIntentosLogin limite = new LimiteIntentosLogin(5, 20, 50, Duration.ofMinutes(15),
                Clock.fixed(Instant.parse("2026-12-04T15:00:00Z"), ZoneOffset.UTC));
        for (int i = 1; i <= 5; i++) {
            limite.reservar("a@b.pe", "2001:db8:1:2::" + Integer.toHexString(i));
        }
        assertThatThrownBy(() -> limite.reservar("a@b.pe", "2001:db8:1:2:aaaa::1"))
                .isInstanceOf(DemasiadosIntentosException.class);
        // Otro /64 no está bloqueado
        limite.reservar("a@b.pe", "2001:db8:1:3::1");
    }

    @Test
    void ipv6DelMismo64CompartenElLimiteDeRegistros() {
        LimiteRegistros registros = new LimiteRegistros(2, Duration.ofHours(1),
                Clock.fixed(Instant.parse("2026-12-04T15:00:00Z"), ZoneOffset.UTC));
        registros.reservar("2001:db8:1:2::1");
        registros.reservar("2001:db8:1:2::2");
        assertThatThrownBy(() -> registros.reservar("2001:db8:1:2::3"))
                .isInstanceOf(DemasiadosIntentosException.class);
        registros.reservar("2001:db8:9:9::1");
    }
}
