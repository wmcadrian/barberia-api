# Funciones que comparten copiar.sh y restaurar.sh (se carga con "source").
set -Eeuo pipefail
umask 077

readonly PATRON_COPIA='^barberia-(([0-9]{8})T[0-9]{6}Z)-[0-9a-f]{8}\.dump\.age$'
# Tope de cada paso largo: una tarea colgada haría que Railway se salte las siguientes.
readonly TOPE_SEGUNDOS=1800

trabajo=$(mktemp -d)
readonly trabajo
# Lo que escribe cada programa por su salida de errores: nunca se muestra tal cual (ver mostrar_detalle).
readonly errores="$trabajo/errores"
readonly errores_age="$trabajo/errores-age"
readonly errores_restauracion="$trabajo/errores-restauracion"
fallo_avisado=0

# Desviarían la conexión a un servidor distinto del que dice PGHOST.
unset PGHOSTADDR PGSERVICE PGSERVICEFILE

al_salir() {
    local codigo=$?
    rm -rf "$trabajo"
    if ((codigo != 0 && fallo_avisado == 0)); then
        echo "ERROR: la tarea terminó por un fallo inesperado (código $codigo)." >&2
    fi
}
trap al_salir EXIT

informar() {
    echo "$1"
}

avisar() {
    echo "AVISO: $1" >&2
}

