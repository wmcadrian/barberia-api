-- =====================================================================
-- Datos semilla SOLO para desarrollo (perfil "dev").
-- Migración repetible de Flyway: se vuelve a aplicar si cambia este archivo,
-- por eso cada INSERT usa ids fijos y ON CONFLICT DO NOTHING.
-- Nombres, precios, horarios y números de Yape son de ejemplo.
-- =====================================================================

INSERT INTO sede (id, nombre, direccion, telefono)
VALUES ('00000000-0000-0000-0000-000000000001', 'Barbería', 'Dirección de ejemplo', '015550123')
ON CONFLICT (id) DO UPDATE SET direccion = EXCLUDED.direccion, telefono = EXCLUDED.telefono
WHERE sede.direccion IS NULL;  -- V6 ya crea la sede (sin dirección)

-- Horario de apertura: lunes a viernes 9:00-20:00, sábado 9:00-16:00
INSERT INTO horario_apertura (sede_id, dia_semana, abre, cierra)
SELECT '00000000-0000-0000-0000-000000000001', d, '09:00', CASE WHEN d = 6 THEN time '16:00' ELSE time '20:00' END
FROM generate_series(1, 6) AS d
ON CONFLICT (sede_id, dia_semana) DO NOTHING;

INSERT INTO feriado (sede_id, fecha, descripcion) VALUES
    ('00000000-0000-0000-0000-000000000001', '2026-12-08', 'Inmaculada Concepción'),
    ('00000000-0000-0000-0000-000000000001', '2026-12-25', 'Navidad'),
    ('00000000-0000-0000-0000-000000000001', '2027-01-01', 'Año Nuevo')
ON CONFLICT (sede_id, fecha) DO NOTHING;

INSERT INTO servicio (id, sede_id, nombre, descripcion, duracion_min, precio) VALUES
    ('00000000-0000-0000-0000-000000000101', '00000000-0000-0000-0000-000000000001', 'Corte clásico', 'Corte con máquina y tijera', 30, 25.00),
    ('00000000-0000-0000-0000-000000000102', '00000000-0000-0000-0000-000000000001', 'Fade', 'Degradado a navaja', 40, 30.00),
    ('00000000-0000-0000-0000-000000000103', '00000000-0000-0000-0000-000000000001', 'Barba', 'Perfilado y toalla caliente', 20, 15.00),
    ('00000000-0000-0000-0000-000000000104', '00000000-0000-0000-0000-000000000001', 'Corte + barba', 'Corte clásico y barba', 50, 35.00)
ON CONFLICT (id) DO NOTHING;

INSERT INTO barbero (id, sede_id, nombre, especialidad, yape_numero) VALUES
    ('00000000-0000-0000-0000-000000000201', '00000000-0000-0000-0000-000000000001', 'Luis Paredes', 'Cortes clásicos y fade', '987654321'),
    ('00000000-0000-0000-0000-000000000202', '00000000-0000-0000-0000-000000000001', 'Miguel Torres', 'Barba y perfilado', '987111222'),
    ('00000000-0000-0000-0000-000000000203', '00000000-0000-0000-0000-000000000001', 'Jorge Salas', 'Diseños y degradados', '987333444')
ON CONFLICT (id) DO NOTHING;

INSERT INTO barbero_servicio (barbero_id, servicio_id) VALUES
    ('00000000-0000-0000-0000-000000000201', '00000000-0000-0000-0000-000000000101'),
    ('00000000-0000-0000-0000-000000000201', '00000000-0000-0000-0000-000000000102'),
    ('00000000-0000-0000-0000-000000000201', '00000000-0000-0000-0000-000000000104'),
    ('00000000-0000-0000-0000-000000000202', '00000000-0000-0000-0000-000000000101'),
    ('00000000-0000-0000-0000-000000000202', '00000000-0000-0000-0000-000000000103'),
    ('00000000-0000-0000-0000-000000000202', '00000000-0000-0000-0000-000000000104'),
    ('00000000-0000-0000-0000-000000000203', '00000000-0000-0000-0000-000000000101'),
    ('00000000-0000-0000-0000-000000000203', '00000000-0000-0000-0000-000000000102')
