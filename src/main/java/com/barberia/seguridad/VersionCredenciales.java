package com.barberia.seguridad;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * F1-05: rechaza los access tokens emitidos antes de restablecer la contraseña.
 *
 * El JWT lleva en el claim {@code vc} la versión de credenciales del usuario al emitirse; si ya no
 * coincide con la de la base (o el usuario no existe), el token no vale (401).
 *
 * Para no consultar la base en cada petición, la versión se guarda en memoria como mucho
 * {@code barberia.jwt.cache-version-credenciales} (30 s por defecto). Al restablecer en esta
 * instancia se invalida en cuanto se confirma la transacción, así que el cierre es inmediato
 * (la API corre en una sola instancia; con varias, el retraso máximo sería esa duración).
 *
 * Un contador de generación evita que una lectura hecha antes de confirmar el cambio vuelva a
 * guardar la versión vieja después de invalidarla.
 */
@Component
public class VersionCredenciales implements OAuth2TokenValidator<Jwt> {

    private static final int MAX_ENTRADAS = 10_000;
    private static final OAuth2Error TOKEN_ANTERIOR = new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN,
            "El token se emitió antes del último cambio de contraseña", null);

    private final UsuarioRepository usuarios;
    private final Duration duracion;
    private final Clock reloj;
    private final Map<UUID, Entrada> entradas = new ConcurrentHashMap<>();
    private final AtomicLong generacion = new AtomicLong();

    @Autowired
    public VersionCredenciales(UsuarioRepository usuarios,
                               @Value("${barberia.jwt.cache-version-credenciales:30s}") Duration duracion) {
        this(usuarios, duracion, Clock.systemUTC());
    }

    VersionCredenciales(UsuarioRepository usuarios, Duration duracion, Clock reloj) {
        if (duracion.isNegative() || duracion.compareTo(Duration.ofMinutes(1)) > 0) {
            throw new IllegalStateException("barberia.jwt.cache-version-credenciales debe estar entre 0 y 1 minuto");
        }
        this.usuarios = usuarios;
        this.duracion = duracion;
        this.reloj = reloj;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        Object claim = jwt.getClaims().get(TokenService.CLAIM_VERSION_CREDENCIALES);
        UUID usuarioId;
        try {
            usuarioId = UUID.fromString(jwt.getSubject());
        } catch (RuntimeException e) {
            return OAuth2TokenValidatorResult.failure(TOKEN_ANTERIOR);
        }
        if (!(claim instanceof Number numero)) {
            return OAuth2TokenValidatorResult.failure(TOKEN_ANTERIOR);
        }
        Integer actual = actual(usuarioId);
        if (actual == null || actual.longValue() != numero.longValue()) {
            return OAuth2TokenValidatorResult.failure(TOKEN_ANTERIOR);
        }
        return OAuth2TokenValidatorResult.success();
    }

    /**
     * Olvida la versión guardada del usuario. Dentro de una transacción lo hace también al
     * confirmarla, para que nadie lea antes de tiempo la versión vieja y la vuelva a guardar.
     */
    public void invalidar(UUID usuarioId) {
        olvidar(usuarioId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int estado) {
                    olvidar(usuarioId);
                }
            });
        }
    }

    /** Versión vigente del usuario; {@code null} si no existe. */
    private Integer actual(UUID usuarioId) {
        Instant ahora = reloj.instant();
        Entrada guardada = entradas.get(usuarioId);
        if (guardada != null && guardada.leidaEn().plus(duracion).isAfter(ahora)) {
            return guardada.version();
        }
        long antes = generacion.get();
        Integer version = usuarios.versionCredenciales(usuarioId).orElse(null);
        if (!duracion.isZero()) {
            limpiarSiHaceFalta(ahora);
            entradas.put(usuarioId, new Entrada(version, ahora));
            if (generacion.get() != antes) {
                // Se invalidó mientras se leía: puede ser la versión vieja, no se guarda.
                entradas.remove(usuarioId);
            }
        }
        return version;
    }

    private void olvidar(UUID usuarioId) {
        generacion.incrementAndGet();
        entradas.remove(usuarioId);
    }

    private void limpiarSiHaceFalta(Instant ahora) {
        if (entradas.size() < MAX_ENTRADAS) {
            return;
        }
        entradas.values().removeIf(e -> !e.leidaEn().plus(duracion).isAfter(ahora));
        if (entradas.size() >= MAX_ENTRADAS) {
            entradas.clear();
        }
    }

    private record Entrada(Integer version, Instant leidaEn) {
    }
}
