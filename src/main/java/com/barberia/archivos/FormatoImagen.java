package com.barberia.archivos;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** Formatos admitidos. El de verdad se reconoce por los primeros bytes, no por lo que declare quien sube. */
enum FormatoImagen {
    JPEG("image/jpeg", ".jpg"),
    PNG("image/png", ".png"),
    WEBP("image/webp", ".webp");

    /** Bytes del comienzo que hacen falta para reconocer cualquiera de ellos. */
    static final int BYTES_FIRMA = 12;

    private static final byte[] FIRMA_JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] FIRMA_PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final Set<String> TIPOS_HEIC =
            Set.of("image/heic", "image/heif", "image/heic-sequence", "image/heif-sequence");
    private static final Set<String> MARCAS_HEIC =
            Set.of("heic", "heix", "heim", "heis", "hevc", "hevx", "hevm", "hevs", "mif1", "msf1");

    private final String tipoContenido;
    private final String extension;

    FormatoImagen(String tipoContenido, String extension) {
        this.tipoContenido = tipoContenido;
        this.extension = extension;
    }

    String tipoContenido() {
        return tipoContenido;
    }

    /** Con el punto. */
    String extension() {
        return extension;
    }

    static Optional<FormatoImagen> declarado(String tipoContenido) {
        return Arrays.stream(values()).filter(f -> f.tipoContenido.equals(normalizar(tipoContenido))).findFirst();
    }

    static boolean esTipoHeic(String tipoContenido) {
        return TIPOS_HEIC.contains(normalizar(tipoContenido));
    }

    static Optional<FormatoImagen> detectar(byte[] inicio) {
        if (empiezaPor(inicio, FIRMA_JPEG)) {
            return Optional.of(JPEG);
        }
        if (empiezaPor(inicio, FIRMA_PNG)) {
            return Optional.of(PNG);
        }
        return "RIFF".equals(texto(inicio, 0)) && "WEBP".equals(texto(inicio, 8)) ? Optional.of(WEBP) : Optional.empty();
    }

    static boolean pareceHeic(byte[] inicio) {
        return "ftyp".equals(texto(inicio, 4)) && MARCAS_HEIC.contains(texto(inicio, 8));
    }

    private static boolean empiezaPor(byte[] bytes, byte[] firma) {
        return bytes.length >= firma.length && Arrays.equals(bytes, 0, firma.length, firma, 0, firma.length);
    }

    private static String texto(byte[] bytes, int desde) {
        return bytes.length < desde + 4 ? "" : new String(bytes, desde, 4, StandardCharsets.ISO_8859_1);
    }

    private static String normalizar(String tipoContenido) {
        return tipoContenido == null ? "" : tipoContenido.strip().toLowerCase(Locale.ROOT);
    }
}
