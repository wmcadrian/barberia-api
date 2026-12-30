package com.barberia.configuracion;

import static org.assertj.core.api.Assertions.assertThat;

import com.barberia.auditoria.CampoAuditado;
import com.barberia.auditoria.EntidadAuditada;
import com.barberia.auditoria.ValorAuditable;
import com.barberia.configuracion.ValoresAuditados.DiaAuditado;
import com.barberia.configuracion.ValoresAuditados.FeriadoAuditado;
import com.barberia.configuracion.ValoresAuditados.HorarioAuditado;
import com.barberia.configuracion.ValoresAuditados.ReglasAuditadas;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F1-07: cada clave del JSON que guarda la configuración en la auditoría tiene su etiqueta en el
 * catálogo ({@link EntidadAuditada}) y el catálogo no tiene campos que ya no existan. Si se añade un
 * campo a un record de {@link ValoresAuditados}, esta prueba falla hasta ponerle etiqueta.
 */
class ValoresAuditadosCatalogoTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Un ejemplo de cada record auditado, con la entidad con que se registra. */
    private static final Map<Class<? extends ValorAuditable>, Ejemplo> EJEMPLOS = Map.of(
            ReglasAuditadas.class, new Ejemplo(EntidadAuditada.REGLAS_NEGOCIO,
                    new ReglasAuditadas(30, 10, 60, 30, new BigDecimal("10.00"), 20, 2, 24, 15, 2)),
            HorarioAuditado.class, new Ejemplo(EntidadAuditada.HORARIO_APERTURA,
                    new HorarioAuditado(List.of(new DiaAuditado(1, "09:00", "18:00")))),
            FeriadoAuditado.class, new Ejemplo(EntidadAuditada.FERIADO,
                    new FeriadoAuditado(LocalDate.of(2026, 7, 28), "Fiestas Patrias")));

    record Ejemplo(EntidadAuditada entidad, ValorAuditable valor) {
    }

    @Test
    void cadaClaveGuardadaTieneEtiquetaYNoSobranCampos() {
        EJEMPLOS.values().forEach(ejemplo -> {
            Set<String> claves = new LinkedHashSet<>();
            recogerClaves(JSON.valueToTree(ejemplo.valor()), claves);
            List<String> catalogo = ejemplo.entidad().campos().stream().map(CampoAuditado::clave).toList();

            assertThat(catalogo).as(ejemplo.entidad().name()).doesNotHaveDuplicates()
                    .containsExactlyInAnyOrderElementsOf(claves);
            assertThat(ejemplo.entidad().campos()).allSatisfy(c -> assertThat(c.etiqueta()).isNotBlank());
        });
    }

    @Test
    void todosLosRecordsAuditadosEstanCubiertos() {
        assertThat(Arrays.stream(ValoresAuditados.class.getDeclaredClasses())
                .filter(ValorAuditable.class::isAssignableFrom))
                .containsExactlyInAnyOrderElementsOf(EJEMPLOS.keySet());
    }

    @Test
    void elDiaDeLaSemanaTieneLosSieteValoresIso() {
        CampoAuditado dia = EntidadAuditada.HORARIO_APERTURA.campos().stream()
                .filter(c -> c.clave().equals("diaSemana")).findFirst().orElseThrow();
        assertThat(dia.valores().keySet())
                .containsExactlyElementsOf(IntStream.rangeClosed(1, 7).mapToObj(String::valueOf).toList());
        assertThat(dia.valores().get(String.valueOf(java.time.DayOfWeek.SUNDAY.getValue()))).isEqualTo("Domingo");
    }

    private static void recogerClaves(JsonNode nodo, Set<String> claves) {
        if (nodo.isObject()) {
            nodo.properties().forEach(e -> {
                claves.add(e.getKey());
                recogerClaves(e.getValue(), claves);
            });
        } else if (nodo.isArray()) {
            nodo.forEach(hijo -> recogerClaves(hijo, claves));
        }
    }
}