ON CONFLICT DO NOTHING;

-- Luis: lunes a sábado; Miguel: martes a sábado; Jorge: lunes a viernes
INSERT INTO horario_barbero (barbero_id, dia_semana, entrada, salida, descanso_inicio, descanso_fin)
SELECT '00000000-0000-0000-0000-000000000201', d, '09:00', CASE WHEN d = 6 THEN time '16:00' ELSE time '20:00' END,
       CASE WHEN d = 6 THEN NULL ELSE time '13:00' END, CASE WHEN d = 6 THEN NULL ELSE time '14:00' END
FROM generate_series(1, 6) AS d
ON CONFLICT (barbero_id, dia_semana) DO NOTHING;

INSERT INTO horario_barbero (barbero_id, dia_semana, entrada, salida, descanso_inicio, descanso_fin)
SELECT '00000000-0000-0000-0000-000000000202', d, '10:00', '19:00', '13:30', '14:30'
FROM generate_series(2, 6) AS d
ON CONFLICT (barbero_id, dia_semana) DO NOTHING;

INSERT INTO horario_barbero (barbero_id, dia_semana, entrada, salida, descanso_inicio, descanso_fin)
SELECT '00000000-0000-0000-0000-000000000203', d, '09:00', '18:00', '13:00', '14:00'
FROM generate_series(1, 5) AS d
ON CONFLICT (barbero_id, dia_semana) DO NOTHING;

INSERT INTO regla_fidelizacion (id, sede_id, visitas_requeridas, servicio_beneficio_id)
VALUES ('00000000-0000-0000-0000-000000000301', '00000000-0000-0000-0000-000000000001', 10, '00000000-0000-0000-0000-000000000101')
ON CONFLICT (id) DO NOTHING;

-- ---------------------------------------------------------------------
-- Usuarios de desarrollo (F1-03). Contraseña de todos: Barberia2026!
-- ---------------------------------------------------------------------
INSERT INTO usuario (id, email, hash_contrasena, verificado) VALUES
    ('00000000-0000-0000-0000-000000000501', 'admin@barberia.test',   '$2a$10$OHh6EEVGmt3/mWYeuthmMuX2DyEwUqm2fCQksdO.sRsbKkGEBK02q', true),
    ('00000000-0000-0000-0000-000000000502', 'luis@barberia.test',    '$2a$10$OHh6EEVGmt3/mWYeuthmMuX2DyEwUqm2fCQksdO.sRsbKkGEBK02q', true),
    ('00000000-0000-0000-0000-000000000503', 'cliente@barberia.test', '$2a$10$OHh6EEVGmt3/mWYeuthmMuX2DyEwUqm2fCQksdO.sRsbKkGEBK02q', true)
ON CONFLICT DO NOTHING;

INSERT INTO usuario_rol (usuario_id, rol) VALUES
    ('00000000-0000-0000-0000-000000000501', 'ADMIN'),
    ('00000000-0000-0000-0000-000000000502', 'BARBERO'),
    ('00000000-0000-0000-0000-000000000503', 'CLIENTE')
ON CONFLICT DO NOTHING;

UPDATE barbero SET usuario_id = '00000000-0000-0000-0000-000000000502'
WHERE id = '00000000-0000-0000-0000-000000000201' AND usuario_id IS NULL;

INSERT INTO cliente (id, usuario_id, email, nombre, telefono, consentimiento_privacidad_en) VALUES
    ('00000000-0000-0000-0000-000000000601', '00000000-0000-0000-0000-000000000503', 'cliente@barberia.test', 'Cliente Demo', '999888777', now())
ON CONFLICT DO NOTHING;
