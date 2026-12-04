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

- `POST /api/publico/auth/registro`: crea la cuenta de un cliente y devuelve la sesión. Si el correo ya reservó como invitado, su ficha pasa a la cuenta.
- `POST /api/publico/auth/login`: devuelve `{ token, expiraEn, usuario }`.
- `GET /api/yo`: datos del usuario de la sesión. Enviar `Authorization: Bearer <token>`.

Acceso por prefijo: `/api/publico/**` libre, `/api/admin/**` ADMIN, `/api/barbero/**` BARBERO o ADMIN, `/api/cliente/**` CLIENTE; el resto de `/api` pide sesión.

Usuarios de desarrollo (perfil `dev`), contraseña `Barberia2026!`: `admin@barberia.test`, `luis@barberia.test` (barbero), `cliente@barberia.test`.

En producción configura `JWT_SECRET` (mínimo 32 caracteres).
