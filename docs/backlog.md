# Backlog — Sistema de barbería

Copia de trabajo del backlog para los agentes de código. La misma copia está en `barberia-api` y `barberia-web`:
si cambias una, cambia la otra. Al terminar una historia, marca sus criterios y su estado.

- `[x]` criterio cumplido y probado · `[ ]` pendiente.
- Una historia puede tener parte en el backend y parte en el frontend; está **Hecha** cuando ambas lo están.
- Tamaño: S (pequeña), M (mediana), L (grande).

## Fases

| Fase | Nombre | Contenido | Estado |
|---|---|---|---|
| 1 | Base técnica | Autenticación con roles múltiples, configuración, auditoría, backups y CI | En curso |
| 2 | Núcleo de citas | Servicios, barberos con su Yape, horarios, bloqueos y cálculo de disponibilidad | En curso |
| 3 | Reserva y pago (MVP) | Reserva, adelanto, validación, comprobante, búsqueda, cancelación, adelantos por devolver y correos | Pendiente |
| 4 | Mejoras | Cuentas y fidelización, lista de espera y marketing | Pendiente |

## Pendientes del negocio (bloquean la salida a producción, no el desarrollo)

- Nombre real de la barbería, logo y dominio.
- Datos reales de servicios, barberos, horarios y Yape.
- Quién probará el sistema antes de lanzarlo.
- Consultas legales: libro de reclamaciones virtual y registro del banco de datos personales.

---

## Fase 1 — Base técnica

### F1-01 · Repositorio, CI y despliegue · Técnico · M · En curso
Como desarrollador, quiero el repositorio con el backend en Spring Boot, el frontend en Angular, CI y despliegue en Railway, para entregar desde el primer día.
- [x] Las pruebas corren en cada push (GitHub Actions)
- [ ] Despliegue automático al entorno de desarrollo en Railway — *necesita que Adrian cree el proyecto en Railway*
- [x] Postgres local con Docker Compose
- [x] Variables de entorno documentadas (`.env.example`)

### F1-02 · Migraciones iniciales · Técnico · M · Hecho
Como desarrollador, quiero las migraciones iniciales de la base de datos, para trabajar sobre el modelo acordado.
- [x] Migraciones con Flyway de todas las tablas del modelo
- [x] Restricción EXCLUDE para citas activas del mismo barbero
- [x] Datos semilla: sede, servicios y barberos de ejemplo

### F1-03 · Iniciar sesión · A13 · M · Hecho
Como usuario, quiero iniciar sesión con email y contraseña, para entrar a mi parte del sistema.
- [x] Contraseñas con BCrypt
- [x] JWT de vida corta con refresh token — *access token de 15 min; refresh token rotativo en cookie httpOnly, guardado como hash, con detección de reutilización; renovación y cierre de sesión*
- [x] Límite de intentos de login — *por correo+IP, por correo y por IP (IPv6 agrupada por /64); 429 con `Retry-After`*
- [x] Mensaje de error genérico (no revela si el email existe)
- [x] Frontend: pantallas de login y registro, sesión, interceptor y guards

Endpoints: `POST /api/publico/auth/{login,registro,renovar,salir}`, `GET /api/yo`.

Pendientes anotados por la auditoría de seguridad (no bloquean la historia):
- **Bloqueo de cuentas ajenas**: con 20 fallos en 15 min contra un correo, cualquiera bloquea el login de esa cuenta. Decidir alternativa (CAPTCHA, dispositivo conocido) antes de producción.
- **Correo sin verificar**: el registro responde 409 si el correo existe (revela cuentas) y permite ocupar un correo ajeno. Resolver junto con la verificación de correo; recién ahí unir la cuenta con la ficha de invitado del mismo correo (V3 quitó esa unión).
- **Contadores en memoria**: se reinician en cada despliegue y exigen una sola instancia; con CGNAT móvil muchos usuarios comparten IP.
- **Desactivar cuenta**: el access token sigue valiendo hasta 15 min.
- **Contraseñas débiles** y fechas de nacimiento absurdas (p. ej. año 0001) se aceptan.
- **Despliegue (F1-01)**: fijar `server.tomcat.remoteip.internal-proxies` con el rango de Railway y comprobar la IP real; front y API en un dominio propio (la cookie es `SameSite=Strict` y `*.up.railway.app` no comparte sitio); `apiUrl` de producción del front y `CORS_ORIGINS`.

