package com.barberia.correos;

/**
 * Un correo ya compuesto, tal como se manda. Es lo que se guarda cifrado mientras está pendiente. Lleva un solo
 * cuerpo, HTML o texto (el otro es null): Brevo admite uno por petición.
 */
record MensajeCorreo(String asunto, String html, String texto) {

    /** Sin el contenido: puede llevar enlaces de un solo uso. */
    @Override
    public String toString() {
        return "MensajeCorreo[...]";
    }
}
