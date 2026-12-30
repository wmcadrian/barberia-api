package com.barberia.auditoria;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Un campo de los valores guardados de una entidad auditada, con su etiqueta en español para la
 * pantalla del admin. {@code clave} es el nombre del campo en el JSON de {@code valorAnterior} /
 * {@code valorNuevo} (también los de objetos anidados, p. ej. {@code diaSemana} dentro de {@code dias}).
 *
 * @param valores solo en campos enumerables: valor guardado (como texto) → etiqueta, en orden. Null en los demás
 *                (y entonces no sale en el JSON).
 */
public record CampoAuditado(String clave, String etiqueta,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, String> valores) {

    public CampoAuditado {
        valores = valores == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(valores));
    }

    static CampoAuditado de(String clave, String etiqueta) {
        return new CampoAuditado(clave, etiqueta, null);
    }

    static CampoAuditado enumerable(String clave, String etiqueta, Map<String, String> valores) {
        return new CampoAuditado(clave, etiqueta, valores);
    }
}
