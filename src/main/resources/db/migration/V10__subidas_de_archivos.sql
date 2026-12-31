-- =====================================================================
-- V10 · Subidas de archivos a R2 (historia F1-10)
-- Las imágenes viven en Cloudflare R2; aquí solo se anota qué objetos hay que borrar si nadie los usa:
-- - una subida pedida, desde que se entrega su URL. Así, aunque la API se caiga a medias, no queda ningún objeto
--   sin rastro (una captura de pago lleva datos del cliente);
-- - un archivo reemplazado o quitado (DESCARTADA), en la misma transacción que deja de usarlo.
-- La limpieza borra los objetos cuando pasa borrar_desde y después la fila. Una subida VINCULADA conserva su fila
-- hasta entonces, solo para borrar otra vez la zona temporal: su URL de subida pudo volver a usarse.
-- dueno: id de lo que recibirá el archivo (barbero o cita, según el tipo). Sin FK: depende del tipo.
-- La API usa la tabla con sus permisos normales (SELECT, INSERT, UPDATE, DELETE); no necesita otros.
-- =====================================================================
CREATE TABLE subida_archivo (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tipo              varchar(20)  NOT NULL CHECK (tipo IN ('FOTO_BARBERO', 'QR_YAPE', 'CAPTURA_PAGO')),
    estado            varchar(15)  NOT NULL CHECK (estado IN (
                          'PEDIDA', 'COMPROBANDO', 'CONFIRMADA', 'RECHAZADA', 'VINCULADA', 'DESCARTADA')),
    dueno             uuid,
    formato           varchar(10)  CHECK (formato IN ('JPEG', 'PNG', 'WEBP')),
    tamano            integer      CHECK (tamano BETWEEN 1 AND 5242880),
    clave_temporal    varchar(300) UNIQUE,
    clave_definitiva  varchar(300) NOT NULL,
    creada_en         timestamptz  NOT NULL DEFAULT now(),
    borrar_desde      timestamptz  NOT NULL,
    CONSTRAINT ck_subida_datos CHECK (estado = 'DESCARTADA' OR (dueno IS NOT NULL AND formato IS NOT NULL
        AND tamano IS NOT NULL AND clave_temporal IS NOT NULL))
);
CREATE INDEX ix_subida_borrar_desde ON subida_archivo (borrar_desde);