### F1-04 · Usuario con varios roles · A13 · M · En curso
Como dueño, quiero que un usuario pueda ser admin y barbero a la vez, para usar el sistema con un solo acceso.
- [x] Un usuario puede tener varios roles
- [ ] El menú muestra lo que permite cada rol (frontend)
- [x] Cada endpoint verifica el rol (por prefijo de ruta)
- [ ] Prueba: un barbero no puede ver citas de otro barbero — *se escribe cuando existan los endpoints de citas (F2-09)*

### F1-05 · Recuperar contraseña · A13 · S · Hecho
Como usuario, quiero recuperar mi contraseña por email, para volver a entrar si la olvido.
- [x] Enlace de un solo uso, válido 30 minutos — *token en el fragmento `#token=`, guardado como hash; pedir otro invalida el anterior*
- [x] El mismo flujo para clientes, barberos y admins
- [x] El mensaje no revela si el email existe — *202 idéntico (también al superar el límite por correo); la búsqueda y el envío van en segundo plano*

Endpoints: `POST /api/publico/auth/recuperar-contrasena` y `/restablecer-contrasena`. Pantallas: `/cuenta/recuperar-contrasena` y `/restablecer-contrasena`.
Al restablecer se cierran todas las sesiones al momento (versión de credenciales en el JWT y en los refresh tokens) y se vuelve al login.

Pendientes (no bloquean la historia):
- **Envío real del correo**: programado en F1-09; falta la cuenta de Brevo. Desde F1-09 hay además topes de 24 h: 100 en total, 5 por destinatario y 3 por correo + IP.
- **Despliegue (F1-01)**: `FRONTEND_URL` (https, obligatoria fuera de dev) con el mismo origen que `CORS_ORIGINS`; añadirla a `.env.example`. El hosting del frontend necesita fallback de SPA y conviene `Referrer-Policy: no-referrer` y CSP.
- **Abuso de los límites** (auditoría, Bajo): con muchas IP se puede agotar el cupo global de 30 solicitudes/min o adelantarse con 3 solicitudes al correo de una víctima; añadir alerta/métrica sobre los descartes.
- **Una sola instancia**: la caché de versión de credenciales (30 s) y los límites viven en memoria; fijar 1 réplica en Railway o pasar a estado compartido.
- **Base caída**: las peticiones con token dan 500 en vez de 503 (falla cerrado, no es un hueco).
- **Textos por confirmar**: "Escribe el correo de tu cuenta y te enviaremos un enlace para crear una contraseña nueva." y "Tu contraseña se cambió. Inicia sesión con tu nueva contraseña."

### F1-06 · Horario y reglas del negocio · A6 · M · Hecho
Como admin, quiero configurar el horario y las reglas del negocio, para que la disponibilidad y los plazos sigan lo que decida la barbería.
- [x] Horario de apertura y feriados — *un tramo por día o cerrado; feriados de día completo*
- [x] Inicios cada 30 min, margen de 10 min, anticipación de 1 h, máximo de 30 días — *valores por defecto, editables por el admin*
- [x] Adelanto S/ 10, 20 min para pagar, 2 h para validar, cancelación hasta 24 h antes — *ídem*
- [x] Zona horaria America/Lima — *fija (`ZonaNegocio`), solo lectura*
- [x] Cada cambio queda en la auditoría — *servicio mínimo de auditoría (solo `ValorAuditable`, tabla de solo inserción); F1-07 añade retención y pantalla*

Endpoints: `/api/admin/configuracion/{reglas,horario,feriados}` y `GET /api/publico/configuracion`. Pantalla: `/admin/configuracion` (solo ADMIN).
Límites de las reglas aprobados por el usuario (en la API y en CHECK de V6): intervalo 5/10/15/20/30/60/120 min, margen 0–60, anticipación 0–1440 min, 1–365 días, adelanto S/ 0–500, pagar 5–120 min, validar 1–48 h, cancelar 0–168 h, tolerancia 0–60 min, 1–10 citas activas.

