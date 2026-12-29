package com.barberia.seguridad;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Solo el dominio del frontend puede llamar a la API (requisito A14).
 *
 * Con credenciales (F1-03): el navegador envía la cookie del refresh token solo si el
 * frontend usa {@code withCredentials: true} y el origen está en la lista. Con credenciales
 * no se permite el comodín "*", así que los orígenes deben ser explícitos.
 *
 * Una petición con cabecera Origin que no está en la lista se rechaza con 403 antes de
 * llegar al controller (filtro CORS de Spring Security); eso, junto con SameSite=Strict,
 * protege de CSRF a los endpoints que usan la cookie.
 */
@Configuration
public class CorsConfig {

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${barberia.cors.origenes-permitidos}") String origenes) {
        List<String> lista = Arrays.stream(origenes.split(",")).map(String::trim).filter(o -> !o.isEmpty()).toList();
        if (lista.isEmpty() || lista.stream().anyMatch(o -> o.contains("*"))) {
            throw new IllegalStateException("barberia.cors.origenes-permitidos (CORS_ORIGINS) debe listar orígenes explícitos, sin '*'");
        }
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(lista);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
