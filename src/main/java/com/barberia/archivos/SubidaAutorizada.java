package com.barberia.archivos;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Permiso para subir una imagen: el navegador hace {@code metodo} a {@code url} con el archivo como cuerpo y
 * exactamente esas {@code cabeceras} (Content-Length la pone él), y después pide confirmar con el {@code id}.
 */
public record SubidaAutorizada(UUID id, String url, String metodo, Map<String, String> cabeceras, Instant venceEn) {

    /** Sin la URL: quien la tenga puede subir el archivo, así que no debe acabar en un log. */
    @Override
    public String toString() {
        return "SubidaAutorizada[id=" + id + ", venceEn=" + venceEn + "]";
    }
}
