package com.barberia.barberos;

import static org.assertj.core.api.Assertions.assertThat;

import com.barberia.auditoria.CampoAuditado;
import com.barberia.auditoria.EntidadAuditada;
import com.barberia.auditoria.ValorAuditable;
import com.barberia.barberos.ValoresAuditados.BarberoAsignado;
import com.barberia.barberos.ValoresAuditados.ServicioAuditado;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** F2-01: cada clave que guardan los servicios en la auditoría tiene su etiqueta en el catálogo, y no sobra ninguna. */
class ValoresAuditadosCatalogoTest {

    @Test
    void cadaClaveGuardadaTieneEtiquetaYNoSobranCampos() {
        ServicioAuditado ejemplo = new ServicioAuditado("Corte", "Con tijera", 30, new BigDecimal("25.00"), true,
                List.of(new BarberoAsignado("Luis", UUID.randomUUID())));
        Set<String> claves = new LinkedHashSet<>();
        recogerClaves(JsonMapper.builder().build().valueToTree(ejemplo), claves);

        assertThat(EntidadAuditada.SERVICIO.campos()).extracting(CampoAuditado::clave).doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf(claves);
        assertThat(EntidadAuditada.SERVICIO.campos()).allSatisfy(c -> assertThat(c.etiqueta()).isNotBlank());
    }

    @Test
    void todosLosRecordsAuditadosEstanCubiertos() {
        assertThat(Arrays.stream(ValoresAuditados.class.getDeclaredClasses())
                .filter(ValorAuditable.class::isAssignableFrom)
                .map(Class::getSimpleName)).containsExactly("ServicioAuditado");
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
