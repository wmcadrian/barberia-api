#!/bin/bash
# F1-08 · Restaura una copia en una base NUEVA. Ver copias/README.md, "Restaurar".
#   restaurar.sh                                          lista las copias que hay
#   restaurar.sh <copia|ultima> <base_nueva> <SHA-256>    la clave privada entra por la entrada estándar
#   restaurar.sh <copia|ultima> <base_nueva> --sin-verificar    solo en un PostgreSQL local desechable
source /copias/comun.sh

(($# == 0 || $# == 3)) \
    || fallar "uso: restaurar.sh <copia|ultima> <base_nueva> <SHA-256 que escribió la copia en su log>"

preparar_almacenamiento
lista=$(almacen lsf --files-only "$destino") || fallar "no se pudieron listar las copias."
copias=''
while IFS= read -r objeto; do
    [[ "$objeto" =~ $PATRON_COPIA ]] || continue
    if es_futura "$objeto"; then
        avisar "copia con fecha futura, sospechosa: $objeto. \"ultima\" no la tiene en cuenta."
    else
        copias+="$objeto"$'\n'
    fi
done < <(sort <<<"$lista")
copias=${copias%$'\n'}

if (($# == 0)); then
    informar "${copias:-No hay copias.}"
    exit 0
fi

copia=$1
base=$2
verificacion=$3
[[ "$copia" != ultima ]] || copia=$(tail -n 1 <<<"$copias")
[[ -n "$copia" && "$copia" =~ $PATRON_COPIA ]] && grep -qxF -- "$copia" <<<"$lista" \
    || fallar "esa copia no existe en el almacenamiento."
[[ "$base" =~ ^[a-z][a-z0-9_]{0,62}$ ]] || fallar "el nombre de la base nueva solo admite minúsculas, números y _."
exigir_variables PGHOST PGUSER PGPASSWORD
if [[ "$verificacion" == --sin-verificar ]]; then
    avisar "SIN VERIFICAR el origen de la copia. Una copia falsa puede ejecutar órdenes en el servidor de base de datos: hazlo solo en un PostgreSQL local y desechable, nunca en el de producción."
    # Los servidores de Railway, por dentro o por fuera, siempre tienen un dominio con puntos.
    # Un número solo (decimal o 0x...) también es una dirección IP.
    [[ "$PGHOST" == host.docker.internal || "$PGHOST" == 127.0.0.1 ||
        ("$PGHOST" =~ ^[A-Za-z0-9_-]+$ && ! "$PGHOST" =~ ^([0-9]+|0[xX][0-9a-fA-F]+)$) ]] \
        || fallar "--sin-verificar solo se admite con un PostgreSQL local (host.docker.internal o un contenedor)."
else
    [[ "$verificacion" =~ ^[0-9a-fA-F]{64}$ ]] || fallar "el SHA-256 no es válido: son 64 cifras hexadecimales."
fi
[[ ! -t 0 ]] || fallar "la clave privada se pasa por la entrada estándar: ... < clave-privada.txt"
clave=$(cat)
[[ "$clave" == *AGE-SECRET-KEY-* ]] || fallar "lo recibido por la entrada estándar no es una clave privada de age."

# El nombre del host no basta (un túnel también parece local): sin verificar, el servidor tiene que estar vacío.
# La base postgres existe siempre, pero no puede tener tablas: hay instalaciones que guardan ahí los datos.
exigir_servidor_vacio() {
    local ocupado
    ocupado=$(consultar -d postgres <<'SQL'
SELECT (SELECT count(*) FROM pg_database WHERE datname NOT IN ('postgres', 'template0', 'template1'))
     + (SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE c.relkind IN ('r', 'p', 'm', 'f') AND n.nspname <> 'information_schema' AND n.nspname !~ '^pg_');
SQL
    ) || fallar "no se pudo comprobar que el servidor esté vacío: no se restaura sin verificar."
    [[ "$ocupado" == 0 ]] \
        || fallar "--sin-verificar exige un PostgreSQL recién creado y vacío, y este tiene otras bases o tablas en \"postgres\". No se tocó nada."
}

descifrar() {
    timeout "$TOPE_SEGUNDOS" age -d -i <(printf '%s\n' "$clave") "$trabajo/copia.age" 2>"$errores_age"
}

# Los roles no van en la copia. Se buscan los que nombra antes de crear nada, para no dejar una base vacía.
comprobar_roles() {
    local faltan
    # pg_restore deja de leer al llegar a los datos; por eso no es una tubería (cortaría a age y parecería un fallo).
    pg_restore --schema-only --file=- 2>"$errores_restauracion" < <(descifrar) \
        | sed -nE \
            -e 'h; s/^ALTER DEFAULT PRIVILEGES FOR ROLE "?([^" ;]+)"? .*;$/\1/p; g' \
            -e 's/^ALTER .* OWNER TO "?([^" ;]+)"?;$/\1/p' \
            -e 's/^(GRANT|ALTER DEFAULT PRIVILEGES) .* TO "?([^" ;]+)"?( WITH GRANT OPTION)?;$/\2/p' \
        | sort -u >"$trabajo/roles-copia" || fallar "no se pudo leer el contenido de la copia."
    consultar -d postgres -c 'SELECT rolname FROM pg_roles' >"$trabajo/roles-servidor" \
        || fallar "no se pudo consultar el servidor de base de datos."
    faltan=$(grep -vxF -e PUBLIC -f "$trabajo/roles-servidor" "$trabajo/roles-copia" | paste -sd ' ' || true)
    [[ -z "$faltan" ]] || fallar "faltan roles en el servidor: $faltan. Créalos antes (copias/README.md, \"Restaurar\", paso 1). No se creó ninguna base."
}

[[ "$verificacion" != --sin-verificar ]] || exigir_servidor_vacio

inicio=$(date +%s)
informar "Copia elegida: $copia"
# Se descarga una sola vez: lo que se verifica es el mismo archivo que después se restaura.
almacen copyto "$destino/$copia" "$trabajo/copia.age" || fallar "no se pudo descargar la copia."
if [[ "$verificacion" != --sin-verificar ]]; then
    [[ "$(huella "$trabajo/copia.age")" == "${verificacion,,}" ]] \
        || fallar "el SHA-256 no coincide: no es el archivo que subió la tarea o el valor es de otra copia. NO la restaures. No se creó ninguna base."
    informar "SHA-256 correcto."
fi
# Se descifra entera sin guardar nada: así se sabe que está completa antes de crear la base.
descifrar >/dev/null || fallar "la copia no se pudo descifrar: la clave no es la suya o el archivo está dañado."
comprobar_roles

# CREATE DATABASE falla si la base ya existe: por eso esto no puede sobrescribir una base con datos.
consultar -d postgres -v base="$base" <<<"CREATE DATABASE :\"base\" TEMPLATE template0 ENCODING 'UTF8';" \
    || fallar "no se pudo crear la base $base. Si ya existe, elige otro nombre: nunca se restaura encima."

informar "Restaurando en la base nueva $base..."
# log_min_messages: si falla una fila, su contenido tampoco debe quedar en el log del servidor.
# lc_messages: error_de_restauracion reconoce los mensajes en inglés.
descifrar | PGOPTIONS='-c log_min_messages=fatal -c lc_messages=C' timeout "$TOPE_SEGUNDOS" \
    pg_restore --no-password --exit-on-error --single-transaction --dbname="$base" 2>"$errores_restauracion" \
    || fallar "la restauración falló y la base $base quedó vacía: bórrala (DROP DATABASE) y corrige la causa."

consultar -d "$base" -c 'ANALYZE' || fallar "se restauró, pero falló ANALYZE."
consultar -d "$base" -f /copias/comprobar.sql || fallar "se restauró, pero la base $base no pasó las comprobaciones."
informar "Restauración completa y comprobada en $(($(date +%s) - inicio)) s."
