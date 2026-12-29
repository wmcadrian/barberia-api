package com.barberia.configuracion;

import com.barberia.auditoria.ValorAuditable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Lo que se guarda en la auditoría de cada cambio de configuración (F1-06). Son records propios,
 * separados de los DTOs de la API, para controlar qué queda guardado.
 */
final class ValoresAuditados {

    private ValoresAuditados() {
    }

    /** Reglas editables (la zona horaria es fija y no se audita). */
    record ReglasAuditadas(
            int intervaloInicioMin,
            int margenMin,
            int anticipacionMin,
            int diasMaxAdelante,
            BigDecimal adelantoMonto,
            int minutosParaPagar,
            int horasParaValidar,
            int horasLimiteCancelar,
            int toleranciaNoAsistioMin,
            int maxCitasActivas) implements ValorAuditable {

        static ReglasAuditadas de(ReglasNegocio r) {
            return new ReglasAuditadas(r.intervaloInicioMin(), r.margenMin(), r.anticipacionMin(), r.diasMaxAdelante(),
                    r.adelantoMonto(), r.minutosParaPagar(), r.horasParaValidar(), r.horasLimiteCancelar(),
                    r.toleranciaNoAsistioMin(), r.maxCitasActivas());
        }
    }

    /** Semana completa: días abiertos de lunes a domingo, horas {@code HH:mm}. */
    record HorarioAuditado(List<DiaAuditado> dias) implements ValorAuditable {

        static HorarioAuditado de(List<TramoHorario> tramos) {
            return new HorarioAuditado(tramos.stream()
                    .map(t -> new DiaAuditado(t.dia().getValue(), t.abre().format(ConfiguracionDtos.FORMATO_HORA),
                            t.cierra().format(ConfiguracionDtos.FORMATO_HORA)))
                    .toList());
        }
    }

    record DiaAuditado(int diaSemana, String abre, String cierra) {
    }

    record FeriadoAuditado(LocalDate fecha, String descripcion) implements ValorAuditable {

        static FeriadoAuditado de(Feriado f) {
            return new FeriadoAuditado(f.getFecha(), f.getDescripcion());
        }
    }
}
