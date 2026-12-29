package com.barberia.seguridad;

import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * F1-03: access token HS256. Solo lleva {@code sub} (id de usuario), {@code roles} y {@code vc}
 * (versión de credenciales, F1-05): el correo no va
 * en el token. La identidad sale siempre de {@code jwt.getSubject()}; los datos del usuario, de /api/yo.
 */
@Service
public class TokenService {

    static final String EMISOR = "barberia-api";
    static final String CLAIM_ROLES = "roles";
    /** F1-05: versión de credenciales del usuario al emitir el token (ver {@link VersionCredenciales}). */
    static final String CLAIM_VERSION_CREDENCIALES = "vc";

    private final JwtEncoder encoder;
    private final Duration duracion;

    public TokenService(JwtEncoder encoder, @Value("${barberia.jwt.duracion}") Duration duracion) {
        this.encoder = encoder;
        this.duracion = duracion;
    }

    public TokenEmitido emitir(Usuario usuario) {
        Instant ahora = Instant.now();
        Instant expira = ahora.plus(duracion);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(EMISOR)
                .subject(usuario.getId().toString())
                .issuedAt(ahora)
                .expiresAt(expira)
                .claim(CLAIM_ROLES, usuario.getRoles().stream().map(Enum::name).sorted().toList())
                .claim(CLAIM_VERSION_CREDENCIALES, usuario.getVersionCredenciales())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String valor = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new TokenEmitido(valor, expira);
    }

    public record TokenEmitido(String valor, Instant expiraEn) {
    }
}
