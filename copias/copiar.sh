#!/bin/bash
# F1-08 · Hace una copia cifrada de la base, la sube, la verifica y borra las de más de 7 días.
# Termina con 0 solo si todo salió bien.
source /copias/comun.sh

readonly DIAS_RETENCION=7

comprobar_clave_publica() {
    exigir_variables COPIAS_CLAVE_PUBLICA
    # Se comprueba antes de nada: sin una clave válida no hay copia que se pueda subir.
    [[ "$COPIAS_CLAVE_PUBLICA" != AGE-SECRET-KEY-* ]] \
        || fallar "COPIAS_CLAVE_PUBLICA contiene la clave PRIVADA. Quítala de aquí y genera otro par."
    [[ "$COPIAS_CLAVE_PUBLICA" =~ ^age1[0-9a-z]+$ ]] \
        && age -r "$COPIAS_CLAVE_PUBLICA" </dev/null >/dev/null 2>"$errores_age" \
        || fallar "COPIAS_CLAVE_PUBLICA no es una clave pública de age válida (empieza por age1)."
}

comprobar_base() {
    exigir_variables PGHOST PGDATABASE PGUSER PGPASSWORD
    local intento codigo migraciones
    for intento in 1 2 3 4; do
        codigo=0
        migraciones=$(consultar -c 'SELECT count(*) FROM public.flyway_schema_history WHERE success') || codigo=$?
        # psql devuelve 2 si no pudo conectar: la red privada puede tardar unos segundos en estar lista.
        ((codigo == 2 && intento < 4)) || break
        sleep 3
    done
    ((codigo != 2)) || fallar "no se pudo conectar con la base de datos."
    ((codigo == 0)) || fallar "la base no tiene el historial de Flyway o el usuario no puede leerlo: ¿es la base correcta?"
    ((migraciones > 0)) || fallar "la base no tiene ninguna migración aplicada: ¿es la base correcta?"
}

crear_copia() {
    # El volcado sin cifrar va por la tubería y nunca toca el disco. Se guarda cifrado antes de subirlo
    # (y no se sube al vuelo) para que un pg_dump interrumpido no llegue a ser un objeto truncado.
    timeout "$TOPE_SEGUNDOS" pg_dump --format=custom --no-password --lock-wait-timeout=60000 2>"$errores" \
        | age -r "$COPIAS_CLAVE_PUBLICA" -o "$archivo" 2>"$errores_age" \
        || fallar "pg_dump o el cifrado fallaron: no se subió nada."
    [[ "$(head -c 21 "$archivo")" == 'age-encryption.org/v1' ]] || fallar "la copia no quedó cifrada: no se subió nada."
}

subir_y_verificar() {
    local esperado subido sha256
    esperado=$(stat -c %s "$archivo")
    sha256=$(huella "$archivo")
    # rclone comprueba además el MD5 de lo que recibió el almacenamiento.
    almacen copyto "$archivo" "$destino/$nombre" || fallar "no se pudo subir la copia al almacenamiento."
    subido=$(almacen lsf --files-only --format s --include "/$nombre" "$destino") \
        || fallar "se subió la copia $nombre, pero no se pudo verificar: no cuentes con ella."
    if [[ "$subido" != "$esperado" ]]; then
        # Solo se retira el objeto que acaba de crear esta ejecución. El bloqueo del bucket puede impedirlo.
        almacen deletefile "$destino/$nombre" \
            || fallar "la copia $nombre no tiene el tamaño esperado ($esperado bytes) y SIGUE en el almacenamiento: no la uses, restaura la anterior."
        fallar "la copia subida no tenía el tamaño esperado ($esperado bytes) y se retiró."
    fi
    # El SHA-256 se calcula antes de subir: al restaurar demuestra que nadie sustituyó el archivo.
    informar "Copia $nombre subida y verificada: $esperado bytes, SHA-256 $sha256"
}

# Solo se llama con la copia de hoy ya verificada: si las copias fallan, no se borra ninguna.
borrar_antiguas() {
    local limite lista objeto borradas=0
    limite=$(date -u -d "@$(($(date +%s) - DIAS_RETENCION * 86400))" +%Y%m%d)
    lista=$(almacen lsf --files-only "$destino") || fallar "la copia de hoy está bien, pero no se pudieron listar las antiguas."
    while IFS= read -r objeto; do
        if es_futura "$objeto"; then
            avisar "hay una copia con fecha futura que no hizo esta tarea: $objeto. Ver \"Si se filtran las credenciales\" en copias/README.md."
        # La fecha sale del nombre (UTC); lo que no tenga nuestro patrón no se toca.
        elif [[ "$objeto" =~ $PATRON_COPIA && "${BASH_REMATCH[2]}" < "$limite" ]]; then
            almacen deletefile "$destino/$objeto" </dev/null \
                || fallar "la copia de hoy está bien, pero no se pudo borrar la antigua $objeto."
            borradas=$((borradas + 1))
        fi
    done <<<"$lista"
    informar "Retención de $DIAS_RETENCION días. Copias antiguas borradas: $borradas."
}

# Opcional: avisa a un servicio externo (tipo Healthchecks.io) de que hoy hubo copia. Si no recibe este aviso,
# es él quien alerta. Un fallo aquí no estropea la copia, y la URL es secreta: va a curl por la entrada estándar.
avisar_exito() {
    [[ -n "${COPIAS_AVISO_URL:-}" ]] || return 0
    if ! es_url_permitida "$COPIAS_AVISO_URL"; then
        avisar "COPIAS_AVISO_URL no es una URL https válida: no se envió el aviso externo. La copia es válida."
        return 0
    fi
    # es_url_permitida solo deja pasar http en las pruebas.
    local codigo=0 respuesta protocolo='=https'
    [[ "$COPIAS_AVISO_URL" == https://* ]] || protocolo='=http'
    respuesta=$(curl --config - --silent --output /dev/null --write-out '%{http_code}' --proto "$protocolo" \
        --max-time 5 --retry 2 --retry-delay 1 --retry-max-time 10 --retry-connrefused \
        <<<"url = \"$COPIAS_AVISO_URL\"" 2>/dev/null) || codigo=$?
    # Solo cuenta un 2xx: una redirección no se sigue, así que el aviso no habría llegado.
    if ((codigo == 0)) && [[ "$respuesta" == 2?? ]]; then
        informar "Aviso externo enviado."
    else
        avisar "no se pudo enviar el aviso externo (curl $codigo, HTTP $respuesta). La copia es válida."
    fi
}

comprobar_clave_publica
preparar_almacenamiento
comprobar_base

# La parte aleatoria evita que dos ejecuciones simultáneas usen el mismo nombre.
nombre="barberia-$(date -u +%Y%m%dT%H%M%SZ)-$(od -An -N4 -tx1 /dev/urandom | tr -d ' \n').dump.age"
archivo="$trabajo/$nombre"

crear_copia
subir_y_verificar
borrar_antiguas
avisar_exito
