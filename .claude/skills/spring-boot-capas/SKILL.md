---
name: spring-boot-capas
description: Cómo escribir controllers, services, repositories, entidades y DTOs en barberia-api. Úsalo al crear o modificar cualquier clase Java del backend.
---

# Capas en barberia-api

Cada módulo (`com.barberia.<modulo>`) tiene sus propias capas. Un archivo por clase,
todo dentro del paquete del módulo; no crear paquetes `controller/`, `service/` globales.

## Controller
- `@RestController`, sin lógica de negocio: valida, delega al service y devuelve.
- Recibe DTOs con `@Valid @RequestBody`. Nunca recibe ni devuelve entidades JPA.
- Códigos explícitos cuando no son 200: `@ResponseStatus(HttpStatus.CREATED)`.
- Usuario actual: `@AuthenticationPrincipal Jwt jwt` → `UUID.fromString(jwt.getSubject())`.

## Service
- Aquí viven las reglas de negocio y las transacciones (`@Transactional`, y
  `@Transactional(readOnly = true)` para lecturas).
- Errores de negocio: `throw new ResponseStatusException(HttpStatus.CONFLICT, "mensaje para el usuario")`.
  El mensaje va en español y se muestra tal cual en el frontend.
- Inyección por constructor (sin `@Autowired` en campos).
- Un módulo usa a otro **solo a través de su service público**, nunca su repository ni sus entidades.

## Repository
- `interface XxxRepository extends JpaRepository<Xxx, UUID>`.
- Métodos derivados (`findByEmailIgnoreCase`) o `@Query` en JPQL. SQL nativo solo si hace falta
  algo de PostgreSQL (rangos, `EXCLUDE`, etc.).

## Entidades
- `@Entity @Table(name = "...")` con nombres de columna explícitos (`@Column(name = "creado_en")`).
- `@Id UUID id` generado en Java (`UUID.randomUUID()` en el constructor).
- Constructor `protected` vacío para JPA + constructor público con lo obligatorio.
- Sin setters públicos: métodos con intención (`tokenRefresco.marcarUsado(ahora)`, `cita.cancelar(...)`).
- Fechas y horas: `Instant` (columnas `timestamptz`), fechas sin hora: `LocalDate`.
- Estados como `enum` con `@Enumerated(EnumType.STRING)`.

## DTOs
- `record` de Java, agrupados en `XxxDtos.java` del módulo.
- Validación con Jakarta (`@NotBlank`, `@Email`, `@Pattern`, `@Size`) y mensajes en español.
- Respuesta construida con un método estático `de(entidad)`.

## Tipos compartidos (paquete raíz `com.barberia`)
Lo que usan varios módulos y no es de ninguno va en el paquete raíz, no en un módulo ni en un `util/`:
- `ZonaNegocio`: zona `America/Lima` (`ZONA`, y `ID` para anotaciones). Única fuente de la zona.
- `ManejadorErrores`: errores de toda la API en Problem Details con `detail` en español (y `errores`
  por campo en los 400).
- `Pagina<T>`: respuesta de toda lista paginada (`?pagina=0&tamano=20`), construida con
  `Pagina.de(page, convertir)`; nunca devolver `Page` de Spring. Formato:
  `{ "contenido": [...], "pagina": 0, "tamano": 20, "totalElementos": 57, "totalPaginas": 3 }`
  (`pagina` desde 0; `totalPaginas` 0 si no hay elementos). Validar `pagina` con `@Min(0) @Max(...)` y
  `tamano` con `@Min(1) @Max(...)` para que el offset no desborde.
Añadir aquí un tipo nuevo solo si de verdad lo comparten módulos; si no, va en su módulo.

## Evitar
- Lombok (los records y constructores bastan).
- `ddl-auto` distinto de `validate`.
- Lógica en controllers o en entidades que dependa de otros módulos.