Pendientes y decisiones para después:
- **Choques con citas (fase 2)**: decidido por el usuario — crear un feriado o cerrar/acortar un día con citas activas se **rechaza con aviso** mostrando las citas afectadas.
- **Reglas combinadas**: no se valida que, p. ej., pagar + validar quepan en la anticipación; lo resuelven las historias de reserva y pago.
- **Invitados en la auditoría**: el nombre del actor invitado debe salir de la cita guardada, nunca de la petición.
- **Producción**: en una base nueva la sede arranca sin horario (todo cerrado) hasta que el admin lo configure.
- **Frontend**: las horas usan el selector nativo (puede no verse en 12 h como el prototipo); la lista de feriados no tiene paginación. (El aviso de presupuesto del paquete inicial se subió a 550 kB en F1-07, por decisión del usuario.)
- **Edición mientras se guarda (visto en F2-01)**: en Reglas, lo que se escribe antes de que responda el servidor se puede perder. Corregirlo como en `servicio-pagina` y revisar Horario.
- **Valores extremos (visto en F2-01)**: revisar si un adelanto como `1e2147483647` da 500 y si una descripción de feriado con miles de espacios tarda demasiado, como pasaba en Servicios. Solo lo podría enviar un admin.
- **Textos por confirmar**: etiquetas de las reglas, avisos ("Reglas guardadas.", "Feriado borrado.", …), diálogos de borrar feriado y de cambios sin guardar.

### F1-07 · Auditoría · A15 · M · Hecho
Como admin, quiero un registro de auditoría, para saber quién cambió qué y cuándo.
- [x] Registra acciones sobre citas, pagos, horarios, servicios y configuración — *configuración (reglas, horario, feriados) auditada; por decisión del usuario, citas, pagos, servicios y horarios de barbero los registra cada historia (criterio "Los cambios quedan en la auditoría (F1-07)" añadido a cada una): llamar a `AuditoriaService.registrar` y añadir la entidad y sus campos a `EntidadAuditada`*
- [x] Guarda usuario, fecha, valor anterior y valor nuevo — *la fecha la pone la base; solo tipos `ValorAuditable`, sin datos personales*
- [x] Se conserva 12 meses — *por decisión del usuario, una tarea diaria (04:50 Lima) borra lo de más de 12 meses; el corte está fijo en la base y nada más reciente se puede borrar ni modificar*
- [x] Pantalla de consulta en el admin — *`/admin/auditoria`: filtros por entidad, acción y fechas, paginación en la URL, detalle con nombres legibles del catálogo*

Endpoints: `GET /api/admin/auditoria` y `GET /api/admin/auditoria/catalogo`.

Pendientes (no bloquean la historia):
- **Roles de base de datos (despliegue, F1-01)**: hoy la API y Flyway usan el mismo usuario, dueño de las tablas, así que quien obtenga esas credenciales puede saltarse la protección de la auditoría. Crear en Railway un rol dueño y otro para la API (SQL en el README; `FLYWAY_USER`/`FLYWAY_PASSWORD`). Al hacerlo: en Railway el usuario por defecto es `postgres` y `REASSIGN OWNED` no sirve (cambiar dueño objeto por objeto, `purgar_auditoria()` incluida); dar los permisos por defecto antes de la primera migración; idealmente correr las migraciones en un paso aparte para que las credenciales del dueño no vivan en la API. Añadir una prueba con un rol que no sea dueño.
- **Filtros por usuario y por registro**: el backend acepta `usuarioId` y `entidadId`, pero la pantalla todavía no los ofrece.
- **Textos por confirmar**: etiquetas del catálogo ("Creación", "Modificación", "Eliminación", nombres de campos) y textos de la pantalla ("Quién cambió qué y cuándo. Fechas y horas de Lima.", "Ver cambios", …).

