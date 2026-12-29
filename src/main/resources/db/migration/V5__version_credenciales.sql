-- =====================================================================
-- V5 · Versión de credenciales (historia F1-05, cierre inmediato de sesiones)
-- usuario.version_credenciales sube en 1 cada vez que se restablece la contraseña.
-- - El access token (JWT) lleva la versión con la que se emitió (claim "vc"); si ya no
--   coincide con la del usuario, el token se rechaza (401) aunque no haya vencido.
-- - Cada refresh token guarda la versión del usuario al crearse; con otra versión ya no renueva.
-- Un contador (y no una fecha) para comparar por igualdad exacta, sin depender del reloj
-- ni de que "iat" del JWT tenga solo precisión de segundos.
-- =====================================================================
ALTER TABLE usuario
    ADD COLUMN version_credenciales integer NOT NULL DEFAULT 0 CHECK (version_credenciales >= 0);

ALTER TABLE token_refresco
    ADD COLUMN version_credenciales integer NOT NULL DEFAULT 0 CHECK (version_credenciales >= 0);
