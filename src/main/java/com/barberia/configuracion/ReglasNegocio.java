package com.barberia.configuracion;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.ZoneId;

/**
 * Reglas vigentes del negocio (F1-06), para disponibilidad, reservas, pagos y cancelaciones.
 * Se obtiene con {@link ConfiguracionService#reglas()}; es una foto inmutable del momento de la lectura.
 *
 * @param zonaHoraria            zona del negocio (America/Lima)
 * @param intervaloInicioMin     cada cuántos minutos puede empezar una cita (9:00, 9:30...)
 * @param margenMin              minutos libres que deja cada cita después de terminar
 * @param anticipacionMin        minutos mínimos entre ahora y el inicio de una cita nueva
 * @param diasMaxAdelante        cuántos días hacia adelante se puede reservar
 * @param adelantoMonto          adelanto en soles (2 decimales)
 * @param minutosParaPagar       plazo del cliente para enviar el pago del adelanto
 * @param horasParaValidar       plazo del barbero para validar el pago
 * @param horasLimiteCancelar    el cliente puede cancelar hasta estas horas antes del inicio
 * @param toleranciaNoAsistioMin minutos de espera antes de marcar "no asistió"
 * @param maxCitasActivas        citas activas que puede tener un cliente a la vez
 */
public record ReglasNegocio(
        ZoneId zonaHoraria,
        int intervaloInicioMin,
        int margenMin,
        int anticipacionMin,
        int diasMaxAdelante,
        BigDecimal adelantoMonto,
        int minutosParaPagar,
        int horasParaValidar,
        int horasLimiteCancelar,
        int toleranciaNoAsistioMin,
        int maxCitasActivas) {

    public Duration intervaloInicio() {
        return Duration.ofMinutes(intervaloInicioMin);
    }

    public Duration margen() {
        return Duration.ofMinutes(margenMin);
    }

    public Duration anticipacion() {
        return Duration.ofMinutes(anticipacionMin);
    }

    public Duration plazoParaPagar() {
        return Duration.ofMinutes(minutosParaPagar);
    }

    public Duration plazoParaValidar() {
        return Duration.ofHours(horasParaValidar);
    }

    public Duration limiteCancelar() {
        return Duration.ofHours(horasLimiteCancelar);
    }

    public Duration toleranciaNoAsistio() {
        return Duration.ofMinutes(toleranciaNoAsistioMin);
    }
}
