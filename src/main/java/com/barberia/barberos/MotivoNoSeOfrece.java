package com.barberia.barberos;

/** Por qué un servicio no aparece al reservar en línea. Se da el primero que se cumpla, en este orden. */
public enum MotivoNoSeOfrece {
    /** El servicio está desactivado. */
    INACTIVO,
    /** Ningún barbero activo lo realiza. */
    SIN_BARBEROS,
    /** Lo realizan barberos activos, pero ninguno tiene Yape para recibir el adelanto (F2-02). */
    SIN_YAPE
}