### F1-08 · Copias de seguridad · A16 · S · En curso
Como dueño, quiero copias de seguridad diarias, para no perder datos.
- [ ] pg_dump diario al almacenamiento de archivos — *programado y probado en local contra un S3 simulado; falta crear Railway y Cloudflare R2 y verlo correr allí a diario*
- [x] Retención de 7 días — *la de hoy y las de los 7 anteriores; solo borra tras verificar la copia nueva*
- [x] Prueba de restauración documentada — *guía y registro en `copias/README.md` de `barberia-api`; hecha en local, falta repetirla con R2 real*

Decisiones del usuario: tarea aparte en Railway (03:30 de Lima, propuesta), copias cifradas con clave pública (la privada, fuera de línea: si se pierde, no se pueden restaurar) y aviso externo opcional (`COPIAS_AVISO_URL`).

Pendientes:
- **Cuentas**: crear Railway (F1-01) y R2, y completar la lista "Comprobar la puesta en marcha" de `copias/README.md` (incluye el bloqueo de borrado del bucket, obligatorio).
- **SHA-256 de cada copia**: hace falta para restaurar y solo queda en los logs de Railway (3, 7 o 30 días según el plan); apuntarlo aparte cada semana, o cada 3 días con el plan Free.
- **PostgreSQL 17**: la base de Railway debe ser de esa versión; al subirla, cambiar también el cliente en `copias/Dockerfile`.
- **Tokens nuevos**: cuando se usen `token_gestion` y `token_acceso` (fase 3), añadirlos al paso de invalidar sesiones de la restauración.

### F1-09 · Correos por API · A8 · M · En curso
Como sistema, quiero enviar correos por API, para avisar a clientes y barberos.
- [ ] Integración con Brevo (plan gratuito para pruebas) — *programada y probada contra un Brevo simulado; falta la cuenta, la API key y el dominio de Adrian para probarla de verdad*
- [x] Reintento ante fallos — *hasta 8 intentos con espera creciente; los pendientes se guardan cifrados y sobreviven a un reinicio*
- [x] Cada envío queda registrado — *tabla `email_enviado`; por decisión del usuario se borra a los 90 días*
- [x] Plantilla base con la marca — *diseño del prototipo, nombre "Barbería" configurable (`MARCA_NOMBRE`) y sin logo; ningún correo la usa todavía*

Decisión del usuario: el correo de contraseña va solo en texto, porque Brevo reescribe los enlaces del HTML para contar clics. Cada `TipoCorreo` nuevo debe elegir: con enlace de un solo uso (F2-02, F3-18), en solo texto.

Pendientes:
- **Antes del primer envío real** (README, "Configurar Brevo"): "Never store previews", verificación en dos pasos, IP autorizadas, y dominio con SPF/DKIM. La `BREVO_API_KEY` permite leer los correos enviados: es un secreto de nivel administrador.
- **Prueba con Brevo real**: que el enlace llegue sin reescribir y con su `#token=`, que acepte un solo tipo de cuerpo, y el aspecto en Gmail y Outlook.
- **`.env.example`**: añadir las variables nuevas (lo hace Adrian; el texto está en el resumen de la historia). `CORREOS_CLAVE_CIFRADO` es obligatoria fuera de `dev`, y la `DB_URL` de producción debe acabar en `?logServerErrorDetail=false`.
- **Abuso del tope diario**: con dos o más IP todavía se puede dejar a alguien sin recuperar su contraseña hasta 24 h; la solución de fondo es verificar el correo al registrarse.
- **F3-18**: poder descartar los correos pendientes de una sola cita, no todos los del cliente.
- **Borrado de clientes**: Brevo guarda datos aparte; al borrar un cliente habrá que borrarlos también allí.

### F1-10 · Archivos fuera de la base de datos · Técnico · S · En curso
Como sistema, quiero guardar imágenes fuera de la base de datos, para manejar QR, fotos y capturas.
- [ ] Subida a R2 con URLs prefirmadas — *programado y probado contra un S3 simulado; falta la cuenta de Cloudflare R2 de Adrian y probarlo allí*
- [x] Valida tipo de archivo y tamaño máximo — *JPG, PNG y WebP de hasta 5 MB; se comprueban el tamaño y los primeros bytes reales, no solo lo declarado*
- [x] Las capturas de pago se borran 30 días después de la cita — *tarea diaria; probada con datos insertados a mano, porque el flujo de pago llega en F3-04*

