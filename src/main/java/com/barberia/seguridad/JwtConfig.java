package com.barberia.seguridad;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/**
 * F1-03: tokens JWT firmados con HS256. El secreto viene de JWT_SECRET
 * (mínimo 32 caracteres). En Railway debe configurarse siempre.
 */
@Configuration
public class JwtConfig {

    static final String SECRETO_DESARROLLO = "solo-para-desarrollo-cambiar-en-produccion-0123456789";
    private static final Logger log = LoggerFactory.getLogger(JwtConfig.class);

    private final SecretKey clave;

    public JwtConfig(@Value("${barberia.jwt.secreto:}") String secreto, Environment entorno) {
        if (secreto == null || secreto.isBlank()) {
            throw new IllegalStateException("Falta JWT_SECRET (barberia.jwt.secreto). Configúrala con al menos 32 caracteres; "
                    + "solo el perfil dev y las pruebas traen un valor por defecto.");
        }
        byte[] bytes = secreto.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("barberia.jwt.secreto (JWT_SECRET) debe tener al menos 32 caracteres");
        }
        if (SECRETO_DESARROLLO.equals(secreto)) {
            if (!entorno.matchesProfiles("dev")) {
                throw new IllegalStateException("El secreto JWT de desarrollo solo se permite con el perfil dev. "
                        + "Configura JWT_SECRET con un valor propio.");
            }
            log.warn("Usando el secreto JWT de desarrollo (perfil dev).");
        }
        this.clave = new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(clave));
    }

    @Bean
    JwtDecoder jwtDecoder(VersionCredenciales versionCredenciales) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(clave).macAlgorithm(MacAlgorithm.HS256).build();
        // Valida exp/nbf, que el emisor (iss) sea esta API y (F1-05) que el token no sea de antes
        // del último cambio de contraseña.
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(TokenService.EMISOR), versionCredenciales));
        return decoder;
    }

    /** El claim "roles" (ADMIN, BARBERO, CLIENTE) se convierte en ROLE_ADMIN, etc. */
    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(TokenService.CLAIM_ROLES);
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
