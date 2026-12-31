-- =====================================================================
-- V9 · Cola de correos con reintentos (historia F1-09)
-- email_enviado pasa a ser a la vez el registro de envíos y la cola de pendientes:
-- - contenido: asunto y cuerpo, cifrados por la API (AES-256-GCM, clave CORREOS_CLAVE_CIFRADO). Solo existe
--   mientras el correo está PENDIENTE: al enviarse o darse por fallido se borra. Las copias de seguridad
--   incluyen los pendientes, por eso nunca se guarda en claro.
-- - proximo_intento_en: desde cuándo se puede intentar. Al tomar un correo se adelanta unos minutos: si el
--   proceso muere a medias, el correo vuelve a estar disponible solo.
-- - vence_en: fecha límite; pasada, ya no se envía.
-- - id: es además la clave de idempotencia que se manda a Brevo.
-- La API usa la tabla con sus permisos normales (SELECT, INSERT, UPDATE, DELETE); no necesita otros.
-- =====================================================================
ALTER TABLE email_enviado
    ADD COLUMN contenido          bytea,
    ADD COLUMN proximo_intento_en timestamptz,
    ADD COLUMN vence_en           timestamptz;

-- Ninguna versión anterior escribía aquí; si hubiera un pendiente, no tiene contenido y no se puede enviar.
UPDATE email_enviado SET estado = 'FALLIDO', error = 'Pendiente anterior a F1-09, sin contenido'
WHERE estado = 'PENDIENTE';

ALTER TABLE email_enviado
    ADD CONSTRAINT ck_email_contenido_solo_pendiente
        CHECK ((estado = 'PENDIENTE') = (contenido IS NOT NULL)),
    ADD CONSTRAINT ck_email_pendiente_con_fechas
        CHECK (estado <> 'PENDIENTE' OR (proximo_intento_en IS NOT NULL AND vence_en IS NOT NULL)),
    ADD CONSTRAINT ck_email_intentos CHECK (intentos >= 0);

DROP INDEX ix_email_pendiente;
CREATE INDEX ix_email_pendiente ON email_enviado (proximo_intento_en) WHERE estado = 'PENDIENTE';
-- Purga diaria de los registros de más de 90 días y recuento de las últimas 24 horas (tope de correos de contraseña).
CREATE INDEX ix_email_creado ON email_enviado (creado_en);
