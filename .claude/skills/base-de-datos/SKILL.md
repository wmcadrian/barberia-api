---
name: base-de-datos
description: Reglas para el esquema PostgreSQL de barberia-api (migraciones Flyway, constraints, semillas, tipos). Úsalo antes de crear o cambiar tablas, columnas o datos de prueba.
---

# Base de datos

## Migraciones
- Ubicación: `src/main/resources/db/migration/V<n>__descripcion_en_snake_case.sql`.
- **Nunca** modificar una migración que ya está en `main`: crear una nueva.
- Hibernate solo valida (`ddl-auto: validate`); si la entidad no coincide con la tabla, la app no arranca.

## Reglas en la base de datos
Lo crítico se garantiza con constraints, no solo con código:
- Citas que se cruzan: `EXCLUDE USING gist` sobre `tstzrange(inicio, ocupa_hasta)` por barbero,
  solo para estados activos.
- Estados y tipos: `CHECK (estado IN (...))`.
- Formatos: teléfono `^9[0-9]{8}$`, código de cita de 6 dígitos.
- Unicidad sin mayúsculas: `CREATE UNIQUE INDEX ... (lower(email))`.

## Tipos
- Llaves: `uuid` (`gen_random_uuid()` por defecto, pero el backend genera el id).
- Momentos: `timestamptz` (UTC). Fechas: `date`. Dinero: `numeric(8,2)` en soles.
- Textos: `varchar(n)` con límite real.

## Semillas
- `src/main/resources/db/seed/R__semilla_desarrollo.sql`, solo se carga con el perfil `dev`.
- Idempotente: ids fijos (`00000000-0000-0000-0000-000000000xyz`) y `ON CONFLICT DO NOTHING`.
- Usuarios de prueba con la contraseña `Barberia2026!` (hash BCrypt).
