# barberia-api

API del sistema de reservas de la barbería, en Spring Boot 4.1 (Java 21). El frontend vive en otro repositorio: `barberia-web`.

- Requisitos: documento "Sistema de Barbería — Documento de Requisitos"
- Prototipo navegable: https://claude.ai/artifact/8cVYxD66yDDRqHk6DSfCt7
- Backlog y seguimiento: hoja "Barbería — Plan de implementación"

## Estructura

Monolito modular: un paquete por módulo bajo `src/main/java/com/barberia/`.

| Paquete | Contenido |
| --- | --- |
| `citas` | reserva, disponibilidad, asignación, estados y cierre (A1, A2) |
| `pagos` | adelanto, validación del barbero, adelantos por devolver (P, D) |
| `barberos` | barberos, servicios, horarios, bloqueos, cierre del día (A3, A4) |
| `clientes` | fichas, notas, fidelización, lista de espera (A7, B3, B4) |
| `correos` | envío por Brevo y su registro (A8) |
| `configuracion` | reglas del negocio (A6) |
| `auditoria` | registro de cambios (A15) |
| `seguridad` | autenticación, roles, CORS (A13, A14) |

## Requisitos para desarrollar

- JDK 21 y Maven (IntelliJ IDEA trae Maven)
- Docker Desktop: Postgres local y pruebas con Testcontainers

## Primer arranque

```bash
docker compose up -d                                   # Postgres local
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev     # API con datos de ejemplo
# Salud: http://localhost:8080/actuator/health
```

En IntelliJ: abre esta carpeta como proyecto Maven y, en la configuración de ejecución de `BarberiaApplication`, pon el perfil activo `dev`.

## Pruebas

```bash
./mvnw verify   # incluye la prueba de solapamiento de citas (necesita Docker)
```

## Base de datos

- Migraciones en `src/main/resources/db/migration` (Flyway). Una migración ya aplicada no se edita: se agrega `V2__...`, `V3__...`.
- Datos de ejemplo en `db/seed/R__semilla_desarrollo.sql`, solo con el perfil `dev`.
- La restricción `ex_cita_sin_solapamiento` impide que un barbero tenga dos citas activas que se solapen, incluido el margen.

### Roles de base de datos en producción

En desarrollo y en las pruebas todo usa un solo usuario. En producción conviene separar:

- **`barberia_owner`**: dueño del esquema. Solo lo usa Flyway para las migraciones (`FLYWAY_USER` / `FLYWAY_PASSWORD`). Es el único que puede cambiar tablas o desactivar los triggers de la auditoría.
- **`barberia_api`**: con el que corre la API (`DB_USER` / `DB_PASSWORD`). No es dueño de nada: en `auditoria` solo puede leer e insertar, y borra lo antiguo únicamente con `purgar_auditoria()` (`SECURITY DEFINER`, se ejecuta como el dueño y solo borra filas de más de 12 meses, cuya fecha pone la base).
- **`barberia_copias`**: con el que corre la tarea de copias de seguridad ([copias/README.md](copias/README.md)). Solo lee las tablas y secuencias de `public`, incluidas las futuras. No usar `pg_read_all_data`: también deja leer las contraseñas cifradas de los roles.

Si `FLYWAY_USER` no está definida, Flyway usa `DB_USER` (como hasta ahora). Ejecutar una vez, como administrador de la base (los nombres y contraseñas son de ejemplo):

```sql
CREATE ROLE barberia_owner LOGIN PASSWORD '<contraseña-dueño>';
CREATE ROLE barberia_api   LOGIN PASSWORD '<contraseña-api>';
CREATE ROLE barberia_copias LOGIN PASSWORD '<contraseña-copias>';

GRANT CONNECT ON DATABASE barberia TO barberia_owner, barberia_api, barberia_copias;
ALTER SCHEMA public OWNER TO barberia_owner;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO barberia_api, barberia_copias;
-- btree_gist (V1) necesita crearse con un rol con permiso para extensiones:
CREATE EXTENSION IF NOT EXISTS btree_gist;
-- purgar_auditoria() (V8) fija este parámetro; sin el permiso, la migración falla si el dueño no es superusuario:
GRANT SET ON PARAMETER barberia.purga_auditoria TO barberia_owner;
-- Si las migraciones ya corrieron con otro usuario, pasar sus objetos al dueño:
-- REASSIGN OWNED BY <usuario_anterior> TO barberia_owner;
```

Después de la primera migración (y de nuevo cuando una migración cree tablas, salvo por los privilegios por defecto), como `barberia_owner`:

