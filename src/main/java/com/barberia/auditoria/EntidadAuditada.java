package com.barberia.auditoria;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Catálogo de las entidades que se auditan, con su etiqueta en español y la de cada campo de sus
 * valores guardados, para la pantalla del admin ({@code GET /api/admin/auditoria/catalogo}). El código
 * es el valor que cada módulo pasa como {@code entidad} a {@link AuditoriaService#registrar}.
 *
 * Cada historia que empiece a auditar algo nuevo (citas, pagos, servicios, horarios de barbero)
 * añade aquí su constante con sus campos: uno por cada clave del JSON de su {@link ValorAuditable}
 * (también las de objetos anidados), con la unidad en la etiqueta si la tiene y, si el campo es
 * enumerable, sus valores. Una prueba del módulo dueño comprueba que no falte ninguna clave.
 * Los códigos ya guardados no se renombran.
 */
public enum EntidadAuditada {
    REGLAS_NEGOCIO("Reglas del negocio", List.of(
            CampoAuditado.de("intervaloInicioMin", "Intervalo entre inicios (min)"),
            CampoAuditado.de("margenMin", "Margen entre citas (min)"),
            CampoAuditado.de("anticipacionMin", "Anticipación mínima para reservar (min)"),
            CampoAuditado.de("diasMaxAdelante", "Máximo de días por adelantado (días)"),
            CampoAuditado.de("adelantoMonto", "Adelanto (S/)"),
            CampoAuditado.de("minutosParaPagar", "Tiempo para pagar el adelanto (min)"),
            CampoAuditado.de("horasParaValidar", "Tiempo para validar el pago (h)"),
            CampoAuditado.de("horasLimiteCancelar", "Límite para cancelar antes de la cita (h)"),
            CampoAuditado.de("toleranciaNoAsistioMin", "Tolerancia antes de \"No asistió\" (min)"),
            CampoAuditado.de("maxCitasActivas", "Máximo de citas activas por cliente"))),
    HORARIO_APERTURA("Horario de apertura", List.of(
            CampoAuditado.de("dias", "Días"),
            CampoAuditado.enumerable("diaSemana", "Día", Valores.DIAS_SEMANA),
            CampoAuditado.de("abre", "Abre"),
            CampoAuditado.de("cierra", "Cierra"))),
    FERIADO("Feriado", List.of(
            CampoAuditado.de("fecha", "Fecha"),
            CampoAuditado.de("descripcion", "Descripción"))),
    SERVICIO("Servicio", List.of(
            CampoAuditado.de("nombre", "Nombre"),
            CampoAuditado.de("descripcion", "Descripción"),
            CampoAuditado.de("duracionMin", "Duración (min)"),
            CampoAuditado.de("precio", "Precio (S/)"),
            CampoAuditado.enumerable("activo", "Activo", Valores.SI_NO),
            CampoAuditado.de("barberos", "Barberos que lo realizan"),
            CampoAuditado.de("barbero", "Barbero"),
            CampoAuditado.de("barberoId", "Id del barbero")));

    private final String etiqueta;
    private final List<CampoAuditado> campos;

    EntidadAuditada(String etiqueta, List<CampoAuditado> campos) {
        this.etiqueta = etiqueta;
        this.campos = List.copyOf(campos);
    }

    public String etiqueta() {
        return etiqueta;
    }

    /** Campos de los valores guardados, en el orden en que se muestran. */
    public List<CampoAuditado> campos() {
        return campos;
    }

    /** Etiqueta de un código guardado; si no está en el catálogo (p. ej. pruebas), el propio código. */
    static String etiquetaDe(String codigo) {
        return Arrays.stream(values())
                .filter(e -> e.name().equals(codigo))
                .map(EntidadAuditada::etiqueta)
                .findFirst()
                .orElse(codigo);
    }

    /** Valores de los campos enumerables (las claves son el valor guardado, como texto). */
    private static final class Valores {

        /** ISO-8601, como {@code DayOfWeek.getValue()}: 1 = lunes … 7 = domingo. */
        static final Map<String, String> DIAS_SEMANA = diasSemana();

        static final Map<String, String> SI_NO = siNo();

        private static Map<String, String> siNo() {
            Map<String, String> valores = new LinkedHashMap<>();
            valores.put("true", "Sí");
            valores.put("false", "No");
            return valores;
        }

        private static Map<String, String> diasSemana() {
            Map<String, String> dias = new LinkedHashMap<>();
            String[] nombres = {"Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo"};
            for (int i = 0; i < nombres.length; i++) {
                dias.put(String.valueOf(i + 1), nombres[i]);
            }
            return dias;
        }
    }
}
