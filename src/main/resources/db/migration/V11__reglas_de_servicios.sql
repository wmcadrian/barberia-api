-- =====================================================================
-- V11 · Reglas de los servicios (historia F2-01)
-- - Duración de 5 a 240 minutos, en múltiplos de 5 (mismos límites que la API).
-- - Nombre guardado sin espacios sobrantes (ni al inicio, ni al final, ni dobles; también los de
--   Unicode, como U+00A0) y único sin distinguir mayúsculas, incluidos los servicios inactivos.
-- El precio mínimo de S/ 10 ya está en V1.
--
-- Si la migración se detiene, no queda nada a medias: hay servicios que incumplen estas reglas y se
-- corrigen a mano (aquí no se fusiona ni se renombra nada). Para encontrarlos:
--
--   -- Nombres repetidos o vacíos una vez limpios:
--   SELECT * FROM (
--       SELECT id, nombre, activo, limpio, count(*) OVER (PARTITION BY lower(limpio)) AS veces
--       FROM (SELECT id, nombre, activo, btrim(regexp_replace(nombre,
--                 '[\s\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]+', ' ', 'g')) AS limpio
--             FROM servicio) s) t
--   WHERE veces > 1 OR limpio = '' ORDER BY lower(limpio), id;
--
--   -- Duraciones fuera de la regla:
--   SELECT id, nombre, duracion_min FROM servicio
--   WHERE duracion_min NOT BETWEEN 5 AND 240 OR duracion_min % 5 <> 0;
-- =====================================================================
UPDATE servicio
SET nombre = btrim(regexp_replace(nombre, '[\s\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]+', ' ', 'g'));

ALTER TABLE servicio
    ADD CONSTRAINT ck_servicio_duracion CHECK (duracion_min BETWEEN 5 AND 240 AND duracion_min % 5 = 0),
    ADD CONSTRAINT ck_servicio_nombre   CHECK (nombre <> '' AND nombre =
        btrim(regexp_replace(nombre, '[\s\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]+', ' ', 'g')));

CREATE UNIQUE INDEX ux_servicio_nombre ON servicio (lower(nombre));
