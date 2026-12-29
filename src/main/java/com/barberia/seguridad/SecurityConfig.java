package com.barberia.seguridad;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * F1-03/F1-04: API sin sesión de servidor, autenticada con JWT (cabecera Bearer).
 *
 * Reglas por prefijo de ruta:
 * - /api/publico/** : sin sesión (reserva de invitados, login, registro, enlaces de gestión).
 * - /api/admin/**   : solo ADMIN.
 * - /api/barbero/** : BARBERO o ADMIN (el admin también puede ser barbero).
 * - /api/cliente/** : solo CLIENTE.
 * - Lo demás bajo /api: cualquier usuario con sesión.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter jwtConverter) throws Exception {
        http
            // Sin token CSRF: las rutas protegidas usan Authorization: Bearer (el navegador no lo
            // añade solo). La única cookie (refresh token) es SameSite=Strict, con ruta limitada a
            // /api/publico/auth, y el filtro CORS rechaza (403) peticiones con un Origin no permitido.
            .csrf(csrf -> csrf.disable())
            .cors(Customizer.withDefaults())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/health/**", "/error").permitAll()
                .requestMatchers("/api/publico/**").permitAll()
                .requestMatchers("/api/admin/**").hasRole(Rol.ADMIN.name())
                .requestMatchers("/api/barbero/**").hasAnyRole(Rol.BARBERO.name(), Rol.ADMIN.name())
                .requestMatchers("/api/cliente/**").hasRole(Rol.CLIENTE.name())
                .anyRequest().authenticated())
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(jwtConverter)))
            .httpBasic(b -> b.disable())
            .formLogin(f -> f.disable());
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
