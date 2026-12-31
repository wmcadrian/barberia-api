package com.barberia.archivos;

/** Para qué es una imagen. Decide el prefijo de su clave en el almacenamiento. */
public enum TipoArchivo {

    /** {@code barbero.foto_key}. Dueño de la subida: el id del barbero. */
    FOTO_BARBERO("fotos/", "foto"),
    /** {@code barbero.yape_qr_key}. Dueño de la subida: el id del barbero. */
    QR_YAPE("qr/", "qr-yape"),
    /** {@code pago_adelanto.captura_key}. Dueño de la subida: el id de la cita. Solo la ven su barbero y el admin. */
    CAPTURA_PAGO("capturas/", "captura");

    private final String prefijo;
    private final String nombreVisible;

    TipoArchivo(String prefijo, String nombreVisible) {
        this.prefijo = prefijo;
        this.nombreVisible = nombreVisible;
    }

    String prefijo() {
        return prefijo;
    }

    /** Nombre genérico, sin extensión, con el que el navegador guarda el archivo. */
    String nombreVisible() {
        return nombreVisible;
    }
}
