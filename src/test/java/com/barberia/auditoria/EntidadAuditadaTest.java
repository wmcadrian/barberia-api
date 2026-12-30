package com.barberia.auditoria;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Los códigos del catálogo caben en la columna y las etiquetas no están vacías. */
class EntidadAuditadaTest {

    @Test
    void codigosYEtiquetasDelCatalogoSonValidos() {
        assertThat(EntidadAuditada.values()).allSatisfy(e -> {
            assertThat(e.name().length()).isLessThanOrEqualTo(AuditoriaService.MAX_ENTIDAD);
            assertThat(e.etiqueta()).isNotBlank();
        });
        assertThat(AccionAuditoria.values()).allSatisfy(a -> {
            assertThat(a.name().length()).isLessThanOrEqualTo(40);
            assertThat(a.etiqueta()).isNotBlank();
        });
        assertThat(Arrays.stream(EntidadAuditada.values()).map(EntidadAuditada::etiqueta)).doesNotHaveDuplicates();
    }
}
