# barberia-api

Backend del sistema de reservas de una barbería (una sede, solo español).
Frontend en otro repo: `barberia-web` (Angular). Requisitos y backlog: ver README.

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
- Toda historia (F1-xx, F2-xx, F3-xx) se entrega con pruebas y con `mvn verify` en verde.
- Zona horaria de negocio: `America/Lima`; en base de datos todo en UTC (`timestamptz`, `Instant`).
- Commits: `F1-03: descripción corta`.

## Skills del proyecto
- `spring-boot-capas`: cómo escribir controller, service, repository, entidades y DTOs.
- `api-rest`: rutas, roles, códigos HTTP y formato de errores.
- `base-de-datos`: migraciones, constraints y semillas.
- `pruebas-backend`: qué y cómo probar.

## Comandos
- `docker compose up -d`: PostgreSQL local.
- `mvn spring-boot:run -Dspring-boot.run.profiles=dev`: API con datos de prueba.
- `mvn verify`: compila y corre todas las pruebas (necesita Docker).