```sql
-- Tablas normales: lectura y escritura, sin ser dueño
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO barberia_api;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO barberia_api;
-- Flyway: la API no toca su historial
REVOKE ALL ON flyway_schema_history FROM barberia_api;
-- Auditoría: solo leer e insertar; la purga, solo con la función
REVOKE UPDATE, DELETE, TRUNCATE ON auditoria FROM barberia_api;
GRANT SELECT, INSERT ON auditoria TO barberia_api;
GRANT EXECUTE ON FUNCTION purgar_auditoria() TO barberia_api;
-- Tablas que creen migraciones futuras (revisar si alguna necesita menos permisos, como auditoria)
ALTER DEFAULT PRIVILEGES FOR ROLE barberia_owner IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO barberia_api;
ALTER DEFAULT PRIVILEGES FOR ROLE barberia_owner IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO barberia_api;
-- Copias de seguridad: leer todo, también lo que creen las migraciones futuras
GRANT SELECT ON ALL TABLES IN SCHEMA public TO barberia_copias;
GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO barberia_copias;
ALTER DEFAULT PRIVILEGES FOR ROLE barberia_owner IN SCHEMA public
    GRANT SELECT ON TABLES TO barberia_copias;
ALTER DEFAULT PRIVILEGES FOR ROLE barberia_owner IN SCHEMA public
    GRANT SELECT ON SEQUENCES TO barberia_copias;
```

Al borrar un usuario, la FK pone en NULL su `usuario_id` en `auditoria`; esa acción de la FK la hace PostgreSQL con los permisos del dueño de la tabla, así que la API no necesita `UPDATE` en `auditoria`.

## Copias de seguridad (F1-08)

Una tarea aparte de la API (`copias/`) guarda cada día una copia cifrada de la base en Cloudflare R2 y conserva 7 días. Puesta en marcha, avisos de fallo y restauración paso a paso: [copias/README.md](copias/README.md).

## Variables de entorno

Ver `.env.example`. `CORS_ORIGINS` debe incluir la URL del frontend (`http://localhost:4200` en desarrollo).

## Autenticación (F1-03 / F1-04)

- `POST /api/publico/auth/registro`: crea la cuenta de un cliente y devuelve la sesión. La cuenta recibe una ficha de cliente propia; si ese correo ya reservó como invitado, su ficha no se une ni se copia hasta que exista la verificación del correo.
- `POST /api/publico/auth/login`: devuelve `{ token, expiraEn, usuario }` (access token de 15 min) y la cookie httpOnly `__Secure-refresco_sesion` (7 días, `Secure`, `Path=/api/publico/auth`, `SameSite=Strict`; en el perfil dev sin Secure se llama `refresco_sesion`). El access token lleva solo `sub` (id de usuario), `roles` y `vc` (versión de credenciales), no el correo. En 15 min se permiten como máximo 5 fallos por correo+IP, 20 por correo y 50 por IP; luego 429 con `Retry-After`. Las IPv6 cuentan por su prefijo /64.
- `POST /api/publico/auth/registro`: máximo 10 por IP (IPv6 por /64) cada hora; luego 429.
- `POST /api/publico/auth/renovar`: con la cookie, rota el refresh token y devuelve un access token nuevo. La sesión vence a los 30 días del login aunque se siga renovando. Reutilizar un refresh token ya rotado (fuera de un margen de 10 s) revoca todas las sesiones del usuario; uno solo revocado (por ejemplo tras salir) da 401 sin revocar nada más.
- `POST /api/publico/auth/salir`: revoca la sesión y borra la cookie (204). El access token ya emitido sigue siendo válido hasta que vence (máximo 15 min); restablecer la contraseña, en cambio, lo invalida al momento.
- `GET /api/yo`: datos del usuario de la sesión. Enviar `Authorization: Bearer <token>`.

## Recuperar contraseña (F1-05)

- `POST /api/publico/auth/recuperar-contrasena` con `{ "email": "..." }`: responde siempre 202 con el mismo mensaje, exista o no la cuenta. La búsqueda de la cuenta y el envío se hacen en segundo plano, para que tampoco el tiempo de respuesta lo revele. Solo reciben enlace las cuentas activas con contraseña (clientes, barberos y admins). Límites: 10 solicitudes por IP cada hora (luego 429 con `Retry-After`); por correo, 3 cada hora y al menos 2 minutos entre una y otra, y en total 30 enlaces por minuto. Al superar el límite por correo o el total **no** hay 429: se responde el mismo 202 pero no se envía nada (el total deja además un aviso en el log).
- El correo lleva el enlace `<FRONTEND_URL>/restablecer-contrasena#token=<token>` (el token va en el fragmento, que el navegador no envía a ningún servidor). Vence a los 30 minutos, es de un solo uso y pedir otro invalida los anteriores. En la base solo se guarda el hash SHA-256 del token (tabla `token_recuperacion`); una tarea diaria borra los vencidos.
- `POST /api/publico/auth/restablecer-contrasena` con `{ "token": "...", "contrasena": "..." }`: cambia la contraseña (mismas reglas que el registro), cierra al momento todas las sesiones del usuario y responde 204 sin iniciar sesión: se revocan los refresh tokens y sube `usuario.version_credenciales`, así que los access tokens ya emitidos (claim `vc`) reciben 401 desde la siguiente petición y ningún refresh token anterior vuelve a renovar, aunque se haya creado en un login o una renovación simultáneos. Además reinicia los fallos de login de ese correo (no los de la IP). Enlace desconocido, vencido, usado o invalidado: 400 con un mensaje genérico. Máximo 10 intentos por IP cada hora.

