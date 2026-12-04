# barberia-api

Backend del sistema de reservas de una barbería (una sede, solo español).
Frontend en otro repo: `barberia-web` (Angular).
Backlog con criterios de aceptación y estado de cada historia: `docs/backlog.md`.

## Stack
Java 21 · Spring Boot 4.1 (Web MVC, Security + OAuth2 Resource Server, Data JPA, Validation)
· PostgreSQL 17 · Flyway · Maven · JUnit 5 + Testcontainers · despliegue en Railway.

## Arquitectura
Monolito modular, **organizado por funcionalidad**, con capas MVC dentro de cada módulo:

```
com.barberia.<modulo>   citas · pagos · barberos · clientes · correos · configuracion · auditoria · seguridad
  XxxController  →  XxxService  →  XxxRepository  →  Xxx (entidad)
```

## Reglas que siempre aplican
- Código, nombres, mensajes y comentarios **en español** (sin tildes en identificadores).
- Cada cambio de base de datos es una migración Flyway nueva. Nunca editar una migración ya subida.
- Toda historia (F1-xx, F2-xx, F3-xx) se entrega con pruebas y con `./mvnw verify` en verde.
- Antes del commit de una historia: pasar el agente `revisor-historia`; si toca login, roles, pagos o datos
  de clientes, también `auditor-seguridad`. Luego marcar criterios y estado en `docs/backlog.md`
  (y en la copia de `barberia-web`).
- Zona horaria de negocio: `America/Lima`; en base de datos todo en UTC (`timestamptz`, `Instant`).
- Commits: `F1-03: descripción corta`.

## Implementación automática de historias
Desde este repo, `/hu` coordina todo: `/hu F1-05`, `/hu fase 1` o `/hu` (la siguiente pendiente).
Reparte a `implementador-backend` y `implementador-frontend`, pasa los revisores, actualiza el
backlog de ambos repos y hace un commit por repo. Pregunta al usuario solo lo que no está decidido y
pide permiso antes del push.

## Skills del proyecto
- `spring-boot-capas`: cómo escribir controller, service, repository, entidades y DTOs.
- `api-rest`: rutas, roles, códigos HTTP y formato de errores.
- `base-de-datos`: migraciones, constraints y semillas.
- `pruebas-backend`: qué y cómo probar.

## Comandos
- `docker compose up -d`: PostgreSQL local.
- `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`: API con datos de prueba (en Windows: `mvnw.cmd`).
- `./mvnw verify`: compila y corre todas las pruebas (necesita Docker Desktop abierto).
- Java 21 en `JAVA_HOME`; Maven lo descarga el wrapper.
