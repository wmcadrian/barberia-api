-- =====================================================================
-- V1 · Esquema inicial del sistema de barbería (historia F1-02)
-- Basado en el documento de requisitos (modelo de datos inicial).
-- Fechas y horas en timestamptz (UTC en la base; la app usa America/Lima).
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS btree_gist;   -- para la restricción EXCLUDE de citas

-- ---------------------------------------------------------------------
-- Sede y configuración del negocio
-- ---------------------------------------------------------------------
CREATE TABLE sede (
    id                       uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    nombre                   varchar(120) NOT NULL,
    direccion                varchar(250),
    telefono                 varchar(20),
    zona_horaria             varchar(40)  NOT NULL DEFAULT 'America/Lima',
    intervalo_inicio_min     smallint     NOT NULL DEFAULT 30  CHECK (intervalo_inicio_min > 0),
    margen_min               smallint     NOT NULL DEFAULT 10  CHECK (margen_min >= 0),
    anticipacion_min         smallint     NOT NULL DEFAULT 60  CHECK (anticipacion_min >= 0),
    dias_max_adelante        smallint     NOT NULL DEFAULT 30  CHECK (dias_max_adelante > 0),
    adelanto_monto           numeric(8,2) NOT NULL DEFAULT 10.00 CHECK (adelanto_monto >= 0),
    minutos_para_pagar       smallint     NOT NULL DEFAULT 20  CHECK (minutos_para_pagar > 0),
    horas_para_validar       smallint     NOT NULL DEFAULT 2   CHECK (horas_para_validar > 0),
    horas_limite_cancelar    smallint     NOT NULL DEFAULT 24  CHECK (horas_limite_cancelar >= 0),
    tolerancia_no_asistio_min smallint    NOT NULL DEFAULT 15  CHECK (tolerancia_no_asistio_min >= 0),
    max_citas_activas        smallint     NOT NULL DEFAULT 2   CHECK (max_citas_activas > 0),
    creada_en                timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE horario_apertura (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sede_id     uuid NOT NULL REFERENCES sede(id),
    dia_semana  smallint NOT NULL CHECK (dia_semana BETWEEN 1 AND 7),  -- 1 = lunes (ISO)
    abre        time NOT NULL,
    cierra      time NOT NULL,
    CHECK (cierra > abre),
    UNIQUE (sede_id, dia_semana)
);

CREATE TABLE feriado (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sede_id      uuid NOT NULL REFERENCES sede(id),
    fecha        date NOT NULL,
    descripcion  varchar(120) NOT NULL,
    UNIQUE (sede_id, fecha)
);

-- ---------------------------------------------------------------------
-- Usuarios y roles (un usuario puede ser ADMIN y BARBERO a la vez)
-- ---------------------------------------------------------------------
CREATE TABLE usuario (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email            varchar(254) NOT NULL,
    hash_contrasena  varchar(100),                 -- null hasta que acepta la invitación
    verificado       boolean NOT NULL DEFAULT false,
    activo           boolean NOT NULL DEFAULT true,
    creado_en        timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_usuario_email ON usuario (lower(email));

CREATE TABLE usuario_rol (
    usuario_id  uuid NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
    rol         varchar(20) NOT NULL CHECK (rol IN ('ADMIN', 'BARBERO', 'CLIENTE')),
    PRIMARY KEY (usuario_id, rol)
);

-- ---------------------------------------------------------------------
-- Clientes (el email es la llave, con o sin cuenta)
-- ---------------------------------------------------------------------
CREATE TABLE cliente (
    id                              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    usuario_id                      uuid UNIQUE REFERENCES usuario(id),
    email                           varchar(254) NOT NULL,
    nombre                          varchar(120) NOT NULL,
    telefono                        varchar(9)   NOT NULL CHECK (telefono ~ '^9[0-9]{8}$'),
    fecha_nacimiento                date,
    consentimiento_privacidad_en    timestamptz,
    consentimiento_marketing        boolean NOT NULL DEFAULT false,
    visitas                         integer NOT NULL DEFAULT 0 CHECK (visitas >= 0),
    beneficios_disponibles          integer NOT NULL DEFAULT 0 CHECK (beneficios_disponibles >= 0),
    inasistencias_con_beneficio     integer NOT NULL DEFAULT 0 CHECK (inasistencias_con_beneficio >= 0),
    creado_en                       timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_cliente_email ON cliente (lower(email));
CREATE INDEX ix_cliente_telefono ON cliente (telefono);

CREATE TABLE nota_cliente (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    cliente_id  uuid NOT NULL REFERENCES cliente(id) ON DELETE CASCADE,
    autor_id    uuid NOT NULL REFERENCES usuario(id),
    texto       varchar(500) NOT NULL,
    creada_en   timestamptz NOT NULL DEFAULT now(),
    editada_en  timestamptz
);

-- ---------------------------------------------------------------------
-- Barberos, servicios y horarios
-- ---------------------------------------------------------------------
CREATE TABLE barbero (
    id                       uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sede_id                  uuid NOT NULL REFERENCES sede(id),
    usuario_id               uuid UNIQUE REFERENCES usuario(id),
    nombre                   varchar(120) NOT NULL,
    especialidad             varchar(120),
    foto_key                 varchar(300),
    yape_numero              varchar(9) CHECK (yape_numero IS NULL OR yape_numero ~ '^9[0-9]{8}$'),
    yape_qr_key              varchar(300),
    activo                   boolean NOT NULL DEFAULT true,
    ultima_asignacion_auto   timestamptz,
    creado_en                timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE servicio (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sede_id       uuid NOT NULL REFERENCES sede(id),
    nombre        varchar(80)  NOT NULL,
    descripcion   varchar(250),
    duracion_min  smallint     NOT NULL CHECK (duracion_min > 0),
    precio        numeric(8,2) NOT NULL CHECK (precio >= 10),
    activo        boolean NOT NULL DEFAULT true,
    creado_en     timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE barbero_servicio (
    barbero_id   uuid NOT NULL REFERENCES barbero(id) ON DELETE CASCADE,
    servicio_id  uuid NOT NULL REFERENCES servicio(id) ON DELETE CASCADE,
    PRIMARY KEY (barbero_id, servicio_id)
);

CREATE TABLE horario_barbero (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    barbero_id       uuid NOT NULL REFERENCES barbero(id) ON DELETE CASCADE,
    dia_semana       smallint NOT NULL CHECK (dia_semana BETWEEN 1 AND 7),
    entrada          time NOT NULL,
    salida           time NOT NULL,
    descanso_inicio  time,
    descanso_fin     time,
    CHECK (salida > entrada),
    CHECK ((descanso_inicio IS NULL AND descanso_fin IS NULL)
        OR (descanso_inicio IS NOT NULL AND descanso_fin > descanso_inicio)),
    UNIQUE (barbero_id, dia_semana)
);

-- Bloqueos: vacaciones, descansos puntuales y cierres del día.
-- barbero_id NULL = afecta a toda la barbería (cierre del día).
CREATE TABLE bloqueo (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sede_id     uuid NOT NULL REFERENCES sede(id),
    barbero_id  uuid REFERENCES barbero(id) ON DELETE CASCADE,
    tipo        varchar(20) NOT NULL CHECK (tipo IN ('DESCANSO', 'VACACIONES', 'CIERRE_DEL_DIA', 'OTRO')),
    inicio      timestamptz NOT NULL,
    fin         timestamptz NOT NULL,
    motivo      varchar(250),
    creado_por  uuid REFERENCES usuario(id),
    creado_en   timestamptz NOT NULL DEFAULT now(),
    CHECK (fin > inicio)
);
CREATE INDEX ix_bloqueo_rango ON bloqueo USING gist (barbero_id, tstzrange(inicio, fin));

-- ---------------------------------------------------------------------
-- Citas
-- ---------------------------------------------------------------------
CREATE TABLE cita (
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    codigo               char(6) NOT NULL UNIQUE CHECK (codigo ~ '^[0-9]{6}$'),
    sede_id              uuid NOT NULL REFERENCES sede(id),
    cliente_id           uuid NOT NULL REFERENCES cliente(id),
    barbero_id           uuid NOT NULL REFERENCES barbero(id),
    servicio_id          uuid NOT NULL REFERENCES servicio(id),
    inicio               timestamptz NOT NULL,
    fin                  timestamptz NOT NULL,          -- fin del servicio
    ocupa_hasta          timestamptz NOT NULL,          -- fin + margen: lo que bloquea la agenda
    precio               numeric(8,2) NOT NULL,         -- precio al momento de reservar
    estado               varchar(20) NOT NULL CHECK (estado IN (
                             'PENDIENTE_PAGO', 'PAGO_POR_VALIDAR', 'PAGO_OBSERVADO', 'CONFIRMADA',
                             'COMPLETADA', 'NO_ASISTIO', 'SIN_CERRAR', 'CANCELADA')),
    origen               varchar(10) NOT NULL CHECK (origen IN ('CUENTA', 'INVITADO', 'ADMIN')),
    modo_adelanto        varchar(20) NOT NULL CHECK (modo_adelanto IN (
                             'EN_LINEA', 'PAGADO_EN_LOCAL', 'SIN_ADELANTO', 'BENEFICIO')),
    asignacion_auto      boolean NOT NULL DEFAULT false,  -- "cualquiera disponible"
    pago_vence_en        timestamptz,                     -- fin de los 20 min para pagar
    validacion_vence_en  timestamptz,                     -- fin del plazo del barbero
    cancelada_por        varchar(20) CHECK (cancelada_por IN (
                             'CLIENTE', 'CLIENTE_AVISO', 'BARBERIA', 'PAGO_NO_VALIDADO', 'PAGO_VENCIDO')),
    motivo_cancelacion   varchar(250),
    cancelada_en         timestamptz,
    cerrada_por          uuid REFERENCES usuario(id),
    cerrada_en           timestamptz,
    creada_por           uuid REFERENCES usuario(id),     -- null si la creó un invitado
    creada_en            timestamptz NOT NULL DEFAULT now(),
    actualizada_en       timestamptz NOT NULL DEFAULT now(),
    version              integer NOT NULL DEFAULT 0,
    CHECK (fin > inicio),
    CHECK (ocupa_hasta >= fin),
    CHECK ((estado = 'CANCELADA') = (cancelada_por IS NOT NULL)),
    -- Dos citas activas del mismo barbero no pueden solaparse (regla de negocio 3).
    CONSTRAINT ex_cita_sin_solapamiento EXCLUDE USING gist (
        barbero_id WITH =,
        tstzrange(inicio, ocupa_hasta) WITH &&
    ) WHERE (estado IN ('PENDIENTE_PAGO', 'PAGO_POR_VALIDAR', 'PAGO_OBSERVADO', 'CONFIRMADA'))
);
CREATE INDEX ix_cita_barbero_inicio ON cita (barbero_id, inicio);
CREATE INDEX ix_cita_cliente ON cita (cliente_id, inicio);
CREATE INDEX ix_cita_estado ON cita (estado) WHERE estado IN ('PENDIENTE_PAGO', 'PAGO_POR_VALIDAR', 'PAGO_OBSERVADO');

-- Pago del adelanto: hasta dos intentos por cita (el segundo es el reintento).
CREATE TABLE pago_adelanto (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    cita_id         uuid NOT NULL REFERENCES cita(id) ON DELETE CASCADE,
    intento         smallint NOT NULL CHECK (intento IN (1, 2)),
    nro_operacion   varchar(20) NOT NULL CHECK (nro_operacion ~ '^[0-9]{4,20}$'),
    captura_key     varchar(300),
    monto           numeric(8,2) NOT NULL,
    estado          varchar(15) NOT NULL CHECK (estado IN ('POR_VALIDAR', 'VALIDADO', 'OBSERVADO')),
    motivo          varchar(250),
    enviado_en      timestamptz NOT NULL DEFAULT now(),
    validado_por    uuid REFERENCES usuario(id),
    validado_en     timestamptz,
    UNIQUE (cita_id, intento)
);
-- Un mismo número de operación no se acepta dos veces en todo el sistema (decisión 3.4).
CREATE UNIQUE INDEX ux_pago_nro_operacion ON pago_adelanto (nro_operacion);

-- Token del enlace "Ver mi reserva": en la base solo se guarda el hash.
CREATE TABLE token_gestion (
    cita_id      uuid PRIMARY KEY REFERENCES cita(id) ON DELETE CASCADE,
    hash         char(64) NOT NULL UNIQUE,
    creado_en    timestamptz NOT NULL DEFAULT now(),
    revocado_en  timestamptz
);

-- Tokens de un solo uso: acceso a "Mis citas", verificación de email y recuperación de contraseña.
CREATE TABLE token_acceso (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tipo       varchar(20) NOT NULL CHECK (tipo IN ('MIS_CITAS', 'VERIFICAR_EMAIL', 'RECUPERAR_CONTRASENA', 'INVITACION')),
    hash       char(64) NOT NULL UNIQUE,
    email      varchar(254) NOT NULL,
    vence_en   timestamptz NOT NULL,
    usado_en   timestamptz,
    creado_en  timestamptz NOT NULL DEFAULT now()
);

-- Lo que la barbería le debe a un cliente cuando cancela una cita ya pagada.
CREATE TABLE adelanto_por_devolver (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    cita_id      uuid REFERENCES cita(id),
    cliente_id   uuid NOT NULL REFERENCES cliente(id),
    monto        numeric(8,2) NOT NULL CHECK (monto > 0),
    motivo       varchar(250) NOT NULL,
    estado       varchar(15) NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE', 'DEVUELTO', 'OTRO_HORARIO')),
    nota         varchar(250),
    creado_en    timestamptz NOT NULL DEFAULT now(),
    creado_por   uuid REFERENCES usuario(id),
    cerrado_por  uuid REFERENCES usuario(id),
    cerrado_en   timestamptz,
    CHECK ((estado = 'PENDIENTE') = (cerrado_en IS NULL))
);
CREATE INDEX ix_adelanto_pendiente ON adelanto_por_devolver (creado_en) WHERE estado = 'PENDIENTE';

-- ---------------------------------------------------------------------
-- Lista de espera y fidelización
-- ---------------------------------------------------------------------
CREATE TABLE lista_espera (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    cliente_id   uuid NOT NULL REFERENCES cliente(id),
    servicio_id  uuid NOT NULL REFERENCES servicio(id),
    barbero_id   uuid REFERENCES barbero(id),          -- null = cualquiera
    fecha        date NOT NULL,
    franja       varchar(10) NOT NULL CHECK (franja IN ('MANANA', 'TARDE', 'TODO_EL_DIA')),
    estado       varchar(10) NOT NULL DEFAULT 'ESPERANDO' CHECK (estado IN ('ESPERANDO', 'AVISADO', 'RESERVO', 'VENCIDA')),
    creada_en    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_lista_espera_fecha ON lista_espera (fecha) WHERE estado IN ('ESPERANDO', 'AVISADO');

CREATE TABLE regla_fidelizacion (
    id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sede_id               uuid NOT NULL REFERENCES sede(id),
    visitas_requeridas    smallint NOT NULL DEFAULT 10 CHECK (visitas_requeridas > 0),
    servicio_beneficio_id uuid REFERENCES servicio(id),
    inasistencias_para_adelanto smallint NOT NULL DEFAULT 2,
    activa                boolean NOT NULL DEFAULT true
);

-- ---------------------------------------------------------------------
-- Auditoría y correos enviados
-- ---------------------------------------------------------------------
CREATE TABLE auditoria (
    id              bigserial PRIMARY KEY,
    usuario_id      uuid REFERENCES usuario(id),
    actor           varchar(120) NOT NULL,          -- nombre visible (incluye invitados)
    entidad         varchar(40)  NOT NULL,
    entidad_id      varchar(40)  NOT NULL,
    accion          varchar(40)  NOT NULL,
    valor_anterior  jsonb,
    valor_nuevo     jsonb,
    creado_en       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_auditoria_entidad ON auditoria (entidad, entidad_id);
CREATE INDEX ix_auditoria_fecha ON auditoria (creado_en);

CREATE TABLE email_enviado (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tipo          varchar(40)  NOT NULL,
    destinatario  varchar(254) NOT NULL,
    cita_id       uuid REFERENCES cita(id) ON DELETE SET NULL,
    estado        varchar(10)  NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE', 'ENVIADO', 'FALLIDO')),
    intentos      smallint     NOT NULL DEFAULT 0,
    error         varchar(500),
    creado_en     timestamptz  NOT NULL DEFAULT now(),
    enviado_en    timestamptz
);
CREATE INDEX ix_email_pendiente ON email_enviado (creado_en) WHERE estado = 'PENDIENTE';
