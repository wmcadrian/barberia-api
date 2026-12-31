package com.barberia.archivos;

enum EstadoSubida {
    /** Se entregó la URL; falta confirmar. */
    PEDIDA,
    /** Una confirmación está en curso (o se quedó a medias al caerse la API). */
    COMPROBANDO,
    /** Comprobada y en su clave definitiva; falta que alguien la guarde. */
    CONFIRMADA,
    /** El archivo no era válido. */
    RECHAZADA,
    /** Su clave está guardada en otra tabla: el archivo definitivo ya no se toca. */
    VINCULADA,
    /** Un archivo que dejó de usarse y hay que borrar. */
    DESCARTADA
}
