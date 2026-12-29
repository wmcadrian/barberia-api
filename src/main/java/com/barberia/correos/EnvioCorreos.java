package com.barberia.correos;

/**
 * Punto de entrada del módulo correos para el resto de módulos: enviar un correo.
 *
 * Mientras no exista F1-09 (envío por Brevo), la única implementación es
 * {@link EnvioCorreosEnLog}, que no envía nada. F1-09 agregará la implementación con Brevo
 * sin cambiar a quienes usan esta interfaz.
 *
 * Quien llama no debe depender de que el envío sea síncrono ni de que salga bien: un fallo
 * se lanza como excepción y quien llama decide si lo registra o lo ignora.
 */
public interface EnvioCorreos {

    void enviar(CorreoSaliente correo);
}
