# Copias de seguridad (F1-08)

Una tarea aparte de la API que, una vez al día, copia la base de datos completa, la cifra y la guarda en
un bucket privado de Cloudflare R2. Conserva las copias de los últimos 7 días.

> **Estado**: probada en local con un almacenamiento compatible con S3. Las cuentas de Railway y R2 aún no
> existen; al crearlas hay que completar la [lista de la puesta en marcha](#6-comprobar-la-puesta-en-marcha).

## Qué hace

`copiar.sh`, en este orden:

1. Comprueba la clave pública, las variables y que la base sea la de la barbería (historial de Flyway).
2. `pg_dump` (formato custom) → cifrado con [age](https://age-encryption.org). El volcado sin cifrar no toca el disco.
3. Sube el archivo, comprueba que el objeto existe y tiene el tamaño esperado, y escribe en el log su nombre y su
   **SHA-256**, que hará falta para restaurar.
4. Solo entonces borra las copias de más de 7 días. La fecha sale del nombre (UTC) y solo se tocan objetos
   del prefijo con el nombre de estas copias. Si las copias fallan, no se borra ninguna.
5. Si está `COPIAS_AVISO_URL`, avisa de que hoy hubo copia.

Si algo falla, termina con un código distinto de 0 y una línea `ERROR: ...`, sin contraseñas ni datos de
conexión. Se guarda la de hoy y las de los 7 días anteriores: normalmente 8 archivos, llamados
`barberia-<fecha>T<hora>Z-<aleatorio>.dump.age`.

**Se guarda** toda la base: datos, tablas, permisos, triggers e historial de Flyway.
**No se guarda**: los roles y sus contraseñas, las variables de entorno ni los archivos de R2 (imágenes de F1-10).

## Variables

| Variable | Valor |
| --- | --- |
| `PGHOST`, `PGPORT`, `PGDATABASE` | la base, por la red privada de Railway |
| `PGUSER`, `PGPASSWORD` | rol `barberia_copias` (solo lectura) |
| `COPIAS_CLAVE_PUBLICA` | clave pública de age (`age1...`). **Nunca la privada** |
| `COPIAS_S3_ENDPOINT` | `https://<ID_DE_CUENTA>.r2.cloudflarestorage.com` (solo se admite https) |
| `COPIAS_S3_BUCKET` | nombre del bucket |
| `COPIAS_S3_ACCESS_KEY_ID`, `COPIAS_S3_SECRET_ACCESS_KEY` | token de R2 limitado a ese bucket |
| `COPIAS_S3_PREFIJO` | opcional; por defecto `copias-bd` |
| `COPIAS_AVISO_URL` | opcional y secreta; URL https a la que se llama solo cuando la copia termina bien |

`COPIAS_PERMITIR_HTTP` existe solo para las pruebas automáticas; en Railway no tiene efecto.

## Puesta en marcha

La base debe ser **PostgreSQL 17**. Antes de guardar datos en Railway, comprobarlo con `SHOW server_version;` (la imagen
es `ghcr.io/railwayapp-templates/postgres-ssl:17`). Si algún día se sube de versión mayor, cambiar a la vez
`postgresql17-client` en el `Dockerfile`: `pg_dump` se niega a copiar un servidor más nuevo que él y la tarea fallaría.

### 1. Par de claves

En un ordenador de confianza, desde la carpeta del repositorio (con bash: Git Bash en Windows, Linux o macOS):

```bash
docker build -t barberia-copias copias
(umask 077; docker run --rm --log-driver none --network none barberia-copias age-keygen > ~/clave-privada-copias.txt)
```

`--log-driver none` evita que Docker guarde la clave en sus logs. El archivo contiene la clave privada
(`AGE-SECRET-KEY-...`) y, en un comentario, la pública (`age1...`). La pública va en `COPIAS_CLAVE_PUBLICA`.

- **Si se pierde la clave privada, las copias no sirven**: nadie puede descifrarlas.
- Guárdala en dos sitios fuera de línea (por ejemplo, un gestor de contraseñas y un USB o papel en lugar
  seguro) y borra el archivo del ordenador. No la subas a git, a R2 ni a Railway.
- Si se filtra, genera otro par y cambia `COPIAS_CLAVE_PUBLICA`. Las copias anteriores se siguen abriendo con la clave
  antigua: quien tenga la clave y acceso al bucket puede leerlas. Consérvala hasta que venzan.

### 2. Bucket y token en Cloudflare R2

1. Crear un bucket solo para las copias. Dejarlo privado: sin dominio público ni URL `r2.dev`.
2. En *Manage API tokens*, crear un token con permiso **Object Read & Write**, aplicado **solo a ese bucket**.
   Copiar el *Access Key ID* y el *Secret Access Key*.

### 3. Rol de solo lectura

Crear `barberia_copias` con el SQL de "Roles de base de datos en producción" del [README principal](../README.md). Solo
puede leer las tablas y secuencias de `public`, incluidas las que creen las migraciones futuras. No usar
`pg_read_all_data`: también deja leer las contraseñas cifradas de todos los roles (`pg_authid`).

### 4. Servicio en Railway

Crear un servicio nuevo desde este repositorio, en el mismo proyecto y entorno que la base, y en *Settings*:

| Ajuste | Valor |
| --- | --- |
| Root Directory | `/copias` (Railway detecta el `Dockerfile`) |
| Watch Paths | `/copias/**` |
| Cron Schedule | `30 8 * * *` (UTC: las 03:30 en Lima, antes de las limpiezas de la API) |
| Restart Policy | `Never` |
| Dominio público | ninguno |

En *Variables*, las de la tabla de arriba. `PGHOST` es el dominio privado de la base:
`${{Postgres.RAILWAY_PRIVATE_DOMAIN}}` si el servicio se llama `Postgres`; `PGPORT` es `5432`.

No hay `railway.json` a propósito: Railway lo ha retirado (los servicios nuevos no pueden usarlo y deja de leerse
el 2027-01-01). Su sustituto, `.railway/railway.ts`, describe el proyecto entero, y un servicio que falte en ese
archivo se borra: conviene crearlo cuando exista el proyecto, con `railway config pull`.

### 5. Aviso si un día no hay copia (opcional)

En [Healthchecks.io](https://healthchecks.io) u otro servicio igual:

1. Crear un control (*check*) con horario simple: *Period* **1 día** y *Grace Time* **2 horas** (Railway puede retrasar el
   cron unos minutos, y así da tiempo a repetir la tarea a mano).
2. Añadir el correo o el canal que debe recibir la alerta.
3. Copiar su URL (`https://hc-ping.com/<uuid>`) en `COPIAS_AVISO_URL`. Es secreta: quien la tenga puede simular que hubo copia.
   Admite parámetros (`?...`). La llamada no lleva ningún dato: ni el nombre ni el SHA-256 de la copia.

La tarea llama a esa URL solo al terminar bien. Si pasa el plazo sin llamada, por un fallo o porque ni siquiera arrancó,
el servicio avisa. Si lo que falla es la propia llamada, la copia sigue siendo válida y queda un `AVISO` en el log.

### 6. Comprobar la puesta en marcha

- [ ] Ejecutar la tarea a mano (`railway cron run` o desde el panel): estado *Completed* y "subida y verificada" en el log.
- [ ] El objeto aparece en el bucket y no se puede abrir sin credenciales.
- [ ] El token puede borrar: subir un objeto llamado `copias-bd/barberia-20200101T000000Z-00000000.dump.age`,
      ejecutar la tarea y ver "Copias antiguas borradas: 1".
- [ ] **Bloqueo del bucket (obligatorio)**: en *Settings → Bucket lock rules*, una regla para el prefijo `copias-bd/` con
      retención de **6 días**. Es lo que impide que alguien con el token borre o reemplace las copias recientes; la
      limpieza de la tarea, que borra a partir del octavo día, sigue funcionando.
- [ ] Comprobar el bloqueo con un objeto de prueba, nunca con una copia buena. El borrado debe fallar con
      `ObjectLockedByBucketPolicy`:

      docker run --rm $VARIABLES barberia-copias bash -c \
        'source /copias/comun.sh; preparar_almacenamiento
         echo prueba | rclone rcat "$destino/prueba-bloqueo.txt" && rclone deletefile "$destino/prueba-bloqueo.txt"'

      (`$VARIABLES`: las del paso 2 de [Restaurar](#restaurar), con el token de la tarea.) La tarea no borra ese objeto:
      quitarlo a mano pasados los 6 días.
- [ ] Si se usa el aviso externo: tras una copia correcta, el log dice "Aviso externo enviado" y el control aparece como
      recibido en el servicio.
- [ ] Aviso de Railway: provocar un fallo (cambiar un momento `PGPASSWORD`), ejecutar la tarea y confirmar que el webhook
      llega enseguida. Restaurar la contraseña.
- [ ] Alerta del servicio externo: no es inmediata, salta al vencer el plazo sin llamadas. Para probarla sin esperar un día,
      poner un momento el periodo y el margen mínimos en el control, esperar la alerta y volver a 1 día y 2 horas.
- [ ] Restaurar una copia real y anotarla en el [registro](#registro-de-pruebas-de-restauración).

## Cómo enterarse de un fallo

- Una ejecución fallida queda como *Crashed* en Railway, con la línea `ERROR: ...` en su log. En el proyecto,
  *Settings → Webhooks* permite avisar a Discord o Slack de los cambios de estado de los despliegues, aunque Railway no
  garantiza la entrega.
- Si la tarea ni siquiera arranca (cron desactivado, servicio en pausa, ejecución anterior colgada), los webhooks no avisan:
  para eso está el [aviso externo](#5-aviso-si-un-día-no-hay-copia-opcional). Sin él, hay que mirar una vez por semana que
  la copia más reciente del bucket sea de hoy o de ayer.

Tras un fallo, corregir la causa y ejecutar la tarea a mano; no hace falta esperar al día siguiente. Si el mensaje dice que
una copia con tamaño erróneo **sigue en el almacenamiento** (el bloqueo impide retirarla), no usarla: para restaurar,
elegir por su nombre la anterior, no `ultima`.

## El SHA-256 de cada copia

El cifrado impide leer las copias, pero no demuestra quién las hizo: la clave es pública, y quien consiga el token de R2
podría dejar una copia falsa. Al restaurarla, esa copia podría ejecutar órdenes en el servidor de base de datos. Por eso
`restaurar.sh` exige el SHA-256 que la tarea escribió en su log:

```
Copia barberia-20261230T083012Z-0a1b2c3d.dump.age subida y verificada: 72835 bytes, SHA-256 5f1c...
```

Railway conserva los logs un tiempo limitado (documentación consultada el 2026-12-30). Hay que apuntar los SHA-256 en otro
sitio que no sea el bucket antes de que se borren, y siempre antes de un cambio delicado:

| Plan | Conserva los logs | Apuntar los SHA-256 |
| --- | --- | --- |
| Free | 3 días | al menos cada 3 días |
| Trial, Hobby | 7 días | cada semana |
| Pro | 30 días | cada semana |

**Nunca calcular el SHA-256 a partir del archivo del bucket**: si alguien lo sustituyó, coincidiría con el falso y no
probaría nada. Solo vale el que escribió la tarea en su log.

Para verlos: en el panel, en los logs del servicio de copias, buscar `"SHA-256"`.

## Si se filtran las credenciales

Vale para el token de R2, `PGPASSWORD` o cualquier acceso al servicio de copias en Railway. Con `PGUSER` y `PGPASSWORD` se
puede leer la base **sin cifrar** desde la red privada (o por el proxy público, si está activo).

1. Cambiar en el momento el token de R2 (crear otro y borrar el anterior), la contraseña de la base
   (`ALTER ROLE barberia_copias PASSWORD '<nueva>';`) y, si se usa, la URL del aviso. Actualizar las variables en Railway.
2. Revisar el bucket: objetos que no correspondan a una ejecución de la tarea, varios el mismo día o con **fecha futura**
   (la tarea y `restaurar.sh` los señalan con `AVISO`). No restaurarlos; guardarlos como prueba.
3. No usar `ultima`: elegir por su nombre una copia anterior a la filtración, con el SHA-256 de su log, y restaurarla
   primero en un PostgreSQL local y desechable para revisarla.
4. Tratarlo como una **fuga de datos personales** de clientes (Ley 29733): anotar qué pasó, cuándo y qué datos alcanza, y
   valorar con asesoría legal si hay que comunicarlo a la autoridad y a los afectados.

## Restaurar

Siempre se restaura en una base **nueva**. `restaurar.sh` la crea él mismo y, si ya existe una con ese nombre, se
detiene: no puede sobrescribir datos.

Hace falta: Docker, este repositorio, la clave privada, el SHA-256 de la copia, un token de R2 (basta *Object Read only*)
y el usuario administrador (superusuario) de la base.

1. **Solo si el servidor es nuevo**, crear antes los roles, que no van en la copia. Como administrador:

   ```sql
   CREATE ROLE barberia_owner  LOGIN PASSWORD '<contraseña-dueño>';
   CREATE ROLE barberia_api    LOGIN PASSWORD '<contraseña-api>';
   CREATE ROLE barberia_copias LOGIN PASSWORD '<contraseña-copias>';
   -- Sin los valores de las filas rechazadas (datos de clientes) en el log de PostgreSQL.
   ALTER ROLE barberia_owner  SET log_error_verbosity = 'terse';
   ALTER ROLE barberia_api    SET log_error_verbosity = 'terse';
   ALTER ROLE barberia_copias SET log_error_verbosity = 'terse';
   GRANT SET ON PARAMETER barberia.purga_auditoria TO barberia_owner;
   ```

   Nada más: la extensión `btree_gist`, el dueño de cada tabla y del esquema, los permisos de los tres roles (también los
   de tablas futuras) y los triggers vienen en la copia. Si falta un rol, `restaurar.sh` lo dice y no crea la base.

2. Preparar las variables (con bash: Git Bash en Windows, Linux o macOS):

   ```bash
   docker build -t barberia-copias copias
   export PGHOST=<host> PGPORT=<puerto> PGUSER=<administrador> PGSSLMODE=require
   export COPIAS_S3_ENDPOINT=https://<ID_DE_CUENTA>.r2.cloudflarestorage.com COPIAS_S3_BUCKET=<bucket>
   export COPIAS_S3_ACCESS_KEY_ID=<id>
   read -rs PGPASSWORD; export PGPASSWORD                                    # no queda en el historial
   read -rs COPIAS_S3_SECRET_ACCESS_KEY; export COPIAS_S3_SECRET_ACCESS_KEY
   VARIABLES="-e PGHOST -e PGPORT -e PGUSER -e PGPASSWORD -e PGSSLMODE -e COPIAS_S3_ENDPOINT -e COPIAS_S3_BUCKET
     -e COPIAS_S3_ACCESS_KEY_ID -e COPIAS_S3_SECRET_ACCESS_KEY"
   ```

   - Desde fuera de Railway, `PGHOST` y `PGPORT` son los del proxy TCP público de la base: activarlo solo mientras dure la
     restauración.
   - `PGSSLMODE=require` cifra la conexión, pero **no comprueba** que el servidor sea el de verdad. Es preferible
     `verify-ca` o `verify-full`: copiar el certificado `/var/lib/postgresql/data/certs/root.crt` del servicio de la base y
     añadir a `VARIABLES` `-v <ruta>/root.crt:/root.crt:ro -e PGSSLROOTCERT=/root.crt` (en Git Bash, ejecutar antes
     `export MSYS_NO_PATHCONV=1`). `verify-full` exige además que el certificado incluya el dominio del proxy, que la imagen
     añade al arrancar: si falla justo después de activar el proxy, reiniciar la base o usar `verify-ca`.
   - Con un PostgreSQL en el propio ordenador: `PGHOST=host.docker.internal` y `PGSSLMODE=disable`.

3. Ver las copias que hay y buscar en el log de Railway el SHA-256 de la elegida:

   ```bash
   docker run --rm $VARIABLES barberia-copias restaurar.sh
   ```

4. Restaurar la que se quiera (o `ultima`, que ignora las de fecha futura) en una base nueva. La clave privada entra por la
   entrada estándar y no se guarda en el contenedor:

   ```bash
   docker run --rm -i $VARIABLES barberia-copias \
     restaurar.sh ultima barberia_restaurada <SHA-256> < ~/clave-privada-copias.txt
   ```

   Comprueba el SHA-256 antes de abrir el archivo, que la copia está completa y que existen los roles. Después crea la base,
   restaura todo o nada y verifica Flyway, `btree_gist`, la restricción de solapamiento, los triggers de `auditoria` y los
   permisos de la purga. Muestra cuántos usuarios, clientes, citas y registros de auditoría hay: comprobar que cuadran.

   Si falla una fila, su contenido no se muestra ni queda en el log del servidor (para esto último el usuario debe ser
   superusuario, como el `postgres` de Railway; si no lo es, la restauración se detiene).

   > **Si se perdió el SHA-256**: `--sin-verificar` en su lugar, **solo en un PostgreSQL local y desechable, nunca en el
   > servidor de producción, ni a través de un túnel**. Si la copia es falsa puede tomar el control de ese servidor. El script
   > rechaza hosts que no parezcan locales y exige un servidor vacío: sin más bases que `postgres` y sin tablas en ella
   > (después de cada intento, borrar la base creada). Por ejemplo, uno nuevo con los roles del paso 1:
   > `docker run --rm -d -p 5433:5432 -e POSTGRES_PASSWORD=<temporal> postgres:17-alpine`.
   >
   > Si esa copia es la única opción, **no llevar su volcado a producción**: crear allí el esquema con Flyway (arrancando la API
   > sobre una base vacía) y pasar solo los datos, ya revisados.

5. **Si es una restauración real**, antes de abrir la API, en la base nueva y como `barberia_owner`:

   ```sql
   -- La copia trae las sesiones y los enlaces de aquel momento: se invalidan todos.
   UPDATE usuario SET version_credenciales = version_credenciales + 1;
   DELETE FROM token_recuperacion;
   ```

   Después, **aparte** (otra ejecución, para que un fallo aquí no deshaga lo anterior), descartar los correos pendientes,
   que seguramente ya salieron. En una copia anterior a la migración 9 no hace nada: esos los cierra la propia migración.

   ```sql
   DO $$
   BEGIN
       IF EXISTS (SELECT 1 FROM information_schema.columns
                  WHERE table_schema = 'public' AND table_name = 'email_enviado' AND column_name = 'contenido') THEN
           UPDATE email_enviado SET estado = 'FALLIDO', contenido = NULL, error = 'Descartado al restaurar una copia'
           WHERE estado = 'PENDIENTE';
       END IF;
   END $$;
   ```

   Y cambiar `JWT_SECRET` en la API. Es necesario: un token emitido después de la copia puede llevar justo la versión que
   queda tras sumar 1, y solo el secreto nuevo lo invalida.

   Cuando se usen las tablas `token_gestion` (enlaces "Ver mi reserva") y `token_acceso`, habrá que añadirlas a este paso.

   Lo ocurrido después de la copia no está: citas, pagos, cambios de contraseña y también los datos que un cliente
   haya pedido borrar, que hay que volver a borrar.

6. Cambiar `DB_URL` de la API a la base nueva (y sus usuarios y contraseñas, si el servidor es nuevo), conservando `?logServerErrorDetail=false`, y desplegar. Comprobar
   `/actuator/health`, iniciar sesión como admin y mirar las citas del día. En la tarea de copias, cambiar también
   `PGDATABASE` y, si el servidor es nuevo, `PGHOST`, `PGPORT` y `PGPASSWORD`; después ejecutarla a mano.

7. Conservar la base anterior hasta estar seguros. Cerrar el proxy TCP y guardar de nuevo la clave fuera de línea.

### Registro de pruebas de restauración

Repetir la prueba (pasos 1 a 4, y borrar después la base de prueba) cada tres meses y tras cambiar la versión de PostgreSQL.

**En un ensayo, no arrancar la API con `BREVO_API_KEY`**: enviaría a clientes reales los correos que la copia traiga
pendientes. Si hace falta la clave, aplicar antes el descarte de pendientes del paso 5.

| Fecha | Entorno | Resultado | Duración |
| --- | --- | --- | --- |
| 2026-12-30 | Local (Docker): dos servidores PostgreSQL 17.12, uno de origen y otro nuevo, y almacenamiento S3 `versitygw` 1.12.0. Roles creados con el SQL de los README. Datos de desarrollo más 200 000 clientes inventados, una cita y 1000 registros de auditoría. Copia de 10 150 500 bytes. | **Correcta**, siguiendo los pasos 1 a 5. Clientes, usuarios, citas y auditoría idénticos (misma huella MD5) y mismos permisos. La API arrancó sobre la base restaurada con los roles `barberia_owner` y `barberia_api` (Flyway en la versión 8, sin migraciones pendientes) y el admin inició sesión. Rechazó, sin crear la base, un SHA-256 incorrecto y un servidor sin los roles; y rechazó restaurar encima de una base existente. | Copia: 4 s. Restauración: 3 s |

El ciclo completo se repite además en cada `./mvnw verify` (`RestauracionCopiaTest`), con los roles de producción.
Falta la primera prueba con Railway y R2 reales, que es la que dará una duración representativa.
