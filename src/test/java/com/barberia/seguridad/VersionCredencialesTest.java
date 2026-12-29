package com.barberia.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

/** F1-05: validación del claim "vc" con caché corta en memoria (unitarias, reloj controlado). */
class VersionCredencialesTest {

    private final UUID id = UUID.randomUUID();
    private final RelojManual reloj = new RelojManual(Instant.parse("2026-12-04T15:00:00Z"));
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final VersionCredenciales versiones = new VersionCredenciales(usuarios, Duration.ofSeconds(30), reloj);

    @Test
    void aceptaLaVersionVigenteYRechazaOtraOLaFaltaDelClaim() {
        when(usuarios.versionCredenciales(id)).thenReturn(Optional.of(2));

        assertThat(versiones.validate(jwt(id.toString(), 2)).hasErrors()).isFalse();
        assertThat(versiones.validate(jwt(id.toString(), 1)).hasErrors()).isTrue();
        assertThat(versiones.validate(jwt(id.toString(), null)).hasErrors()).isTrue();
        assertThat(versiones.validate(jwt("no-es-uuid", 2)).hasErrors()).isTrue();
    }

    @Test
    void usuarioInexistenteSeRechaza() {
        when(usuarios.versionCredenciales(id)).thenReturn(Optional.empty());
        assertThat(versiones.validate(jwt(id.toString(), 0)).hasErrors()).isTrue();
    }

    @Test
    void laVersionSeGuarda30SegundosYSeOlvidaAlInvalidar() {
        when(usuarios.versionCredenciales(id)).thenReturn(Optional.of(0));
        versiones.validate(jwt(id.toString(), 0));
        reloj.avanzar(Duration.ofSeconds(29));
        versiones.validate(jwt(id.toString(), 0));
        verify(usuarios, times(1)).versionCredenciales(id);

        // Sin invalidar, un cambio hecho por otra instancia se ve como mucho 30 s después
        when(usuarios.versionCredenciales(id)).thenReturn(Optional.of(1));
        reloj.avanzar(Duration.ofSeconds(1));
        assertThat(versiones.validate(jwt(id.toString(), 0)).hasErrors()).isTrue();

        // Al invalidar, la siguiente validación vuelve a leer la base
        versiones.validate(jwt(id.toString(), 1));
        when(usuarios.versionCredenciales(id)).thenReturn(Optional.of(2));
        versiones.invalidar(id);
        assertThat(versiones.validate(jwt(id.toString(), 1)).hasErrors()).isTrue();
        assertThat(versiones.validate(jwt(id.toString(), 2)).hasErrors()).isFalse();
    }

    @Test
    void unaLecturaQueSeCruzaConLaInvalidacionNoGuardaLaVersionVieja() {
        // Mientras se lee la versión vieja (0) de la base, otro hilo restablece y la invalida
        when(usuarios.versionCredenciales(id)).thenAnswer(inv -> {
            versiones.invalidar(id);
            return Optional.of(0);
        }).thenReturn(Optional.of(1));

        assertThat(versiones.validate(jwt(id.toString(), 0)).hasErrors()).isFalse();
        // No quedó guardada: la siguiente validación lee la versión nueva
        assertThat(versiones.validate(jwt(id.toString(), 0)).hasErrors()).isTrue();
        verify(usuarios, times(2)).versionCredenciales(id);
    }

    private static Jwt jwt(String sub, Integer version) {
        Jwt.Builder jwt = Jwt.withTokenValue("t").header("alg", "HS256").subject(sub)
                .issuedAt(Instant.parse("2026-12-04T15:00:00Z")).expiresAt(Instant.parse("2026-12-04T15:15:00Z"));
        if (version != null) {
            jwt.claim(TokenService.CLAIM_VERSION_CREDENCIALES, version);
        }
        return jwt.build();
    }
}
