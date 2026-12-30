package com.barberia.configuracion;

import com.barberia.auditoria.AccionAuditoria;
import com.barberia.auditoria.Actor;
import com.barberia.auditoria.AuditoriaService;
import com.barberia.auditoria.EntidadAuditada;
import com.barberia.configuracion.ConfiguracionDtos.DiaHorario;
import com.barberia.configuracion.ConfiguracionDtos.FeriadoRequest;
import com.barberia.configuracion.ConfiguracionDtos.FeriadoResponse;
import com.barberia.configuracion.ConfiguracionDtos.HorarioRequest;
import com.barberia.configuracion.ConfiguracionDtos.HorarioResponse;
import com.barberia.configuracion.ConfiguracionDtos.ReglasRequest;
import com.barberia.configuracion.ConfiguracionDtos.ReglasResponse;
import com.barberia.configuracion.ValoresAuditados.FeriadoAuditado;
import com.barberia.configuracion.ValoresAuditados.HorarioAuditado;
import com.barberia.configuracion.ValoresAuditados.ReglasAuditadas;
import com.barberia.seguridad.CuentaService;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * F1-06: cambios del admin en reglas, horario de apertura y feriados. Cada cambio bloquea la fila
 * de la sede (los cambios van de uno en uno) y deja su registro de auditoría en la misma transacción.
 * Si un cambio no altera nada, no se audita.
 */
@Service
public class ConfiguracionAdminService {

    static final String ENTIDAD_REGLAS = EntidadAuditada.REGLAS_NEGOCIO.name();
    static final String ENTIDAD_HORARIO = EntidadAuditada.HORARIO_APERTURA.name();
    static final String ENTIDAD_FERIADO = EntidadAuditada.FERIADO.name();
    /** Un feriado se puede registrar hasta 2 años adelante (evita errores de tipeo en el año). */
    static final int MAX_ANIOS_FERIADO = 2;
    /** La lista de feriados del admin mira como mucho 1 año hacia atrás. */
    static final int MAX_ANIOS_LISTA_ATRAS = 1;

    static final String FERIADO_PASADO = "La fecha del feriado no puede estar en el pasado";
    static final String FERIADO_MUY_LEJANO = "La fecha del feriado no puede ser de más de 2 años en el futuro";
    static final String FERIADO_REPETIDO = "Ya hay un feriado registrado para esa fecha";
    static final String FERIADO_NO_EXISTE = "El feriado no existe";
    static final String FERIADO_YA_PASO = "No se puede borrar un feriado que ya pasó";
    static final String FERIADO_SIN_DESCRIPCION = "La descripción del feriado es obligatoria";
    static final String DESDE_MUY_ANTIGUO = "La fecha 'desde' no puede ser de hace más de un año";

    /** Espacios al inicio o al final, incluidos los de Unicode que {@code String.strip()} no quita (p. ej. U+00A0). */
    private static final Pattern ESPACIOS_EXTREMOS = Pattern.compile("^[\\s\\p{Z}]+|[\\s\\p{Z}]+$");

    private final SedeRepository sedes;
    private final HorarioAperturaRepository horarios;
    private final FeriadoRepository feriados;
    private final ConfiguracionService lectura;
    private final AuditoriaService auditoria;
    private final CuentaService cuentas;

    public ConfiguracionAdminService(SedeRepository sedes, HorarioAperturaRepository horarios,
                                     FeriadoRepository feriados, ConfiguracionService lectura,
                                     AuditoriaService auditoria, CuentaService cuentas) {
        this.sedes = sedes;
        this.horarios = horarios;
        this.feriados = feriados;
        this.lectura = lectura;
        this.auditoria = auditoria;
        this.cuentas = cuentas;
    }

    // --- reglas ---

    @Transactional(readOnly = true)
    public ReglasResponse reglas() {
        return ReglasResponse.de(lectura.reglas());
    }

    @Transactional
    public ReglasResponse cambiarReglas(UUID usuarioId, ReglasRequest req) {
        Sede sede = bloquearSede();
        ReglasAuditadas antes = ReglasAuditadas.de(sede.reglas());
        sede.cambiarReglas(req.aReglas());
        ReglasNegocio vigentes = sede.reglas();
        ReglasAuditadas despues = ReglasAuditadas.de(vigentes);
        if (!antes.equals(despues)) {
            auditoria.registrar(actor(usuarioId), ENTIDAD_REGLAS, sede.getId().toString(),
                    AccionAuditoria.ACTUALIZAR, antes, despues);
        }
        return ReglasResponse.de(vigentes);
    }

    // --- horario semanal ---

    @Transactional(readOnly = true)
    public HorarioResponse horario() {
        return new HorarioResponse(lectura.horarioSemanal().stream().map(DiaHorario::de).toList());
    }