Decisiones del usuario:
- Imágenes de hasta 5 MB, solo JPG, PNG o WebP; las HEIC se rechazan con un mensaje claro.
- La captura de un pago solo la ven el barbero de la cita y el admin, con enlaces de pocos minutos; el cliente no.
- Los 30 días cuentan desde la fecha de la cita, también si se canceló.

Todavía no hay endpoints ni pantallas: los añaden F2-02 (foto y QR) y F3-04/F3-05 (capturas) con el servicio `ArchivosService`. Cómo usarlo: sección Imágenes del skill `api-rest` de `barberia-api`.

Pendientes:
- **R2 real**: crear un bucket y un token distintos de los de las copias (F1-08), poner las variables `ARCHIVOS_S3_*` en Railway y completar la lista "Prueba con R2 real" del README de `barberia-api`.

### F1-11 · Componentes base en Angular · Técnico · M · Hecho
Como desarrollador, quiero los componentes base en Angular, para construir todas las pantallas con el mismo diseño.
- [x] Botón, campo, tarjeta, horario, hoja modal y etiqueta de estado (sobre Angular Material) — *en `src/app/shared` de `barberia-web`; el horario usa botones de opción nativos con los tokens del tema*
- [x] Colores y tipografía del prototipo (tema oscuro "Oscuro clásico") — *Playfair Display e Inter autoalojadas; por decisión del usuario se ajustaron tres tonos para cumplir WCAG AA: texto del botón de peligro, etiqueta de peligro y borde de los campos*
- [x] Usable desde 360 px de ancho — *comprobado en Chrome a 360 px en todas las pantallas actuales, sin prueba automática*

Las pantallas de cuenta, inicio y admin ya usan las piezas. Cómo usarlas: skill `ui-angular-material` de `barberia-web`.

Pendientes (no bloquean la historia):
- **Sin probar**: AXE, lector de pantalla, Safari, Firefox y un celular real.
- **Calendario**: los nombres accesibles de sus botones siguen en inglés ("Open calendar", "Previous month"); ya era así antes de esta historia.

---

## Fase 2 — Núcleo de citas

### F2-01 · Servicios · A3 · M · Hecho
Como admin, quiero gestionar los servicios, para que el cliente elija qué reservar.
- [x] Nombre, descripción, duración, precio y barberos que lo realizan
- [x] El precio no puede ser menor a S/ 10
- [x] Un servicio inactivo no aparece al reservar — *no sale en `GET /api/publico/servicios`; la pantalla de reserva es de F3-01, que debe aplicar la misma regla al crear la cita*
- [x] Los cambios de precio o duración aplican solo a citas nuevas — *cada cita guarda su precio y sus horas; probado que editar el servicio no las toca*
- [x] Los cambios quedan en la auditoría (F1-07)

Endpoints: `/api/admin/servicios` (con `activar` y `desactivar`), `GET /api/admin/barberos` y `GET /api/publico/servicios`. Pantalla: `/admin/servicios` (solo ADMIN).

Decisiones del usuario:
- Duración de 5 a 240 minutos, de 5 en 5.
- Los servicios no se borran: se desactivan y se pueden reactivar.
- Un servicio activo sin barbero se guarda, pero no se ofrece, y el admin ve el motivo.
- No hay dos servicios con el mismo nombre, tampoco inactivos.

Pendientes (no bloquean la historia):
- **Yape**: ya se aplica la regla de F2-02; solo se ofrece un servicio con un barbero activo que tenga número de Yape.
- **Dos admins a la vez**: gana el último que guarda, sin aviso; los dos cambios quedan en la auditoría.
- **Sin probar**: la pantalla en un navegador contra el backend real (las respuestas de la API real sí se compararon con la web), lector de pantalla, AXE y un celular real.