# Primer error de pg_restore, sin datos. Lo que sigue a esa línea (DETAIL, CONTEXT) lleva filas de clientes, y un
# dato con saltos de línea puede imitar otra línea de error: por eso solo se mira la primera. El propio mensaje
# puede citar un valor: se corta en la primera comilla (doble, simple o «) que no sea el nombre de una tabla, columna, etc.
error_de_restauracion() {
    local resto seguro='' antes
    resto=$(grep -m1 '^pg_restore: error: ' "$errores_restauracion") || return 0
    while [[ "$resto" == *\"* ]]; do
        antes=${resto%%\"*}
        resto=${resto#*\"}
        if [[ "$antes" =~ (^|\ )(table|relation|constraint|column|index|role|extension|schema|function)\ $ &&
            "$resto" =~ ^([a-z0-9_.]+)\" ]]; then
            seguro+="$antes\"${BASH_REMATCH[1]}\""
            resto=${resto#*\"}
        else
            seguro+="$antes<valor omitido>"
            resto=''
        fi
    done
    seguro+=$resto
    resto=${seguro%%\'*}
    resto=${resto%%«*}
    [[ "$resto" == "$seguro" ]] || resto+='<valor omitido>'
    echo "$resto"
}

# Escribe el error del último programa sin valores de conexión, claves, direcciones IP ni datos de filas.
mostrar_detalle() {
    local texto='' variable valor
    [[ ! -s "$errores" ]] || texto+=$(tail -n 3 "$errores")$'\n'
    [[ ! -s "$errores_age" ]] || texto+=$(grep '^age: error: ' "$errores_age" || true)$'\n'
    [[ ! -s "$errores_restauracion" ]] || texto+=$(error_de_restauracion)
    for variable in PGPASSWORD COPIAS_S3_SECRET_ACCESS_KEY COPIAS_S3_ACCESS_KEY_ID COPIAS_S3_ENDPOINT \
        PGHOST PGUSER PGDATABASE COPIAS_S3_BUCKET; do
        valor=${!variable:-}
        [[ -z "$valor" ]] || texto=${texto//"$valor"/"<$variable>"}
        # El host del almacenamiento también aparece suelto, sin https://
        if [[ "$variable" == COPIAS_S3_ENDPOINT && -n "${valor#*://}" ]]; then
            texto=${texto//"${valor#*://}"/"<$variable>"}
        fi
    done
    sed -E '/^$/d; s/AGE-SECRET-KEY-[^[:space:]]*/<clave privada>/gI
        s/([0-9]{1,3}\.){3}[0-9]{1,3}/<ip>/g; s/([0-9a-fA-F]{0,4}:){3,7}[0-9a-fA-F]{0,4}/<ip>/g; s/^/  /' \
        <<<"$texto" >&2
}

fallar() {
    echo "ERROR: $1" >&2
    mostrar_detalle
    fallo_avisado=1
    exit 1
}

exigir_variables() {
    local variable
    for variable in "$@"; do
        [[ -n "${!variable:-}" ]] || fallar "falta la variable de entorno $variable."
    done
}

# Solo https. La excepción es para las pruebas automáticas: hay que escribir la frase entera y no vale en Railway.
# No admite comillas, espacios, barras invertidas ni saltos de línea: la URL acaba en la configuración de curl.
es_url_permitida() {
    [[ "$1" =~ ^https?://[A-Za-z0-9.-]+(:[0-9]+)?(/[A-Za-z0-9._~/-]*)?(\?[A-Za-z0-9._~/=\&%+-]*)?$ ]] || return 1
    [[ "$1" == https://* ]] \
        || [[ "${COPIAS_PERMITIR_HTTP:-}" == solo-en-pruebas-locales && -z "$(compgen -v RAILWAY_)" ]]
}

# rclone se configura solo con variables de entorno: las claves no van en argumentos ni en disco.
preparar_almacenamiento() {
    exigir_variables COPIAS_S3_ENDPOINT COPIAS_S3_BUCKET COPIAS_S3_ACCESS_KEY_ID COPIAS_S3_SECRET_ACCESS_KEY
    local prefijo=${COPIAS_S3_PREFIJO:-copias-bd}
    es_url_permitida "$COPIAS_S3_ENDPOINT" || fallar "COPIAS_S3_ENDPOINT debe ser una URL https."
    [[ "$prefijo" =~ ^[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*$ ]] \
        || fallar "COPIAS_S3_PREFIJO solo admite letras, números, guiones y / intermedias."
    [[ "$COPIAS_S3_BUCKET" =~ ^[a-z0-9][a-z0-9.-]+$ ]] || fallar "COPIAS_S3_BUCKET no es un nombre de bucket válido."

    export RCLONE_CONFIG=/dev/null
    export RCLONE_CONFIG_COPIAS_TYPE=s3
    export RCLONE_CONFIG_COPIAS_PROVIDER=Cloudflare
    export RCLONE_CONFIG_COPIAS_REGION=auto
    export RCLONE_CONFIG_COPIAS_ENDPOINT=$COPIAS_S3_ENDPOINT
    export RCLONE_CONFIG_COPIAS_ACCESS_KEY_ID=$COPIAS_S3_ACCESS_KEY_ID
    export RCLONE_CONFIG_COPIAS_SECRET_ACCESS_KEY=$COPIAS_S3_SECRET_ACCESS_KEY
    # El token está limitado a los objetos de un bucket: no puede comprobar ni crear buckets.
    export RCLONE_CONFIG_COPIAS_NO_CHECK_BUCKET=true
    export RCLONE_CONTIMEOUT=15s RCLONE_TIMEOUT=2m
    export RCLONE_RETRIES=${RCLONE_RETRIES:-3} RCLONE_LOW_LEVEL_RETRIES=${RCLONE_LOW_LEVEL_RETRIES:-3}
    readonly destino="copias:$COPIAS_S3_BUCKET/$prefijo"
}

almacen() {
    timeout "$TOPE_SEGUNDOS" rclone "$@" 2>"$errores"
}

consultar() {
    PGCONNECT_TIMEOUT=10 psql -X -q -A -t -w -v ON_ERROR_STOP=1 "$@" 2>"$errores"
}

# Una copia con fecha futura no la hizo esta tarea: alguien pudo dejarla para que se restaure como la última.
es_futura() {
    [[ "$1" =~ $PATRON_COPIA && "${BASH_REMATCH[1]}" > "$(date -u +%Y%m%dT%H%M%SZ)" ]]
}

huella() {
    sha256sum "$1" | cut -d ' ' -f 1
}
