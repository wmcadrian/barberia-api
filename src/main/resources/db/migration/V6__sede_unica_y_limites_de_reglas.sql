-- =====================================================================
-- V6 · Sede única y límites de las reglas del negocio (historia F1-06)
-- - La barbería tiene una sola sede: se crea si no existe (antes solo la creaba la
--   semilla dev) y un índice único impide crear otra.
-- - Las reglas editables por el admin quedan acotadas también en la base, con los
--   mismos límites que valida la API.
-- - La zona horaria es fija: America/Lima.
-- =====================================================================
INSERT INTO sede (id, nombre)
SELECT '00000000-0000-0000-0000-000000000001', 'Barbería'
WHERE NOT EXISTS (SELECT 1 FROM sede);

CREATE UNIQUE INDEX ux_sede_unica ON sede ((true));

ALTER TABLE sede
    ADD CONSTRAINT ck_sede_zona_horaria        CHECK (zona_horaria = 'America/Lima'),
    ADD CONSTRAINT ck_sede_intervalo_inicio    CHECK (intervalo_inicio_min IN (5, 10, 15, 20, 30, 60, 120)),
    ADD CONSTRAINT ck_sede_margen              CHECK (margen_min BETWEEN 0 AND 60),
    ADD CONSTRAINT ck_sede_anticipacion        CHECK (anticipacion_min BETWEEN 0 AND 1440),
    ADD CONSTRAINT ck_sede_dias_max_adelante   CHECK (dias_max_adelante BETWEEN 1 AND 365),
    ADD CONSTRAINT ck_sede_adelanto            CHECK (adelanto_monto BETWEEN 0 AND 500),
    ADD CONSTRAINT ck_sede_minutos_para_pagar  CHECK (minutos_para_pagar BETWEEN 5 AND 120),
    ADD CONSTRAINT ck_sede_horas_para_validar  CHECK (horas_para_validar BETWEEN 1 AND 48),
    ADD CONSTRAINT ck_sede_horas_cancelar      CHECK (horas_limite_cancelar BETWEEN 0 AND 168),
    ADD CONSTRAINT ck_sede_tolerancia          CHECK (tolerancia_no_asistio_min BETWEEN 0 AND 60),
    ADD CONSTRAINT ck_sede_max_citas_activas   CHECK (max_citas_activas BETWEEN 1 AND 10);

ALTER TABLE feriado
    ADD CONSTRAINT ck_feriado_descripcion CHECK (btrim(descripcion) <> '');
