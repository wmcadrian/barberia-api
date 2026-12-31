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
| `correos` | cola, envío por Brevo y registro de correos (A8) |
| `archivos` | imágenes en Cloudflare R2: fotos, QR y capturas de pago |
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
-- Que PostgreSQL no escriba en su propio log los valores de una fila rechazada (correos de clientes).
-- Solo puede hacerlo un superusuario:
ALTER ROLE barberia_owner  SET log_error_verbosity = 'terse';
ALTER ROLE barberia_api    SET log_error_verbosity = 'terse';
ALTER ROLE barberia_copias SET log_error_verbosity = 'terse';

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

- `POST /api/publico/auth/recuperar-contrasena` con `{ "email": "..." }`: responde siempre 202 con el mismo mensaje, exista o no la cuenta. La búsqueda de la cuenta y el envío se hacen en segundo plano, para que tampoco el tiempo de respuesta lo revele. Solo reciben enlace las cuentas activas con contraseña (clientes, barberos y admins). Límites: 10 solicitudes por IP cada hora (luego 429 con `Retry-After`); por correo, 3 cada hora y al menos 2 minutos entre una y otra; por correo desde una misma IP, 3 cada 24 horas; y en total 30 enlaces por minuto; además, en las últimas 24 horas, 5 correos por destinatario y 100 en total, para no agotar el cupo diario de Brevo. Al superar el límite por correo o el total **no** hay 429: se responde el mismo 202 pero no se envía nada y el enlace anterior sigue valiendo (los totales dejan además un aviso en el log: el diario, un `ERROR` por hora como mucho).
- **Si alguien agota los 5 correos diarios de otra persona**, esta no puede recuperar su contraseña hasta que pasen 24 horas. El límite por correo e IP impide hacerlo desde una sola IP, pero con dos o más sigue siendo posible (y con unas 20 cuentas, agotar el total de 100). Salida de emergencia: subir `RECUPERACION_MAX_DIARIO_CORREO` (o `RECUPERACION_MAX_DIARIO_TOTAL`) y reiniciar la API; el log dice qué tope se alcanzó. Volver a bajarlo después.
- El correo lleva el enlace `<FRONTEND_URL>/restablecer-contrasena#token=<token>` (el token va en el fragmento, que el navegador no envía a ningún servidor). Vence a los 30 minutos, es de un solo uso y pedir otro invalida los anteriores. En la base solo se guarda el hash SHA-256 del token (tabla `token_recuperacion`); una tarea diaria borra los vencidos.
- `POST /api/publico/auth/restablecer-contrasena` con `{ "token": "...", "contrasena": "..." }`: cambia la contraseña (mismas reglas que el registro), cierra al momento todas las sesiones del usuario y responde 204 sin iniciar sesión: se revocan los refresh tokens y sube `usuario.version_credenciales`, así que los access tokens ya emitidos (claim `vc`) reciben 401 desde la siguiente petición y ningún refresh token anterior vuelve a renovar, aunque se haya creado en un login o una renovación simultáneos. Además reinicia los fallos de login de ese correo (no los de la IP). Enlace desconocido, vencido, usado o invalidado: 400 con un mensaje genérico. Máximo 10 intentos por IP cada hora.

