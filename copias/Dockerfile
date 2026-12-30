# F1-08 · Tarea de copias de seguridad (no es la API). Ver copias/README.md.
# Hace una copia y termina: la programación diaria la pone el cron de Railway.
FROM alpine:3.24.4@sha256:f59abe656b692d901e184be3445e084786602108599d2a51d229c0f5a48c71bf

# Versión mayor y menor fijadas; las correcciones (última cifra) sí entran, porque Alpine retira
# los paquetes anteriores y una versión exacta dejaría de construirse.
# pg_dump debe ser de la misma versión mayor que el servidor (17): si la base sube de versión, cambiar aquí
# postgresql17-client antes de la siguiente copia.
RUN apk add --no-cache \
        bash \
        ca-certificates \
        curl \
        'postgresql17-client~17' \
        'age~1.3' \
        'rclone~1.75' \
    && adduser -D -H -u 10001 copias

COPY comun.sh copiar.sh restaurar.sh comprobar.sql /copias/
# Los permisos se ponen aquí porque en Windows git no conserva el de ejecución.
RUN chmod 0644 /copias/comun.sh /copias/comprobar.sql \
    && chmod 0755 /copias/copiar.sh /copias/restaurar.sh

# Permite escribir "restaurar.sh" sin ruta (Git Bash en Windows cambia las que empiezan por /).
ENV PATH="/copias:${PATH}"

USER copias
WORKDIR /tmp
CMD ["copiar.sh"]
