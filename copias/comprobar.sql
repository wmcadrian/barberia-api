-- F1-08 · Comprobaciones tras restaurar una copia. Falla si falta algo de lo que la API da por hecho.
-- Solo escribe recuentos: ningún dato personal.
DO
$$
BEGIN
    IF EXISTS (SELECT 1 FROM public.flyway_schema_history WHERE NOT success)
        OR NOT EXISTS (SELECT 1 FROM public.flyway_schema_history) THEN
        RAISE EXCEPTION 'El historial de Flyway está vacío o tiene migraciones fallidas';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'btree_gist') THEN
        RAISE EXCEPTION 'Falta la extensión btree_gist';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid = 'public.cita'::regclass AND conname = 'ex_cita_sin_solapamiento') THEN
        RAISE EXCEPTION 'Falta la restricción ex_cita_sin_solapamiento';
    END IF;
    IF (SELECT count(*) FROM pg_trigger
        WHERE tgrelid = 'public.auditoria'::regclass AND tgenabled = 'O'
          AND tgname IN ('tg_auditoria_solo_insercion', 'tg_auditoria_sin_truncate', 'tg_auditoria_creado_en')) <> 3 THEN
        RAISE EXCEPTION 'Faltan triggers de protección en auditoria o están desactivados';
    END IF;
    IF EXISTS (SELECT 1 FROM pg_proc p, aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) a
               WHERE p.oid = 'public.purgar_auditoria()'::regprocedure AND a.grantee = 0) THEN
        RAISE EXCEPTION 'purgar_auditoria() quedó abierta a cualquier usuario: se perdieron los permisos';
    END IF;
END;
$$;

SELECT 'Última migración: ' || version FROM public.flyway_schema_history
WHERE version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1;
SELECT 'Usuarios: ' || count(*) FROM public.usuario;
SELECT 'Clientes: ' || count(*) FROM public.cliente;
SELECT 'Citas: ' || count(*) || ' (la más reciente se creó el ' || coalesce(max(creada_en)::text, '-') || ')' FROM public.cita;
SELECT 'Auditoría: ' || count(*) || ' (último registro: ' || coalesce(max(creado_en)::text, '-') || ')' FROM public.auditoria;
