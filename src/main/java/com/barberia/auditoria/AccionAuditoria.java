package com.barberia.auditoria;

/**
 * Tipo de acción registrada. Las historias de citas y pagos añadirán las suyas (p. ej. CANCELAR,
 * VALIDAR_PAGO): cada constante lleva su etiqueta en español, que se muestra en la pantalla de
 * auditoría ({@code GET /api/admin/auditoria/catalogo}). El nombre de la constante se guarda en la
 * columna {@code accion} (máximo 40 caracteres): no renombrar las que ya existen.
 */
public enum AccionAuditoria {
    CREAR("Creación"),
    ACTUALIZAR("Modificación"),
    BORRAR("Eliminación");

    private final String etiqueta;

    AccionAuditoria(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String etiqueta() {
        return etiqueta;
    }
}