**Correos: hasta F1-09 (Brevo) no se envía ningún correo, tampoco en producción.** El módulo `correos` expone la interfaz `EnvioCorreos`; su única implementación por ahora (`EnvioCorreosEnLog`) solo escribe en el log. Con el perfil `dev` escribe el correo completo, enlace incluido, para poder probar el flujo (`CORREOS_LOG_CONTENIDO`, propiedad `barberia.correos.log-contenido`: true en dev, false por defecto; con true fuera de dev la app no arranca); en cualquier otro entorno solo registra el tipo de correo, sin destinatario ni enlace. Si un envío falla, el log lleva solo el tipo de correo y la clase de la excepción.

Variables opcionales (ver `application.yml`): `JWT_DURACION` (15m), `JWT_CACHE_VERSION_CREDENCIALES` (30s, máximo 1m: cuánto se guarda en memoria la versión de credenciales para validar access tokens), `REFRESCO_DURACION` (7d), `REFRESCO_DURACION_MAXIMA_SESION` (30d), `REFRESCO_GRACIA` (10s), `REFRESCO_COOKIE_SEGURA` (true; false solo en el perfil dev), `LOGIN_VENTANA` (15m), `LOGIN_MAX_FALLOS_CORREO_IP` (5), `LOGIN_MAX_FALLOS_CORREO` (20), `LOGIN_MAX_FALLOS_IP` (50), `REGISTRO_MAX_POR_IP` (10), `REGISTRO_VENTANA` (1h), `RECUPERACION_VENTANA` (1h), `RECUPERACION_MAX_SOLICITUDES_CORREO` (3), `RECUPERACION_ESPERA_MINIMA_CORREO` (2m), `RECUPERACION_MAX_SOLICITUDES_IP` (10), `RECUPERACION_MAX_ENCOLADAS_POR_MINUTO` (30), `RECUPERACION_MAX_RESTABLECER_IP` (10), `RECUPERACION_LIMPIEZA_CRON` (`0 40 4 * * *`), `CORREOS_LOG_CONTENIDO` (false; true solo con el perfil dev).

### Despliegue
- `FRONTEND_URL` es obligatoria fuera del perfil `dev` (desde F1-05): URL `https` del frontend sin `/` final, por ejemplo `https://app.<dominio>`. Sin ella la app no arranca. Se usa en los enlaces de los correos. Debe tener el mismo origen que el que se pone en `CORS_ORIGINS` (mismo esquema, host y puerto).
- Hosting del frontend: necesita *fallback* de SPA (cualquier ruta, como `/restablecer-contrasena`, sirve `index.html`), y conviene enviar `Referrer-Policy: no-referrer` y una `Content-Security-Policy` (la página de restablecer maneja un token de un solo uso).
- `JWT_SECRET` es obligatorio (mínimo 32 caracteres): sin él, o con el secreto de desarrollo, la app no arranca fuera del perfil `dev`. Tampoco arranca fuera de `dev` con `REFRESCO_COOKIE_SEGURA=false`, ni con el perfil `dev` en Railway (si existe `RAILWAY_ENVIRONMENT`).
- Frontend y API deben compartir dominio registrable (por ejemplo `app.<dominio>` y `api.<dominio>`): la cookie del refresh token es `SameSite=Strict` y **no** se usará `SameSite=None`. Dos subdominios de `*.up.railway.app` no sirven (es un sufijo público).
- Tras desplegar, verificar que `request.getRemoteAddr()` da la IP real del cliente detrás del proxy de Railway (la usa el límite de intentos). Se usa `server.forward-headers-strategy: native`; si el proxy no está en los rangos internos por defecto, ajustar `server.tomcat.remoteip.internal-proxies`.

Acceso por prefijo: `/api/publico/**` libre, `/api/admin/**` ADMIN, `/api/barbero/**` BARBERO o ADMIN, `/api/cliente/**` CLIENTE; el resto de `/api` pide sesión.

Usuarios de desarrollo (perfil `dev`), contraseña `Barberia2026!`: `admin@barberia.test`, `luis@barberia.test` (barbero), `cliente@barberia.test`.

En producción configura `JWT_SECRET` (mínimo 32 caracteres).
