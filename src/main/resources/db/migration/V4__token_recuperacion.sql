-- =====================================================================
-- V4 · Enlaces para restablecer la contraseña (historia F1-05)
-- Un enlace es de un solo uso y vence a los 30 minutos. En la base solo se guarda el
-- hash SHA-256 (hex) del token que viaja en el enlace. Al pedir un enlace nuevo se
-- invalidan los anteriores del usuario: como mucho hay uno vigente por usuario.
-- (La tabla token_acceso de V1 no se usa para esto: va por correo y aquí el enlace
-- pertenece a una cuenta concreta.)
-- =====================================================================
CREATE TABLE token_recuperacion (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    usuario_id     uuid NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
    hash           char(64) NOT NULL UNIQUE CHECK (hash ~ '^[0-9a-f]{64}$'),
    creado_en      timestamptz NOT NULL DEFAULT now(),
    vence_en       timestamptz NOT NULL,
    usado_en       timestamptz,
    invalidado_en  timestamptz,
    CHECK (vence_en > creado_en),
    CHECK (vence_en <= creado_en + interval '30 minutes'),
    -- Un enlace se usa o se invalida, no las dos cosas.
    CHECK (usado_en IS NULL OR invalidado_en IS NULL)
);
CREATE INDEX ix_token_recuperacion_usuario ON token_recuperacion (usuario_id);
CREATE INDEX ix_token_recuperacion_vence ON token_recuperacion (vence_en);
CREATE UNIQUE INDEX ux_token_recuperacion_vigente ON token_recuperacion (usuario_id)
    WHERE usado_en IS NULL AND invalidado_en IS NULL;