### F2-02 · Barberos con su Yape · A4 · L · Pendiente
Como admin, quiero registrar a los barberos con su Yape, para que puedan recibir reservas y adelantos.
- [ ] Nombre, foto opcional, especialidad, servicios, número de Yape y QR — *por decidir: quitar la ubicación GPS de la foto antes de subirla, porque será pública (visto en F1-10)*
- [ ] El barbero recibe una invitación por email para crear su contraseña
- [ ] Sin Yape no aparece en la reserva en línea — *por decidir: si basta el número o también hace falta el QR, y qué pasa si el adelanto es S/ 0. Hoy F2-01 solo mira el número*
- [ ] No se puede desactivar a un barbero con citas futuras
- [ ] Los cambios quedan en la auditoría (F1-07)

### F2-03 · Horario semanal del barbero · A4 · M · Pendiente
Como admin, quiero definir el horario semanal y los descansos de cada barbero, para calcular su disponibilidad.
- [ ] Entrada, salida y descanso por día
- [ ] Días sin atención
- [ ] Los cambios quedan en la auditoría

### F2-04 · Bloqueos y vacaciones · A4 · M · Pendiente
Como admin, quiero bloquear horarios y registrar vacaciones, para que no se reserve cuando un barbero no está.
- [ ] Bloqueo por rango de fechas y horas, con motivo
- [ ] Muestra las citas afectadas antes de guardar
- [ ] Las citas afectadas se cancelan con aviso por email (el adelanto por devolver se conecta en F3-16)
- [ ] Los cambios quedan en la auditoría (F1-07)

### F2-05 · Cerrar el día · A4 · S · Pendiente
Como admin, quiero cerrar el día por un imprevisto, para cancelar de una vez las citas de todos los barberos.
- [ ] Funciona como un bloqueo de todos los barberos desde una hora
- [ ] Motivo incluido en el email a los clientes
- [ ] Muestra cuántas citas se afectan y cuántas tienen adelanto
- [ ] Los cambios quedan en la auditoría (F1-07)

### F2-06 · Disponibilidad real · A1 · L · Pendiente
Como cliente, quiero ver solo horarios realmente libres, para no reservar algo que no se puede atender.
- [ ] Inicios cada 30 min; cada cita ocupa la duración más 10 min de margen
- [ ] Respeta apertura, turnos, descansos, bloqueos, feriados, anticipación y máximo de días
- [ ] La disponibilidad de un día responde en menos de 500 ms
- [ ] Pruebas unitarias de casos borde

### F2-07 · "Cualquiera disponible" · A2 · M · Pendiente
Como cliente, quiero elegir "cualquiera disponible", para reservar sin importar el barbero.
- [ ] Asigna al barbero libre con menos citas ese día
- [ ] Si empatan, al de menos citas en la semana; luego por turno
- [ ] Pruebas de cada criterio de desempate

### F2-08 · Agenda diaria del admin · A1 · L · Pendiente
Como admin, quiero una agenda diaria con todos los barberos, para ver la operación del día.
- [ ] Una columna por barbero con las citas en su horario
- [ ] Colores por estado y leyenda
- [ ] Al hacer clic en una cita se abre su detalle

### F2-09 · Agenda del barbero · A1 · M · Pendiente
Como barbero, quiero ver mi agenda, para saber a quién atiendo.
- [ ] Solo sus citas, de 7 días atrás a 30 adelante
- [ ] Resumen del día: citas, completadas y pagos por validar
- [ ] Ve el teléfono de sus clientes

---

## Fase 3 — Reserva y pago (MVP)

### F3-01 · Armar la reserva · A2 · M · Pendiente
Como cliente, quiero elegir servicio, barbero, fecha y hora, para armar mi reserva.
- [ ] Pasos: servicio → barbero o "cualquiera" → fecha y hora
- [ ] Con "cualquiera", muestra el barbero asignado y permite cambiarlo
- [ ] Si inicia sesión a mitad, se conserva lo elegido

