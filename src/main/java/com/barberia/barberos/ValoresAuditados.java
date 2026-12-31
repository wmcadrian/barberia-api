package com.barberia.barberos;

import com.barberia.auditoria.ValorAuditable;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Lo que este módulo guarda en la auditoría (F2-01). Son records propios, separados de los DTOs de la API,
 * para controlar qué queda guardado.
 */
final class ValoresAuditados {

    private ValoresAuditados() {
    }

    record ServicioAuditado(String nombre, String descripcion, int duracionMin, BigDecimal precio, boolean activo,
                            List<BarberoAsignado> barberos) implements ValorAuditable {

        static ServicioAuditado de(Servicio s) {
            return new ServicioAuditado(s.getNombre(), s.getDescripcion(), s.getDuracionMin(), s.getPrecio(),
                    s.isActivo(), s.barberosPorNombre().stream()
                            .map(b -> new BarberoAsignado(b.getNombre(), b.getId())).toList());
        }
    }

    /** Con el id, porque dos barberos pueden llamarse igual. */
    record BarberoAsignado(String barbero, UUID barberoId) {
    }
}
