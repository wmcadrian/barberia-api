package com.barberia.archivos;

/** Fallo del almacenamiento o de la red. El mensaje es seguro para el log: sin claves, URLs ni excepción original. */
class AlmacenNoDisponibleException extends RuntimeException {

    AlmacenNoDisponibleException(String motivo) {
        super(motivo);
    }
}