### F3-02 · Datos del invitado y política del adelanto · A2 · M · Pendiente
Como invitado, quiero dejar mis datos y aceptar la política del adelanto, para completar la reserva sin crear cuenta.
- [ ] Nombre, email escrito dos veces y teléfono de 9 dígitos que empieza con 9
- [ ] Casilla obligatoria: el adelanto no se devuelve si cancela o no asiste
- [ ] Aviso de privacidad y consentimiento (Ley 29733)
- [ ] Máximo 2 citas futuras activas por email o teléfono

### F3-03 · Horario separado mientras paga · P · L · Pendiente
Como cliente, quiero que mi horario quede separado mientras pago, para no perderlo.
- [ ] La cita queda "Pendiente de pago" y el horario se bloquea 20 minutos
- [ ] Contador visible; al salir de la pantalla de pago se pide confirmación y se libera
- [ ] Al vencer, el horario se libera solo
- [ ] Prueba: dos reservas simultáneas del mismo horario no quedan ambas

### F3-04 · Pagar el adelanto por Yape · P · M · Pendiente
Como cliente, quiero pagar el adelanto por Yape y enviar el número de operación, para confirmar mi cita.
- [ ] Muestra el QR y el número de Yape del barbero asignado y el monto exacto (S/ 10)
- [ ] Número de operación obligatorio y único en el sistema; captura opcional — *limitar cuántas subidas se piden por cita y por IP: el servicio de F1-10 no lo hace*
- [ ] Puede corregir el número mientras el pago esté por validar
- [ ] Muestra el código de reserva y "Buscar mi reserva"
- [ ] Los cambios quedan en la auditoría (F1-07)

### F3-05 · Validar pagos (barbero) · P · L · Pendiente
Como barbero, quiero validar los pagos que recibo, para confirmar las citas.
- [ ] Recibe un email y ve el aviso en su agenda
- [ ] Ve monto, número de operación y captura
- [ ] La captura solo la ven el barbero de la cita y el admin; otro barbero o el cliente reciben 404 (decidido en F1-10)
- [ ] Valida, o marca "Pago observado" con motivo
- [ ] Plazo de 2 h dentro del horario de atención, o hasta el inicio de la cita; si vence, se avisa al admin
- [ ] Los cambios quedan en la auditoría (F1-07)

### F3-06 · Reintento de pago observado · P · M · Pendiente
Como cliente, quiero un reintento si el barbero no encuentra mi pago, para no perder la reserva por un error.
- [ ] Email con el motivo y enlace para reenviar el número o la captura
- [ ] Un solo reintento, hasta 2 h o hasta el inicio de la cita
- [ ] Si se rechaza de nuevo o vence, la cita se cancela y se envía email
- [ ] Los cambios quedan en la auditoría (F1-07)

### F3-07 · Pagos por validar (admin) · P · M · Pendiente
Como admin, quiero ver los pagos por validar, para que ninguno quede olvidado.
- [ ] Lista con código, cliente, barbero, cita, número de operación y estado
- [ ] Los que llevan más de 2 h aparecen en rojo
- [ ] Puede validar con la confirmación del barbero
- [ ] Puede reactivar una cita rechazada por error si el horario sigue libre
- [ ] Los cambios quedan en la auditoría (F1-07)

### F3-08 · Comprobante de reserva · R · M · Pendiente
Como cliente, quiero un comprobante de mi reserva, para mostrarlo en el local y conservarlo.
- [ ] Código de 6 dígitos aleatorio y único
- [ ] Comprobante con QR, descargable en PDF como "Constancia de reserva · No es un comprobante de pago"
- [ ] Opción de agregar al calendario

### F3-09 · "Ver mi reserva" desde el correo · R · L · Pendiente
Como invitado, quiero abrir mi reserva desde el enlace del correo, para verla o gestionarla sin contraseña.
- [ ] Token aleatorio por cita; en la base solo se guarda su hash
- [ ] Más de 24 h: muestra "Cancelar"; menos de 24 h: "Avisar que no asistiré"
- [ ] Cita pasada: solo lectura; cancelada: muestra quién y cuándo
- [ ] Token que no coincide: "Este enlace no es válido" y opción de buscar con el código

