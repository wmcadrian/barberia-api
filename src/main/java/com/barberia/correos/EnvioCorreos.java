package com.barberia.correos;

import java.time.Instant;

/**
 * Punto de entrada del módulo correos para el resto de módulos.
 *
 * El envío es diferido (F1-09): el correo queda guardado, cifrado, en la transacción de quien llama y
 * {@link EnvioPendientes} lo manda después por Brevo, con reintentos. Si la transacción se revierte, no sale; si se
 * confirma, no se pierde aunque la API se reinicie.
 *
 * Todos los métodos exigen una transacción abierta.
 */
public interface EnvioCorreos {

    void enviar(CorreoSaliente correo);

    /**
     * Correos de ese tipo creados desde ese momento que gastan (o van a gastar) cupo del proveedor: los enviados,
     * los pendientes y los que se intentaron sin éxito, porque pudieron llegar a salir. No cuentan los que se
     * descartaron o vencieron sin un solo intento, ni los que el proveedor rechazó a la primera.
     */
    long contarDesde(TipoCorreo tipo, Instant desde);

    /** Igual, solo los de un destinatario. */
    long contarDesde(TipoCorreo tipo, String destinatario, Instant desde);

    /**
     * Descarta los correos de ese tipo y destinatario que aún no han salido, porque lo que dicen dejó de valer
     * (por ejemplo, un enlace invalidado). No alcanza a uno que se esté enviando en ese mismo instante.
     *
     * @return cuántos se descartaron
     */
    int descartarPendientes(TipoCorreo tipo, String destinatario);
}
