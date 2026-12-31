package com.barberia.correos;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * F1-09: cifra el contenido de los correos pendientes con AES-256-GCM. Formato: versión (1 byte), nonce
 * aleatorio (12) y texto cifrado con su etiqueta (16).
 *
 * El cifrado queda ligado al id, el tipo y el destinatario de la fila: quien solo pueda escribir en la base no
 * puede mover un contenido a otra fila ni cambiar a quién se manda.
 */
@Component
class CifradorCorreos {

    /** Clave pública y conocida (32 bytes en Base64): solo para el perfil dev. */
    static final String CLAVE_DESARROLLO = "c29sby1kZXNhcnJvbGxvLW5vLXVzYXItZW4tcHJvZC4=";

    private static final Logger log = LoggerFactory.getLogger(CifradorCorreos.class);
    private static final byte VERSION = 1;
    private static final int BYTES_CLAVE = 32;
    private static final int BYTES_NONCE = 12;
    private static final int BITS_ETIQUETA = 128;

    private final SecureRandom aleatorio = new SecureRandom();
    private final SecretKeySpec clave;

    CifradorCorreos(@Value("${barberia.correos.clave-cifrado:}") String claveBase64, Environment entorno) {
        this.clave = new SecretKeySpec(validarClave(claveBase64, entorno), "AES");
    }

    private static byte[] validarClave(String claveBase64, Environment entorno) {
        if (claveBase64 == null || claveBase64.isBlank()) {
            throw new IllegalStateException("Falta CORREOS_CLAVE_CIFRADO (barberia.correos.clave-cifrado): cifra los "
                    + "correos pendientes. Genera una con: openssl rand -base64 32");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(claveBase64.strip());
        } catch (IllegalArgumentException e) {
            bytes = new byte[0]; // sin encadenar la excepción: su mensaje habla del valor
        }
        if (bytes.length != BYTES_CLAVE) {
            throw new IllegalStateException("CORREOS_CLAVE_CIFRADO (barberia.correos.clave-cifrado) debe ser 32 bytes en "
                    + "Base64. Genera una con: openssl rand -base64 32");
        }
        if (Arrays.equals(bytes, Base64.getDecoder().decode(CLAVE_DESARROLLO))) {
            if (!entorno.matchesProfiles("dev")) {
                throw new IllegalStateException("La clave de cifrado de desarrollo solo se permite con el perfil dev. "
                        + "Configura CORREOS_CLAVE_CIFRADO con un valor propio.");
            }
            log.warn("Usando la clave de cifrado de correos de desarrollo (perfil dev).");
        }
        return bytes;
    }

    byte[] cifrar(byte[] claro, UUID id, TipoCorreo tipo, String destinatario) {
        byte[] nonce = new byte[BYTES_NONCE];
        aleatorio.nextBytes(nonce);
        try {
            Cipher cifrador = cifrador(Cipher.ENCRYPT_MODE, nonce, id, tipo, destinatario);
            byte[] cifrado = cifrador.doFinal(claro);
            return ByteBuffer.allocate(1 + BYTES_NONCE + cifrado.length).put(VERSION).put(nonce).put(cifrado).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar un correo", e);
        }
    }

    /** @throws GeneralSecurityException si la clave no es la que lo cifró o la fila fue alterada */
    byte[] descifrar(byte[] guardado, UUID id, TipoCorreo tipo, String destinatario) throws GeneralSecurityException {
        if (guardado.length <= 1 + BYTES_NONCE || guardado[0] != VERSION) {
            throw new GeneralSecurityException("Formato de contenido cifrado desconocido");
        }
        byte[] nonce = Arrays.copyOfRange(guardado, 1, 1 + BYTES_NONCE);
        return cifrador(Cipher.DECRYPT_MODE, nonce, id, tipo, destinatario)
                .doFinal(guardado, 1 + BYTES_NONCE, guardado.length - 1 - BYTES_NONCE);
    }

    private Cipher cifrador(int modo, byte[] nonce, UUID id, TipoCorreo tipo, String destinatario)
            throws GeneralSecurityException {
        Cipher cifrador = Cipher.getInstance("AES/GCM/NoPadding");
        cifrador.init(modo, clave, new GCMParameterSpec(BITS_ETIQUETA, nonce));
        cifrador.updateAAD(("email_enviado|" + id + "|" + tipo + "|" + destinatario).getBytes(StandardCharsets.UTF_8));
        return cifrador;
    }
}
