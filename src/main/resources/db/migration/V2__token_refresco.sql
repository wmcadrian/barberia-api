-- =====================================================================
-- V2 · Refresh tokens rotativos (historia F1-03)
-- En la base solo se guarda el hash SHA-256 (hex) del valor que viaja en la cookie.
-- Cada renovación marca el token como usado y crea uno nuevo en la misma familia
-- (una familia = una sesión iniciada con login o registro).
-- =====================================================================
CREATE TABLE token_refresco (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    usuario_id   uuid NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
    familia      uuid NOT NULL,
    hash         char(64) NOT NULL UNIQUE CHECK (hash ~ '^[0-9a-f]{64}$'),
    creado_en    timestamptz NOT NULL DEFAULT now(),
    vence_en     timestamptz NOT NULL,
    -- Vencimiento absoluto de la sesión (familia), fijado en el login: rotar no lo extiende.
    sesion_vence_en timestamptz NOT NULL,
    usado_en     timestamptz,
    revocado_en  timestamptz,
    CHECK (vence_en > creado_en),
    CHECK (vence_en <= sesion_vence_en)
);
CREATE INDEX ix_token_refresco_usuario ON token_refresco (usuario_id);
CREATE INDEX ix_token_refresco_familia ON token_refresco (familia);
CREATE INDEX ix_token_refresco_vence ON token_refresco (vence_en);