    /** Reemplaza la semana completa: los días que no vienen quedan cerrados. */
    @Transactional
    public HorarioResponse reemplazarHorario(UUID usuarioId, HorarioRequest req) {
        Sede sede = bloquearSede();
        List<HorarioApertura> actuales = horarios.findBySedeIdOrderByDiaSemana(sede.getId());
        HorarioAuditado antes = HorarioAuditado.de(actuales.stream().map(HorarioApertura::tramo).toList());

        Map<DayOfWeek, DiaHorario> pedidos = req.dias().stream()
                .collect(Collectors.toMap(d -> DayOfWeek.of(d.diaSemana()), Function.identity()));
        List<HorarioApertura> quitados = new ArrayList<>();
        for (HorarioApertura actual : actuales) {
            DiaHorario pedido = pedidos.remove(actual.getDia());
            if (pedido == null) {
                quitados.add(actual);
            } else {
                actual.cambiarHoras(ConfiguracionDtos.hora(pedido.abre()), ConfiguracionDtos.hora(pedido.cierra()));
            }
        }
        horarios.deleteAll(quitados);
        // Quedan solo los días nuevos (no tenían fila): no chocan con UNIQUE (sede_id, dia_semana).
        pedidos.forEach((dia, pedido) -> horarios.save(new HorarioApertura(sede.getId(), dia,
                ConfiguracionDtos.hora(pedido.abre()), ConfiguracionDtos.hora(pedido.cierra()))));

        List<TramoHorario> nuevos = req.dias().stream()
                .map(d -> new TramoHorario(DayOfWeek.of(d.diaSemana()), ConfiguracionDtos.hora(d.abre()),
                        ConfiguracionDtos.hora(d.cierra())))
                .sorted(Comparator.comparing(TramoHorario::dia))
                .toList();
        HorarioAuditado despues = HorarioAuditado.de(nuevos);
        if (!antes.equals(despues)) {
            auditoria.registrar(actor(usuarioId), ENTIDAD_HORARIO, sede.getId().toString(),
                    AccionAuditoria.ACTUALIZAR, antes, despues);
        }
        return new HorarioResponse(nuevos.stream().map(DiaHorario::de).toList());
    }

    // --- feriados ---

    /** Feriados desde esa fecha (por defecto, hoy en Lima; como mucho 1 año atrás), ordenados por fecha. */
    @Transactional(readOnly = true)
    public List<FeriadoResponse> feriados(LocalDate desde) {
        LocalDate hoy = lectura.hoy();
        LocalDate inicio = desde != null ? desde : hoy;
        if (inicio.isBefore(hoy.minusYears(MAX_ANIOS_LISTA_ATRAS))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, DESDE_MUY_ANTIGUO);
        }
        return feriados.findBySedeIdAndFechaGreaterThanEqualOrderByFecha(lectura.sede().getId(), inicio).stream()
                .map(FeriadoResponse::de).toList();
    }

    @Transactional
    public FeriadoResponse crearFeriado(UUID usuarioId, FeriadoRequest req) {
        String descripcion = sinEspaciosExtremos(req.descripcion());
        if (descripcion.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, FERIADO_SIN_DESCRIPCION);
        }
        Sede sede = bloquearSede();
        LocalDate hoy = lectura.hoy();
        if (req.fecha().isBefore(hoy)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, FERIADO_PASADO);
        }
        if (req.fecha().isAfter(hoy.plusYears(MAX_ANIOS_FERIADO))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, FERIADO_MUY_LEJANO);
        }
        if (feriados.existsBySedeIdAndFecha(sede.getId(), req.fecha())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, FERIADO_REPETIDO);
        }
        Feriado feriado;
        try {
            feriado = feriados.saveAndFlush(new Feriado(sede.getId(), req.fecha(), descripcion));
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, FERIADO_REPETIDO);
        }
        auditoria.registrar(actor(usuarioId), ENTIDAD_FERIADO, feriado.getId().toString(),
                AccionAuditoria.CREAR, null, FeriadoAuditado.de(feriado));
        return FeriadoResponse.de(feriado);
    }

    @Transactional
    public void borrarFeriado(UUID usuarioId, UUID id) {
        bloquearSede();
        Feriado feriado = feriados.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, FERIADO_NO_EXISTE));
        if (feriado.getFecha().isBefore(lectura.hoy())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, FERIADO_YA_PASO);
        }
        FeriadoAuditado anterior = FeriadoAuditado.de(feriado);
        feriados.delete(feriado);
        auditoria.registrar(actor(usuarioId), ENTIDAD_FERIADO, feriado.getId().toString(),
                AccionAuditoria.BORRAR, anterior, null);
    }

    static String sinEspaciosExtremos(String texto) {
        return ESPACIOS_EXTREMOS.matcher(texto).replaceAll("");
    }

    private Sede bloquearSede() {
        return sedes.unicaParaActualizar()
                .orElseThrow(() -> new IllegalStateException("No existe la sede (la crea la migración V6)"));
    }

    private Actor actor(UUID usuarioId) {
        return Actor.usuario(usuarioId, cuentas.nombreVisible(usuarioId));
    }
}
