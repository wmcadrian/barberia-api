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

## Variables de entorno

Ver `.env.example`. `CORS_ORIGINS` debe incluir la URL del frontend (`http://localhost:4200` en desarrollo).

## Autenticación (F1-03 / F1-04)

- `POST /api/publico/auth/registro`: crea la cuenta de un cliente y devuelve la sesión. La cuenta recibe una ficha de cliente propia; si ese correo ya reservó como invitado, su ficha no se une ni se copia hasta que exista la verificación del correo.
- `POST /api/publico/auth/login`: devuelve `{ token, expiraEn, usuario }` (access token de 15 min) y la cookie httpOnly `__Secure-refresco_sesion` (7 días, `Secure`, `Path=/api/publico/auth`, `SameSite=Strict`; en el perfil dev sin Secure se llama `refresco_sesion`). El access token lleva solo `sub` (id de usuario) y `roles`, no el correo. En 15 min se permiten como máximo 5 fallos por correo+IP, 20 por correo y 50 por IP; luego 429 con `Retry-After`. Las IPv6 cuentan por su prefijo /64.
- `POST /api/publico/auth/registro`: máximo 10 por IP (IPv6 por /64) cada hora; luego 429.
- `POST /api/publico/auth/renovar`: con la cookie, rota el refresh token y devuelve un access token nuevo. La sesión vence a los 30 días del login aunque se siga renovando. Reutilizar un refresh token ya rotado (fuera de un margen de 10 s) revoca todas las sesiones del usuario; uno solo revocado (por ejemplo tras salir) da 401 sin revocar nada más.
- `POST /api/publico/auth/salir`: revoca la sesión y borra la cookie (204). El access token ya emitido sigue siendo válido hasta que vence (máximo 15 min).
- `GET /api/yo`: datos del usuario de la sesión. Enviar `Authorization: Bearer <token>`.

Variables opcionales (ver `application.yml`): `JWT_DURACION` (15m), `REFRESCO_DURACION` (7d), `REFRESCO_DURACION_MAXIMA_SESION` (30d), `REFRESCO_GRACIA` (10s), `REFRESCO_COOKIE_SEGURA` (true; false solo en el perfil dev), `LOGIN_VENTANA` (15m), `LOGIN_MAX_FALLOS_CORREO_IP` (5), `LOGIN_MAX_FALLOS_CORREO` (20), `LOGIN_MAX_FALLOS_IP` (50), `REGISTRO_MAX_POR_IP` (10), `REGISTRO_VENTANA` (1h).

### Despliegue
- `JWT_SECRET` es obligatorio (mínimo 32 caracteres): sin él, o con el secreto de desarrollo, la app no arranca fuera del perfil `dev`. Tampoco arranca fuera de `dev` con `REFRESCO_COOKIE_SEGURA=false`, ni con el perfil `dev` en Railway (si existe `RAILWAY_ENVIRONMENT`).
- Frontend y API deben compartir dominio registrable (por ejemplo `app.<dominio>` y `api.<dominio>`): la cookie del refresh token es `SameSite=Strict` y **no** se usará `SameSite=None`. Dos subdominios de `*.up.railway.app` no sirven (es un sufijo público).
- Tras desplegar, verificar que `request.getRemoteAddr()` da la IP real del cliente detrás del proxy de Railway (la usa el límite de intentos). Se usa `server.forward-headers-strategy: native`; si el proxy no está en los rangos internos por defecto, ajustar `server.tomcat.remoteip.internal-proxies`.

Acceso por prefijo: `/api/publico/**` libre, `/api/admin/**` ADMIN, `/api/barbero/**` BARBERO o ADMIN, `/api/cliente/**` CLIENTE; el resto de `/api` pide sesión.

Usuarios de desarrollo (perfil `dev`), contraseña `Barberia2026!`: `admin@barberia.test`, `luis@barberia.test` (barbero), `cliente@barberia.test`.

En producción configura `JWT_SECRET` (mínimo 32 caracteres).
