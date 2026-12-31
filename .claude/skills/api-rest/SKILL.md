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
Un 400 de validación lleva además `errores: [{ campo, mensaje }]`. Si el campo solo se puede comprobar en el service (p. ej. un id que no
existe), lanzar `ManejadorErrores.campoInvalido(campo, mensaje)`: mismo formato que `@Valid`.

- 429 por demasiados intentos (login, registro, recuperar contraseña por IP, restablecer): lleva la cabecera `Retry-After` (segundos) y un `detail` en español. Excepción: un límite que revelaría algo de una cuenta o de un correo (p. ej. recuperar contraseña por correo) no da 429, sino la misma respuesta de éxito sin hacer nada.

## Imágenes
Nunca pasan por la API: se suben y se ven con URLs prefirmadas de `archivos.ArchivosService` (F1-10). Dos endpoints por
subida, en el módulo dueño del dato (barberos, pagos): pedir (`{ tipoContenido, tamano }` → 201 `{ id, url, metodo, cabeceras,
venceEn }`) y confirmar o guardar con ese `id` (`confirmar` fuera de la transacción; `vincular` dentro).
- **`ArchivosService` no comprueba permisos: lo hace siempre quien lo llama**, antes de pedir una subida o un enlace.
  La captura de un pago (`CAPTURA_PAGO`) solo la ven **el barbero de esa cita y el admin**; el cliente no.
- Un **único punto de acceso** a las capturas (un solo método del service de pagos), que filtre por el barbero de la cita según
  el token; el admin ve todas. Para los demás barberos, 404, como si no existiera.
- `dueno` (id del barbero o de la cita) sale del token o del enlace de gestión ya comprobado, **nunca del cuerpo**. Si un admin
  edita a un barbero, del id de la ruta, tras comprobar que existe.
- Si puede pedir subidas alguien sin cuenta (F3-04), limitarlas por cita y por IP: el servicio no lo hace.
- `descartar` la clave anterior al reemplazar un archivo y **antes de borrar la fila** que la guarda. Ojo: borrar una `cita` borra en
  cascada sus `pago_adelanto`, y con ellos la clave de la captura.
- Solo se comprueban los primeros bytes: el resto del archivo puede ser cualquier cosa. Estas imágenes se sirven siempre desde
  R2, **nunca desde el dominio de la web ni a través de la API**.
- La petición nunca trae la clave de un archivo, solo el `id` de la subida. La clave tampoco va en el JSON.
- No escribir en el log las URLs prefirmadas: valen como permiso.
- Errores: 400 archivo no válido, 404 subida desconocida o ajena, 409 sin subir, vencida o ya usada, 503 sin almacenamiento.

## Autenticación
`Authorization: Bearer <token>`. El access token (HS256, 15 min) lleva solo `sub` = id de usuario, `roles` y `vc`
(versión de credenciales: si no coincide con `usuario.version_credenciales`, 401; ver `VersionCredenciales`)
(no lleva el correo).

**Identidad**: el usuario actual y todo filtro de datos salen de `jwt.getSubject()`. La ficha del cliente
se busca por `cliente.usuario_id`, **nunca por el correo** (ni del token ni de la petición).

Endpoints (`/api/publico/auth/**`):
- `POST login` → 200 `{ token, expiraEn, usuario }` + cookie de refresco. 401 genérico
  `"Correo o contraseña incorrectos"` (no revela si la cuenta existe). 429 con `Retry-After`.
- `POST registro` → 201, mismo cuerpo y cookie. 409 si el correo existe. 429 con `Retry-After`.
- `POST renovar` (sin cuerpo, usa la cookie) → 200 `{ token, expiraEn, usuario }` y rota la cookie.
  401 `"Tu sesión expiró. Inicia sesión de nuevo."` si falta, venció, fue revocada o es de antes de restablecer la contraseña.
  Reusar un token ya rotado (fuera de 10 s de gracia) revoca todas las sesiones del usuario.
- `POST salir` (usa la cookie) → 204 siempre; revoca la sesión y borra la cookie.
- `POST recuperar-contrasena` `{ email }` → 202 `{ mensaje }` **siempre igual**, exista o no la cuenta
  (el trabajo se hace en segundo plano para no revelarlo ni por el tiempo). 400 si el correo no es válido.
  429 con `Retry-After` solo por IP (10 cada hora). Por correo (3 cada hora, 2 min entre una y otra) y en total
  (30 por minuto, `max-encoladas-por-minuto`) se responde el mismo 202 sin enviar nada.
- `POST restablecer-contrasena` `{ token, contrasena }` → 204, borra la cookie y cierra al momento todas las sesiones
  (revoca los refresh tokens y sube `version_credenciales`: los access tokens previos dan 401 ya y ningún refresh
  token anterior renueva; reinicia los fallos de login del correo)
  (no inicia sesión). 400 genérico `"El enlace para restablecer la contraseña no es válido o ya venció.
  Solicita uno nuevo."` si el token no existe, venció, se usó o fue invalidado. 429 (10 por IP cada hora).
  Enlace del correo: `<FRONTEND_URL>/restablecer-contrasena#token=<token>` (30 min, un solo uso).
  `FRONTEND_URL` y `CORS_ORIGINS` deben tener el mismo origen; el hosting del frontend necesita fallback de SPA
  y conviene `Referrer-Policy: no-referrer` y CSP.

Enlaces por correo con token de un solo uso: token de `TokenOpaco` (256 bits), en la base solo su SHA-256,
y la URL base del frontend sale de `barberia.frontend.url` (`FRONTEND_URL`). Los correos se mandan por la
interfaz `correos.EnvioCorreos`; nunca se escribe su texto en logs fuera del perfil dev (`CORREOS_LOG_CONTENIDO`), y si
falla un envío solo se registra el tipo de correo y la clase de la excepción (ni mensaje ni destinatario).
Recuperar contraseña tiene además topes de 24 h (F1-09), todos con el mismo 202 silencioso: 3 por correo + IP, 5 por
destinatario y 100 en total. Los correos con enlace de un solo uso van en solo texto (`TipoCorreo`, `soloTexto = true`).

Cookie de refresco: nombre `__Secure-refresco_sesion` (en dev sin Secure: `refresco_sesion`), `HttpOnly`,
`Secure`, `SameSite=Strict`, `Path=/api/publico/auth`. El valor nunca va en el JSON; el frontend la manda
con `withCredentials: true`. La sesión vence a los 30 días del login aunque se renueve.
