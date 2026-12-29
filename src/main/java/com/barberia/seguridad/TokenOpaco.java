package com.barberia.seguridad;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Valores aleatorios opacos (refresh tokens, enlaces de un solo uso): 256 bits de
 * {@link SecureRandom} en Base64 URL sin relleno (43 caracteres). En la base solo se guarda
 * su hash SHA-256 en hexadecimal (64 caracteres).
 */
final class TokenOpaco {

    private static final SecureRandom ALEATORIO = new SecureRandom();

    private TokenOpaco() {
    }

    static String generar() {
        byte[] bytes = new byte[32];
        ALEATORIO.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String valor) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(valor.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
