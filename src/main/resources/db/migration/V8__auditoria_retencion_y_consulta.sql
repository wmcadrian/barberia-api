-- =====================================================================
-- V8 · Auditoría: retención de 12 meses, fecha puesta por la base y consulta del admin (F1-07)
--
-- Fecha: creado_en la pone siempre la base al insertar (trigger tg_auditoria_creado_en, now()
-- del servidor), sea cual sea el valor enviado. Así nadie con permiso de INSERT puede crear un
-- registro "antiguo" para que la purga lo borre antes de tiempo, ni fechar uno a su gusto.
--
-- Retención: los registros con más de 12 meses se borran con la función purgar_auditoria(), que
-- la aplicación llama una vez al día (PurgaAuditoria). El trigger de V7 se amplía para permitir
-- un DELETE si la sesión tiene barberia.purga_auditoria = 'on' (lo pone la cláusula SET de la
-- función mientras se ejecuta) y la fila tiene más de 12 meses.
-- La variable de sesión NO es una frontera de seguridad: cualquiera que pueda hacer DELETE puede
-- ponerla a mano. La única garantía es la antigüedad de la fila: nunca se borra una fila de 12
-- meses o menos, y como creado_en lo fija la base, esa antigüedad es real. La variable solo evita
-- borrados accidentales fuera de la purga. UPDATE y TRUNCATE siguen bloqueados (salvo el SET NULL
-- de la FK).
-- El corte (12 meses) está fijo aquí, no lo decide la aplicación, y se calcula en UTC (cláusula
-- SET TimeZone) para que no dependa de la zona horaria de la sesión.
-- =====================================================================

CREATE OR REPLACE FUNCTION auditoria_solo_insercion() RETURNS trigger
    LANGUAGE plpgsql
    SET TimeZone = 'UTC'
AS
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
    -- Purga de retención (pensada para purgar_auditoria()) y solo de filas de más de 12 meses.
    IF TG_OP = 'DELETE'
        AND current_setting('barberia.purga_auditoria', true) = 'on'
        AND OLD.creado_en < now() - interval '12 months' THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'La tabla auditoria es de solo inserción (% no permitido)', TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$;

-- La fecha de cada registro la pone la base, nunca quien inserta.
CREATE FUNCTION auditoria_creado_en_servidor() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    NEW.creado_en := now();
    RETURN NEW;
END;
$$;

CREATE TRIGGER tg_auditoria_creado_en
    BEFORE INSERT ON auditoria
    FOR EACH ROW EXECUTE FUNCTION auditoria_creado_en_servidor();

-- Borra los registros de más de 12 meses y devuelve cuántos borró.
CREATE FUNCTION purgar_auditoria() RETURNS bigint
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = public, pg_temp
    SET TimeZone = 'UTC'
    SET barberia.purga_auditoria = 'on'
AS
$$
DECLARE
    borrados bigint;
BEGIN
    DELETE FROM auditoria WHERE creado_en < now() - interval '12 months';
    GET DIAGNOSTICS borrados = ROW_COUNT;
    RETURN borrados;
END;
$$;

REVOKE ALL ON FUNCTION purgar_auditoria() FROM PUBLIC;

-- Consulta del admin: filtro por usuario, ordenado por fecha (también acelera el SET NULL de la FK
-- al borrar un usuario). Entidad/entidad_id y fecha ya tienen índice (V1); acción tiene pocos
-- valores distintos y se resuelve con el índice de fecha.
CREATE INDEX ix_auditoria_usuario ON auditoria (usuario_id, creado_en);
