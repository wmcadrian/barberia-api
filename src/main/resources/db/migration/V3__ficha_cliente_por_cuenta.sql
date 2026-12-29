-- =====================================================================
-- V3 · Ficha de cliente propia de cada cuenta (historia F1-03)
-- Mientras no se verifique el correo, registrarse con el correo de un invitado NO
-- une la cuenta con su ficha: se crea otra ficha. Por eso puede haber hasta dos fichas
-- con el mismo correo: una de invitado (sin cuenta) y una de cuenta.
-- La unicidad se mantiene dentro de cada grupo:
--   - invitados: una sola ficha por correo (la reserva de invitado la busca por correo);
--   - con cuenta: una sola ficha por correo (además de usuario_id UNIQUE y del correo
--     único de usuario).
-- =====================================================================
DROP INDEX ux_cliente_email;
CREATE UNIQUE INDEX ux_cliente_email_invitado ON cliente (lower(email)) WHERE usuario_id IS NULL;
CREATE UNIQUE INDEX ux_cliente_email_cuenta ON cliente (lower(email)) WHERE usuario_id IS NOT NULL;
