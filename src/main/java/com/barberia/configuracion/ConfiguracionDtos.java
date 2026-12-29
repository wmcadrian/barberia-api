package com.barberia.configuracion;

import com.barberia.ZonaNegocio;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

/** Cuerpos de petición y respuesta de /api/admin/configuracion y /api/publico/configuracion (F1-06). */
public final class ConfiguracionDtos {

    static final String PATRON_HORA = "^([01]\\d|2[0-3]):[0-5]\\d$";
    static final DateTimeFormatter FORMATO_HORA = DateTimeFormatter.ofPattern("HH:mm");

    private ConfiguracionDtos() {
    }

    /** Todas las reglas editables (se reemplazan juntas). Límites explicados en el contrato de la historia. */
    public record ReglasRequest(
            @NotNull @ValoresPermitidos(valores = {5, 10, 15, 20, 30, 60, 120},
                    message = "debe ser 5, 10, 15, 20, 30, 60 o 120") Integer intervaloInicioMin,
            @NotNull @Min(0) @Max(60) Integer margenMin,
            @NotNull @Min(0) @Max(1440) Integer anticipacionMin,
            @NotNull @Min(1) @Max(365) Integer diasMaxAdelante,
            @NotNull @DecimalMin("0.00") @DecimalMax("500.00") @Digits(integer = 3, fraction = 2) BigDecimal adelantoMonto,
            @NotNull @Min(5) @Max(120) Integer minutosParaPagar,
            @NotNull @Min(1) @Max(48) Integer horasParaValidar,
            @NotNull @Min(0) @Max(168) Integer horasLimiteCancelar,
            @NotNull @Min(0) @Max(60) Integer toleranciaNoAsistioMin,
            @NotNull @Min(1) @Max(10) Integer maxCitasActivas) {

        /** Las reglas pedidas (ya validadas), con la zona fija del negocio. */
        ReglasNegocio aReglas() {
            return new ReglasNegocio(ZonaNegocio.ZONA, intervaloInicioMin, margenMin, anticipacionMin, diasMaxAdelante,
                    adelantoMonto, minutosParaPagar, horasParaValidar, horasLimiteCancelar, toleranciaNoAsistioMin,
                    maxCitasActivas);
        }
    }

    /** Reglas vigentes; {@code zonaHoraria} es solo de lectura. */
    public record ReglasResponse(
            String zonaHoraria,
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

        static ReglasResponse de(ReglasNegocio r) {
            return new ReglasResponse(r.zonaHoraria().getId(), r.intervaloInicioMin(), r.margenMin(),
                    r.anticipacionMin(), r.diasMaxAdelante(), r.adelantoMonto(), r.minutosParaPagar(),
                    r.horasParaValidar(), r.horasLimiteCancelar(), r.toleranciaNoAsistioMin(), r.maxCitasActivas());
        }
    }

    /** Un día abierto: {@code diaSemana} ISO (1 = lunes ... 7 = domingo), horas {@code HH:mm} de Lima. */
    @CierraDespuesDeAbre
    public record DiaHorario(
            @NotNull @Min(1) @Max(7) Integer diaSemana,
            @NotNull @Pattern(regexp = PATRON_HORA, message = "debe tener el formato HH:mm (00:00 a 23:59)") String abre,
            @NotNull @Pattern(regexp = PATRON_HORA, message = "debe tener el formato HH:mm (00:00 a 23:59)") String cierra) {

        static DiaHorario de(TramoHorario t) {
            return new DiaHorario(t.dia().getValue(), t.abre().format(FORMATO_HORA), t.cierra().format(FORMATO_HORA));
        }
    }

    /** Semana completa: solo los días abiertos; un día que no está en la lista queda cerrado. */
    public record HorarioRequest(
            @NotNull @Size(max = 7, message = "debe tener como máximo 7 días") @DiasSinRepetir
            List<@NotNull @Valid DiaHorario> dias) {
    }

    /** Días abiertos ordenados de lunes a domingo; los que faltan están cerrados. */
    public record HorarioResponse(List<DiaHorario> dias) {
    }

    public record FeriadoRequest(
            @NotNull LocalDate fecha,
            @NotBlank @Size(max = 120, message = "debe tener como máximo 120 caracteres") String descripcion) {
    }

    public record FeriadoResponse(UUID id, LocalDate fecha, String descripcion) {

        static FeriadoResponse de(Feriado f) {
            return new FeriadoResponse(f.getId(), f.getFecha(), f.getDescripcion());
        }
    }

    /**
     * Lo que necesita el frontend de reservas (sin sesión). Deja fuera las reglas internas de la
     * operación (margen entre citas y tolerancia de "no asistió").
     * {@code feriados}: de hoy hasta el último día reservable (hoy + diasMaxAdelante).
     */
    public record ConfiguracionPublicaResponse(
            String zonaHoraria,
            int intervaloInicioMin,
            int anticipacionMin,
            int diasMaxAdelante,
            BigDecimal adelantoMonto,
            int minutosParaPagar,
            int horasParaValidar,
            int horasLimiteCancelar,
            int maxCitasActivas,
            List<DiaHorario> horario,
            List<FeriadoResponse> feriados) {
    }

    /** Hora {@code HH:mm} o null si falta o no tiene el formato. */
    static LocalTime hora(String texto) {
        if (texto == null || !texto.matches(PATRON_HORA)) {
            return null;
        }
        try {
            return LocalTime.parse(texto, FORMATO_HORA);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
