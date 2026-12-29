-- =====================================================================
-- V7 · Auditoría de solo inserción (correcciones de F1-06, base de F1-07)
-- - Si se borra un usuario, sus registros de auditoría se conservan sin el vínculo
--   (usuario_id pasa a NULL; la columna actor ya guarda su nombre visible).
-- - La tabla auditoria no admite UPDATE, DELETE ni TRUNCATE. La única modificación
--   permitida es la que hace la propia FK (ON DELETE SET NULL) al borrar un usuario.
--
-- Retención (F1-07, NO implementado aquí): para borrar los registros de más de 12 meses
-- se creará una función, p. ej. purgar_auditoria(), con SECURITY DEFINER y dueño el usuario
-- de las migraciones, que dentro de su transacción haga
--   SET LOCAL barberia.purga_auditoria = 'on';
--   DELETE FROM auditoria WHERE creado_en < now() - interval '12 months';
-- y una migración nueva que cambie auditoria_solo_insercion() para permitir DELETE solo
-- cuando current_setting('barberia.purga_auditoria', true) = 'on' y la fila tenga más de
-- 12 meses. La aplicación llamará a esa función desde una tarea programada.
-- =====================================================================

ALTER TABLE auditoria DROP CONSTRAINT auditoria_usuario_id_fkey;
ALTER TABLE auditoria
    ADD CONSTRAINT auditoria_usuario_id_fkey FOREIGN KEY (usuario_id) REFERENCES usuario (id) ON DELETE SET NULL;

CREATE FUNCTION auditoria_solo_insercion() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    -- La acción ON DELETE SET NULL de la FK llega como un UPDATE anidado (desde el trigger
    -- interno de la FK) que solo deja usuario_id en NULL: se permite.
    IF TG_OP = 'UPDATE' AND pg_trigger_depth() > 1 THEN
        IF OLD.usuario_id IS NOT NULL AND NEW.usuario_id IS NULL
            AND (to_jsonb(NEW) - 'usuario_id') = (to_jsonb(OLD) - 'usuario_id') THEN
            RETURN NEW;
        END IF;
    END IF;
    RAISE EXCEPTION 'La tabla auditoria es de solo inserción (% no permitido)', TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER tg_auditoria_solo_insercion
    BEFORE UPDATE OR DELETE ON auditoria
    FOR EACH ROW EXECUTE FUNCTION auditoria_solo_insercion();

CREATE TRIGGER tg_auditoria_sin_truncate
    BEFORE TRUNCATE ON auditoria
    FOR EACH STATEMENT EXECUTE FUNCTION auditoria_solo_insercion();
