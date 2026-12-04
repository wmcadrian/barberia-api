---
name: pruebas-backend
description: Cómo escribir y correr pruebas en barberia-api (JUnit 5, Testcontainers con PostgreSQL real, MockMvc). Úsalo al terminar cualquier historia o corregir un error.
---

# Pruebas del backend

## Tipo de prueba
- **Integración** como regla: `@SpringBootTest @Import(TestcontainersConfiguration.class)`, contra
  PostgreSQL 17 real. Así se prueban también las constraints y las migraciones.
- Endpoints: `@AutoConfigureMockMvc` (paquete `org.springframework.boot.webmvc.test.autoconfigure`)
  y `MockMvc`. Leer JSON con `JsonPath.read(...)`.
- Unitarias puras (sin Spring) solo para cálculos aislados (ej. horarios disponibles, fidelización).

## Qué probar en cada historia
- El caso feliz y cada regla de negocio de los criterios de aceptación de la historia.
- Permisos: el rol correcto entra (200) y los demás reciben 401/403.
- Errores esperados: 400 por datos inválidos, 409 por choque de estado.

## Convenciones
- Clase `XxxTest` en el mismo paquete que lo probado; métodos con nombres en español que
  describen la regla: `registroDuplicadoDevuelve409()`.
- Datos únicos por prueba (correos con `UUID`) en lugar de borrar tablas compartidas.
- Las pruebas no dependen del orden ni de la semilla `dev`.

## Comando
`./mvnw verify` (necesita Docker encendido). El CI de GitHub corre lo mismo en cada push.