El correo se guarda en la cola (ver [Correos](#correos-f1-09)) en la misma transacción que crea el enlace y vence con él: nunca sale un enlace vencido. Si se pide otro o se cambia la contraseña antes de que salga, se descarta. Va solo en texto plano, sin la plantilla con la marca, porque Brevo cambia los enlaces del HTML por otros suyos.

Variables opcionales (ver `application.yml`): `JWT_DURACION` (15m), `JWT_CACHE_VERSION_CREDENCIALES` (30s, máximo 1m: cuánto se guarda en memoria la versión de credenciales para validar access tokens), `REFRESCO_DURACION` (7d), `REFRESCO_DURACION_MAXIMA_SESION` (30d), `REFRESCO_GRACIA` (10s), `REFRESCO_COOKIE_SEGURA` (true; false solo en el perfil dev), `LOGIN_VENTANA` (15m), `LOGIN_MAX_FALLOS_CORREO_IP` (5), `LOGIN_MAX_FALLOS_CORREO` (20), `LOGIN_MAX_FALLOS_IP` (50), `REGISTRO_MAX_POR_IP` (10), `REGISTRO_VENTANA` (1h), `RECUPERACION_VENTANA` (1h), `RECUPERACION_MAX_SOLICITUDES_CORREO` (3), `RECUPERACION_ESPERA_MINIMA_CORREO` (2m), `RECUPERACION_MAX_SOLICITUDES_IP` (10), `RECUPERACION_MAX_ENCOLADAS_POR_MINUTO` (30), `RECUPERACION_MAX_DIARIO_TOTAL` (100), `RECUPERACION_MAX_DIARIO_CORREO` (5), `RECUPERACION_MAX_DIARIO_CORREO_IP` (3), `RECUPERACION_MAX_RESTABLECER_IP` (10), `RECUPERACION_LIMPIEZA_CRON` (`0 40 4 * * *`). Las de correos están en su sección.

## Correos (F1-09)

Otro módulo pide un correo con `EnvioCorreos.enviar(...)` dentro de su transacción. Queda en `email_enviado` como `PENDIENTE`, con el contenido cifrado, y una tarea lo manda por la API de Brevo unos segundos después. Si la transacción se revierte, no sale; si se confirma, sobrevive a un reinicio. Al terminar se borra el contenido y queda el registro (tipo, destinatario, cita, estado, intentos, error y fechas) durante **90 días**; una tarea diaria borra lo anterior.

`ENVIADO` significa que Brevo lo aceptó, no que llegara: los rebotes y rechazos posteriores se ven en Brevo, en *Transactional → Logs*.

**Enlaces de un solo uso**: los tipos de correo que lo llevan van en solo texto (`TipoCorreo`, `soloTexto = true`): el de la contraseña y, cuando existan, la invitación del barbero y "Ver mi reserva". Su contenido necesita un párrafo que presente el enlace. Los demás usan la plantilla HTML con la marca. Cada petición a Brevo lleva un solo cuerpo, texto o HTML, como indica su guía.

### Variables

| Variable | |
| --- | --- |
| `CORREOS_CLAVE_CIFRADO` | **obligatoria** fuera de `dev`: 32 bytes en Base64 (`openssl rand -base64 32`). Sin ella la app no arranca |
| `BREVO_API_KEY` | sin ella la app arranca y lo avisa en el log, pero no envía nada: los correos esperan hasta vencer y pasan a `FALLIDO` |
| `CORREOS_REMITENTE` | correo del remitente verificado en Brevo; obligatorio si hay `BREVO_API_KEY` |
| `CORREOS_REMITENTE_NOMBRE` | opcional; por defecto, el nombre de la marca |
| `MARCA_NOMBRE` | opcional (`Barbería`): nombre en la cabecera y el pie de los correos |
| `BREVO_URL`, `BREVO_TIEMPO_MAXIMO` | opcionales (`https://api.brevo.com/v3`, `10s`). Fuera de `dev`, la URL solo puede ser la de Brevo o `localhost` |
| `CORREOS_ENVIO_CRON`, `CORREOS_PURGA_CRON` | opcionales (`*/5 * * * * *`: cada 5 s; `0 0 5 * * *`: a las 5:00 de Lima) |
| `CORREOS_LOG_CONTENIDO` | solo con el perfil `dev` (ahí es true): escribe en el log el correo completo, con su enlace, para probar sin Brevo. Con true fuera de `dev` la app no arranca |

### Configurar Brevo

**Antes del primer envío:**

1. Crear la cuenta, activar la **verificación en dos pasos** y esperar a que Brevo la apruebe para enviar.
2. En *Settings → Transactional emails → Retention rules*: elegir **Never store previews** y conservar los logs **1 mes** (el mínimo). Por defecto Brevo guarda los logs sin límite. El cambio de las vistas previas no afecta a los correos ya enviados, por eso va antes. Lo que guarde Brevo (destinatario, asunto, eventos) son datos personales que quedan **fuera de nuestra purga de 90 días**: si un cliente pide borrar los suyos, hay que borrarlos también allí.
3. En *Senders, Domains, IPs*: añadir el dominio propio y autenticarlo con los registros DNS que muestra Brevo (código de Brevo, DKIM y DMARC), y crear el remitente que irá en `CORREOS_REMITENTE`. Un dominio gratuito (gmail.com, outlook.com) no se puede autenticar. Si Brevo pide además un registro SPF, añadir el suyo al SPF que ya tenga el dominio: solo puede haber uno.
4. En *SMTP & API → API keys*, crear una clave (no una SMTP) y ponerla en `BREVO_API_KEY`. **Tratarla como un secreto de administrador**: permite leer correos enviados y, con un enlace de contraseña, tomar cuentas. Solo en las variables de Railway; si se filtra, borrarla en Brevo y crear otra. Brevo desactiva las claves que pasan 90 días sin usarse.
5. **IP autorizadas** (*Security → Authorized IPs*): lo preferible es una IP de salida fija para la API (comprobar si el plan de Railway la incluye), autorizarla y activar *Block unknown IP addresses* para las claves de API: así una clave filtrada no sirve desde otro sitio. Las que Brevo autoriza por su cuenta son rangos /24 enteros (256 direcciones), no IP sueltas: revisar la lista, quitar lo que sobre y dejar solo la IP fija. Sin IP fija hay que desactivar ese bloqueo, porque Brevo lo activa por su cuenta tras 30 días sin IP nuevas y dejaría de aceptar los envíos (401) al cambiar la de Railway.

**Prueba con la cuenta real**, pidiendo un enlace de contraseña con una cuenta propia:

- Llega, no cae en spam y el enlace funciona.
- En el **código fuente del mensaje recibido** (en Gmail, "Mostrar original"), la URL es la nuestra, entera y con su `#token=`, y Brevo no ha añadido una versión HTML con el enlace cambiado. El seguimiento de clics no se puede desactivar en el plan gratuito; que el texto plano se libre de él es lo que hay que confirmar aquí.
- Brevo acepta la petición con solo `textContent`; al estrenar el primer correo con la plantilla, comprobar lo mismo con solo `htmlContent` y ver su aspecto en Gmail y Outlook.

Plan gratuito: 300 correos al día. Al superarlos, Brevo los acepta igual y retiene hasta 1000 para más tarde (el resto los pierde): aquí constan como `ENVIADO`, pero un enlace de contraseña puede llegar ya vencido. También añade "Sent with Brevo" al pie.

### Fallos y reintentos

| Qué pasa | Qué se hace |
| --- | --- |
| Red, tiempo agotado, 5xx, 408, 425, `duplicate_request` | hasta 8 intentos, con esperas de 30 s, 1, 2, 4, 8, 16 y 32 min; después, `FALLIDO` |
| 429 | el correo se reintenta igual que en la fila anterior, y todo el envío se pausa lo que pida Brevo (`Retry-After`; 30 s si no lo dice, 1 h como mucho), con un aviso en el log |
| Clave, IP, créditos, cuenta, dominio sin autenticar o URL (401, 402, 403, 404, 405, 407, redirección, o un 400 con uno de esos códigos) | no es culpa del correo: no gasta intentos. Se pausa todo el envío (de 1 a 15 min) con un `ERROR` en el log, y se vuelve a probar. Al reiniciar la API se prueba enseguida |
| Otro 4xx (por ejemplo, destinatario no válido) | `FALLIDO` sin reintentar |
| Vence | `FALLIDO`. El enlace de contraseña vence a los 30 min; ningún correo espera más de 24 h |
| La API se cae a medio envío | a los 2 min se reintenta |

Duplicados: cada correo lleva su id como `idempotencyKey` y Brevo rechaza una repetición durante 30 min. Ese rechazo (`duplicate_parameter`) en un reintento se registra como `ENVIADO`, con una nota en `error`: dice que un intento anterior llegó. Quedan dos casos raros: que llegue dos veces, si Brevo lo aceptó sin que la API lo supiera y el reintento ocurre pasado ese plazo; y que conste como enviado sin haber salido, si Brevo registró la clave y falló después.

Para ver los problemas (el motivo nunca lleva el destinatario ni el contenido):

```sql
SELECT id, tipo, estado, intentos, error, creado_en FROM email_enviado
WHERE estado <> 'ENVIADO' ORDER BY creado_en DESC LIMIT 50;
```

Un `FALLIDO` no se puede reenviar, porque su contenido ya se borró. Corregir la causa y generar el correo de nuevo desde su origen (la contraseña, pidiendo otro enlace).

### Cambiar la clave de cifrado

Los pendientes cifrados con la clave anterior no se pueden leer con la nueva y pasan a `FALLIDO`. Cambiarla cuando no haya ninguno (`SELECT count(*) FROM email_enviado WHERE estado = 'PENDIENTE'`); lo ya enviado no se ve afectado. Si se filtró, cambiarla sin esperar: solo protege lo pendiente, también dentro de las copias de seguridad, y los enlaces de contraseña vencen a los 30 min.

## Imágenes (F1-10)

Las fotos, los QR de Yape y las capturas de pago se guardan en un bucket **privado** de Cloudflare R2; en la base solo queda su clave. El navegador las sube y las ve directamente en R2 con URLs prefirmadas de 5 minutos. Se admiten JPG, PNG y WebP de hasta 5 MB.

> **Estado**: probado contra un S3 simulado. Falta crear la cuenta de R2 y hacer la [prueba con R2 real](#prueba-con-r2-real). Ningún endpoint lo usa todavía: llegan con F2-02 y F3-04/05.

Cómo funciona (`ArchivosService`; quien lo llama comprueba los permisos):

1. **Pedir**: se validan el tipo y el tamaño declarados y se entrega una URL de subida que solo sirve para ese tipo y ese tamaño, hacia una clave aleatoria de `temporal/`.
2. **Confirmar**: la API mira en R2 el tamaño real y los primeros bytes. Si es válida, la copia a su clave definitiva (`fotos/`, `qr/` o `capturas/`), con la condición de que no haya cambiado desde que la miró; si no, la borra. La URL de subida nunca da acceso a la clave definitiva.
3. **Vincular**: la clave se guarda en la misma transacción que la usa.

La tabla `subida_archivo` apunta lo que habrá que borrar si nadie lo usa. Dos tareas borran, primero en R2 y después en la base; lo que falla se reintenta en la siguiente pasada. Una pasada se corta tras 3 fallos seguidos de R2 o al llegar a 5 minutos, para no frenar los correos:

- **Capturas de pago**: cada día a las 5:10 de Lima, las de citas que empezaron hace 30 días o más, en cualquier estado. Se borran entre 30 y 31 días después de la cita. Si queda alguna vencida (R2 falla o falta configurarlo), el log lo dice cada día con un `ERROR`: "Quedan N capturas de pago vencidas sin borrar".
- **Subidas abandonadas y archivos reemplazados**: cada hora. Una subida sin usar se borra en la primera pasada a partir de 24 horas y 5 minutos después de pedirla.

### Variables

| Variable | |
| --- | --- |
| `ARCHIVOS_S3_ENDPOINT` | `https://<ID_DE_CUENTA>.r2.cloudflarestorage.com`, **sin** el nombre del bucket al final |
| `ARCHIVOS_S3_BUCKET` | nombre del bucket |
| `ARCHIVOS_S3_ACCESS_KEY_ID`, `ARCHIVOS_S3_SECRET_ACCESS_KEY` | token de R2 limitado a ese bucket |
| `ARCHIVOS_S3_TIEMPO_MAXIMO` | opcional (`10s`): límite de cada operación |
| `ARCHIVOS_LIMPIEZA_CRON`, `ARCHIVOS_PURGA_CAPTURAS_CRON` | opcionales (`0 15 * * * *` y `0 10 5 * * *`, hora de Lima) |

Sin las cuatro primeras la app arranca y lo avisa en el log, pero todo lo que use imágenes responde 503. Con solo algunas, no arranca. Al arrancar se comprueba que el bucket exista y se pueda leer; si no, queda un `ERROR` en el log ("No se puede usar el bucket de imágenes").

**Al cambiar `ARCHIVOS_S3_BUCKET`**, antes copiar todos los objetos al bucket nuevo con las mismas claves, o vaciar el anterior. La purga solo mira el bucket configurado y da por borrado lo que no encuentra en él: las capturas del anterior quedarían allí sin rastro en la base.

### Configurar R2

1. Crear un bucket **solo para las imágenes**, distinto del de las copias de seguridad, y uno por entorno: las tareas de limpieza de una base no deben tocar las imágenes de otra. Dejarlo privado: sin dominio público ni URL `r2.dev`. **Sin** bloqueo de borrado (*Bucket lock*), que impediría la purga.
2. En *Manage API tokens*, crear un token con permiso **Object Read & Write** aplicado **solo a ese bucket**. No reutilizar el de las copias. Ponerlo en las variables de la API en Railway.
3. En el bucket, *Settings → CORS Policy → Add CORS policy → JSON*, con el origen de la web (el mismo de `FRONTEND_URL`; sin `/` final). Sin esto el navegador no puede subir:

   ```json
   [
     {
       "AllowedOrigins": ["https://app.<dominio>"],
       "AllowedMethods": ["PUT"],
       "AllowedHeaders": ["Content-Type"],
       "MaxAgeSeconds": 3600
     }
   ]
   ```

   Ver una imagen con `<img>` no necesita CORS. Si la web lleva `Content-Security-Policy`, añadir el endpoint de R2 a `connect-src` (subir) y a `img-src` (ver).
4. Recomendado, como red de seguridad: en *Settings → Object Lifecycle Rules*, dos reglas de borrado:
   - prefijo `temporal/`, a los **2 días**;
   - prefijo `capturas/`, a los **400 días**. Es la última red para una captura de la que la base perdió el rastro. No sustituye a la purga: la regla cuenta desde la subida y no sabe la fecha de la cita, así que tiene que cubrir el caso más largo: una cita reservada con 365 días de antelación (el máximo de `dias_max_adelante`) más los 30 de retención, con algo de margen. Con un plazo menor borraría capturas que aún hacen falta.

   No crear reglas para `fotos/` ni `qr/`: borrarían archivos en uso.

### Prueba con R2 real

- Desde la web, subir y confirmar un JPG, un PNG y un WebP, y verlos con su enlace.
- Una URL de subida usada con otro tamaño o con otro `Content-Type` da 403. Si R2 no hiciera cumplir el tamaño, la API lo rechaza igualmente al confirmar, pero el archivo grande llegaría a guardarse un momento.
- Un PUT prefirmado al que se añade la cabecera `x-amz-copy-source`, que no va en la firma, se rechaza y no copia nada.
- Con el token de la API: una lectura con `If-Match` y una copia con `x-amz-copy-source-if-match`, las dos con un ETag viejo, dan 412. De eso depende que nadie cambie el archivo mientras se comprueba.
- Volver a subir con la misma URL después de confirmar no cambia la imagen que se ve.
- Al ver una captura, la respuesta lleva `Cache-Control: private, no-store` y `Content-Disposition: inline` con el nombre `captura` y su extensión.
- El objeto sin firma (la URL sin lo que sigue a `?`) no se puede ver.

### Restaurar una copia de seguridad

Las copias no incluyen las imágenes. Al volver a una copia anterior:

- Las capturas purgadas desde entonces ya no existen (su enlace da 404); la purga siguiente quita sus claves.
- Las fotos y los QR reemplazados desde entonces tampoco existen, y la base vuelve a apuntar a ellos: hay que subirlos de nuevo. Revisar los QR primero, porque sin él no se puede pagar escaneando.
- Lo subido después de la copia queda en R2 sin que la base lo conozca. Revisar `capturas/`, `fotos/` y `qr/` y borrar a mano los objetos posteriores a la copia cuya clave no esté en `pago_adelanto.captura_key`, `barbero.foto_key` ni `barbero.yape_qr_key`. Empezar por `capturas/`, que lleva datos de clientes.

Para una restauración de prueba, no dar a la API las variables del bucket de producción.

## Despliegue
- `FRONTEND_URL` es obligatoria fuera del perfil `dev` (desde F1-05): URL `https` del frontend sin `/` final, por ejemplo `https://app.<dominio>`. Sin ella la app no arranca. Se usa en los enlaces de los correos. Debe tener el mismo origen que el que se pone en `CORS_ORIGINS` (mismo esquema, host y puerto).
- Hosting del frontend: necesita *fallback* de SPA (cualquier ruta, como `/restablecer-contrasena`, sirve `index.html`), y conviene enviar `Referrer-Policy: no-referrer` y una `Content-Security-Policy` (la página de restablecer maneja un token de un solo uso).
- `CORREOS_CLAVE_CIFRADO` es obligatoria fuera del perfil `dev` (desde F1-09): ver [Correos](#correos-f1-09).
- `DB_URL` debe llevar `?logServerErrorDetail=false` (o `&logServerErrorDetail=false` si ya tiene otros parámetros), por ejemplo `jdbc:postgresql://<host>:<puerto>/barberia?logServerErrorDetail=false`. Sin él, si una migración falla por los datos, el log de la API puede mostrar una fila con datos de clientes: la conexión de Flyway solo toma la URL.
- `JWT_SECRET` es obligatorio (mínimo 32 caracteres): sin él, o con el secreto de desarrollo, la app no arranca fuera del perfil `dev`. Tampoco arranca fuera de `dev` con `REFRESCO_COOKIE_SEGURA=false`, ni con el perfil `dev` en Railway (si existe `RAILWAY_ENVIRONMENT`).
- Frontend y API deben compartir dominio registrable (por ejemplo `app.<dominio>` y `api.<dominio>`): la cookie del refresh token es `SameSite=Strict` y **no** se usará `SameSite=None`. Dos subdominios de `*.up.railway.app` no sirven (es un sufijo público).
- Tras desplegar, verificar que `request.getRemoteAddr()` da la IP real del cliente detrás del proxy de Railway (la usa el límite de intentos). Se usa `server.forward-headers-strategy: native`; si el proxy no está en los rangos internos por defecto, ajustar `server.tomcat.remoteip.internal-proxies`.

Acceso por prefijo: `/api/publico/**` libre, `/api/admin/**` ADMIN, `/api/barbero/**` BARBERO o ADMIN, `/api/cliente/**` CLIENTE; el resto de `/api` pide sesión.

Usuarios de desarrollo (perfil `dev`), contraseña `Barberia2026!`: `admin@barberia.test`, `luis@barberia.test` (barbero), `cliente@barberia.test`.

En producción configura `JWT_SECRET` (mínimo 32 caracteres).
