package com.barberia.configuracion;

import com.barberia.ZonaNegocio;
import com.barberia.configuracion.ConfiguracionDtos.ConfiguracionPublicaResponse;
import com.barberia.configuracion.ConfiguracionDtos.DiaHorario;
import com.barberia.configuracion.ConfiguracionDtos.FeriadoResponse;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * F1-06: lectura de la configuración del negocio. Es lo que usan los demás módulos
 * (disponibilidad, reservas, pagos, cancelaciones) y el endpoint público.
 */
@Service
public class ConfiguracionService {

    /** Máximo de días que se pueden pedir a {@link #horariosEntre} de una vez. */
    static final int MAX_DIAS_RANGO = 366;

    private final SedeRepository sedes;
    private final HorarioAperturaRepository horarios;
    private final FeriadoRepository feriados;
    private final Clock reloj;

    @Autowired
    public ConfiguracionService(SedeRepository sedes, HorarioAperturaRepository horarios, FeriadoRepository feriados) {
        this(sedes, horarios, feriados, Clock.systemUTC());
    }

    /** Para pruebas: reloj fijo. La fecha de hoy se calcula siempre en la zona del negocio. */
    ConfiguracionService(SedeRepository sedes, HorarioAperturaRepository horarios, FeriadoRepository feriados,
                         Clock reloj) {
        this.sedes = sedes;
        this.horarios = horarios;
        this.feriados = feriados;
        this.reloj = reloj;
    }

    /** Reglas vigentes (foto inmutable). */
    @Transactional(readOnly = true)
    public ReglasNegocio reglas() {
        return sede().reglas();
    }

    /** Fecha de hoy en Lima. */
    public LocalDate hoy() {
        return LocalDate.ofInstant(reloj.instant(), ZonaNegocio.ZONA);
    }

    /** Días abiertos de la semana, de lunes a domingo (los que faltan están cerrados). */
    @Transactional(readOnly = true)
    public List<TramoHorario> horarioSemanal() {
        return horarios.findBySedeIdOrderByDiaSemana(sede().getId()).stream().map(HorarioApertura::tramo).toList();
    }

    /** Horario de esa fecha; vacío si ese día de la semana está cerrado o es feriado. */
    @Transactional(readOnly = true)
    public Optional<TramoHorario> horarioDelDia(LocalDate fecha) {
        if (esFeriado(fecha)) {
            return Optional.empty();
        }
        return horarioSemanal().stream().filter(t -> t.dia() == fecha.getDayOfWeek()).findFirst();
    }

    /**
     * Fechas abiertas entre {@code desde} y {@code hasta} (ambas incluidas), en orden, con su horario.
     * Quedan fuera los feriados y los días de la semana sin horario. Lee el horario y los feriados una
     * sola vez (para calcular disponibilidad de muchos días). Máximo {@value #MAX_DIAS_RANGO} días.
     */
    @Transactional(readOnly = true)
    public List<DiaAbierto> horariosEntre(LocalDate desde, LocalDate hasta) {
        if (desde == null || hasta == null || hasta.isBefore(desde)) {
            throw new IllegalArgumentException("El rango de fechas no es válido");
        }
        if (ChronoUnit.DAYS.between(desde, hasta) >= MAX_DIAS_RANGO) {
            throw new IllegalArgumentException("El rango de fechas es de más de " + MAX_DIAS_RANGO + " días");
        }
        Sede sede = sede();
        Map<DayOfWeek, TramoHorario> semana = new EnumMap<>(DayOfWeek.class);
        horarios.findBySedeIdOrderByDiaSemana(sede.getId()).forEach(h -> semana.put(h.getDia(), h.tramo()));
        Set<LocalDate> cerrados = new HashSet<>();
        feriados.findBySedeIdAndFechaBetweenOrderByFecha(sede.getId(), desde, hasta)
                .forEach(f -> cerrados.add(f.getFecha()));

        List<DiaAbierto> abiertos = new ArrayList<>();
        for (LocalDate fecha = desde; !fecha.isAfter(hasta); fecha = fecha.plusDays(1)) {
            TramoHorario tramo = semana.get(fecha.getDayOfWeek());
            if (tramo != null && !cerrados.contains(fecha)) {
                abiertos.add(new DiaAbierto(fecha, tramo.abre(), tramo.cierra()));
            }
        }
        return abiertos;
    }

    @Transactional(readOnly = true)
    public boolean esFeriado(LocalDate fecha) {
        return feriados.existsBySedeIdAndFecha(sede().getId(), fecha);
    }

    /** Feriados entre las dos fechas (ambas incluidas), por fecha. */
    @Transactional(readOnly = true)
    public List<FeriadoResponse> feriadosEntre(LocalDate desde, LocalDate hasta) {
        return feriados.findBySedeIdAndFechaBetweenOrderByFecha(sede().getId(), desde, hasta).stream()
                .map(FeriadoResponse::de).toList();
    }

    /** Para el frontend de reservas: reglas públicas, horario y feriados hasta el último día reservable. */
    @Transactional(readOnly = true)
    public ConfiguracionPublicaResponse publica() {
        ReglasNegocio r = reglas();
        LocalDate hoy = hoy();
        return new ConfiguracionPublicaResponse(r.zonaHoraria().getId(), r.intervaloInicioMin(), r.anticipacionMin(),
                r.diasMaxAdelante(), r.adelantoMonto(), r.minutosParaPagar(), r.horasParaValidar(),
                r.horasLimiteCancelar(), r.maxCitasActivas(),
                horarioSemanal().stream().map(DiaHorario::de).toList(),
                feriadosEntre(hoy, hoy.plusDays(r.diasMaxAdelante())));
    }

    /** Id de la sede única, para los módulos que guardan datos de ella. */
    @Transactional(readOnly = true)
    public UUID sedeId() {
        return sede().getId();
    }

    Sede sede() {
        return sedes.unica().orElseThrow(() -> new IllegalStateException("No existe la sede (la crea la migración V6)"));
    }
}