### F3-10 · Cancelar o avisar inasistencia · A1 · M · Pendiente
Como cliente, quiero cancelar o avisar que no asistiré, para liberar el horario.
- [ ] Cancelar hasta 24 h antes; con menos de 24 h, solo avisar
- [ ] Ambos liberan el horario y avisan a la lista de espera
- [ ] El adelanto no se devuelve
- [ ] Email de constancia
- [ ] Los cambios quedan en la auditoría (F1-07)

### F3-11 · Buscar mi reserva con el código · R · S · Pendiente
Como cliente, quiero buscar mi reserva con el código, para recuperarla aunque no tenga el correo.
- [ ] Código + email o teléfono deben coincidir
- [ ] 5 intentos cada 15 minutos por dispositivo
- [ ] Funciona también con citas pasadas, en solo lectura

### F3-12 · Enlace con todas mis citas · R · S · Pendiente
Como invitado, quiero recibir un enlace con todas mis citas, para verlas sin cuenta.
- [ ] Enlace por email de un solo uso, válido 15 minutos
- [ ] Muestra todo el historial del email, en solo lectura
- [ ] El mensaje no revela si el email tiene citas

### F3-13 · Buscar por código o QR (local) · Q · M · Pendiente
Como admin o barbero, quiero buscar una reserva por código o escaneando el QR, para validarla cuando el cliente llega.
- [ ] Escribir el código o escanear el QR con la cámara
- [ ] Resultados: válida hoy (con saldo a cobrar), otro día, pago por validar, cancelada, no existe
- [ ] El barbero solo encuentra sus citas; si es de otro, ve con quién es, sin datos del cliente

### F3-14 · Cerrar citas · A1 · M · Pendiente
Como barbero, quiero cerrar mis citas, para registrar si se completaron.
- [ ] Completada o No asistió, desde 30 min antes del inicio
- [ ] Tolerancia de 15 minutos antes de "No asistió"
- [ ] Las citas sin cerrar pasan a "Sin cerrar" al día siguiente y se avisa al admin
- [ ] Los cambios quedan en la auditoría (F1-07)

### F3-15 · Cancelación por el admin · A1 · S · Pendiente
Como admin, quiero cancelar una cita en cualquier momento, para resolver imprevistos.
- [ ] Sin límite de plazo, con motivo
- [ ] Email al cliente con el motivo
- [ ] Si estaba pagada, crea un adelanto por devolver
- [ ] Los cambios quedan en la auditoría (F1-07)

### F3-16 · Adelantos por devolver · D · M · Pendiente
Como admin, quiero controlar los adelantos por devolver, para no olvidar lo que se debe a cada cliente.
- [ ] Se crean solos al cancelar la barbería una cita pagada (admin, bloqueo o cierre del día)
- [ ] También se pueden crear a mano
- [ ] Se cierran como "Devuelto" o "Se le dio otro horario", con nota, usuario y fecha
- [ ] Alerta si pasan 7 días pendientes
- [ ] Los cambios quedan en la auditoría (F1-07)

### F3-17 · Citas creadas por el admin · P · M · Pendiente
Como admin, quiero crear citas para clientes que llaman, para no obligarlos a reservar en línea.
- [ ] Sin pago en línea: "Adelanto pagado en el local" o "Sin adelanto"
- [ ] Busca al cliente o crea uno nuevo
- [ ] Email de confirmación opcional
- [ ] Los cambios quedan en la auditoría (F1-07)

### F3-18 · Correos de la reserva · A8 · M · Pendiente
Como cliente, quiero recibir los correos de mi reserva, para estar al tanto de cada cambio.
- [ ] Cita confirmada (funciona como comprobante), recordatorio, cancelación, pago observado, cancelada por pago no validado y cancelada por la barbería
- [ ] Recordatorio el día anterior a las 9:00; no se envía si se reservó con menos de 24 h
- [ ] Todos con el enlace "Ver mi reserva" y el código

### F3-19 · Ficha del cliente · A7 · M · Pendiente
Como admin o barbero, quiero ver la ficha del cliente, para atenderlo mejor.
- [ ] El cliente se identifica por su email
- [ ] Historial de citas con su estado
- [ ] Notas: el barbero ve todas y edita solo las de clientes que atendió
