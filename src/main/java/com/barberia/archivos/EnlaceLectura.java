package com.barberia.archivos;

import java.time.Instant;

/** URL para ver una imagen, sin sesión, hasta {@code venceEn}. */
public record EnlaceLectura(String url, Instant venceEn) {

    /** Sin la URL: quien la tenga puede ver el archivo, así que no debe acabar en un log. */
    @Override
    public String toString() {
        return "EnlaceLectura[venceEn=" + venceEn + "]";
    }
}
