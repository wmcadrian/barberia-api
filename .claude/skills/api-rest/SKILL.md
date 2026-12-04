---
name: api-rest
description: Convenciones de la API REST de barberia-api (rutas por rol, verbos, códigos HTTP, errores, nombres JSON). Úsalo al diseñar o cambiar un endpoint.
---

# API REST

## Rutas y seguridad
El prefijo decide quién entra (ver `SecurityConfig`):

| Prefijo | Acceso |
|---|---|
| `/api/publico/**` | Sin sesión: reserva de invitados, login, registro, enlaces de gestión |
| `/api/cliente/**` | Rol CLIENTE |
| `/api/barbero/**` | Rol BARBERO o ADMIN (el admin también puede ser barbero) |
| `/api/admin/**` | Rol ADMIN |
| otras `/api/**` | Cualquier usuario con sesión (ej. `/api/yo`) |

Un barbero **solo ve sus propias citas**: filtrar siempre por el barbero del token en el service,
no confiar en un id que venga en la petición.

## Diseño
- Recursos en plural y en español: `/api/admin/barberos`, `/api/barbero/citas/{id}`.
- Acciones de negocio que no son CRUD: `POST /api/barbero/citas/{id}/validar-pago`.
- JSON en camelCase y en español: `fechaNacimiento`, `expiraEn`.
- Fechas en ISO-8601 (`Instant` → `2026-12-04T20:00:00Z`, `LocalDate` → `2026-12-04`).
- Listas grandes paginadas (`?pagina=0&tamano=20`).

## Códigos HTTP
- 200 lectura/actualización · 201 creación · 204 sin cuerpo.
- 400 datos inválidos (lo produce `@Valid`) · 401 sin sesión o token inválido · 403 rol sin permiso.
- 404 no existe (o no es tuyo) · 409 choque con el estado actual (horario ocupado, correo repetido, cita ya pagada).

## Errores
Formato Problem Details (`spring.mvc.problemdetails.enabled: true`):
```json
{ "status": 409, "title": "Conflict", "detail": "Ya existe una cuenta con ese correo" }
```
El `detail` va en español y es lo que muestra el frontend.

## Autenticación
`Authorization: Bearer <token>`. El token (HS256) lleva `sub` = id de usuario, `email` y `roles`.
