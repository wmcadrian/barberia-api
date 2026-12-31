package com.barberia.copias;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.copias.EntornoCopias.Resultado;
import com.barberia.correos.ContenidoCorreo;
import com.barberia.correos.CorreoSaliente;
import com.barberia.correos.EnvioCorreos;
import com.barberia.correos.PurgaCorreos;
import com.barberia.correos.TipoCorreo;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * F1-08: ciclo completo. Se copia una base con datos, se restaura en otra nueva y la API arranca sobre
 * ella con los roles de producción (Flyway como barberia_owner, la API como barberia_api).
 */
@SpringBootTest
@AutoConfigureMockMvc
class RestauracionCopiaTest {

    private static final String PREFIJO = "ciclo-completo";
    private static final String RESTAURADA = "barberia_restaurada";
    private static final String CITAS = "SELECT * FROM cita ORDER BY codigo";
    private static final String AUDITORIA = "SELECT id, actor, entidad, accion, valor_nuevo::text, creado_en FROM auditoria ORDER BY id";

    private static final String INSERTAR_CITA = """
            INSERT INTO cita (codigo, sede_id, cliente_id, barbero_id, servicio_id, inicio, fin, ocupa_hasta,
                              precio, estado, origen, modo_adelanto)
            SELECT '%s', s.sede_id, c.id, b.id, s.id, '2027-01-04T15:00Z', '2027-01-04T15:30Z', '2027-01-04T15:40Z',
                   25, 'CONFIRMADA', 'INVITADO', 'EN_LINEA'
            FROM servicio s, cliente c, barbero b
            """;

    private static final String FUTURA = "barberia-20991231T000000Z-00000000.dump.age";

    private static EntornoCopias entorno;
    private static Resultado copia;
    private static List<Map<String, Object>> citasOriginales;
    private static List<Map<String, Object>> auditoriaOriginal;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Flyway flyway;

    @Autowired
    MockMvc mvc;

    @Autowired
    EnvioCorreos correos;

    @Autowired
    PurgaCorreos purgaCorreos;

    @Autowired
    TransactionTemplate transaccion;

    @DynamicPropertySource
    static void copiarYRestaurar(DynamicPropertyRegistry propiedades) {
        entorno = EntornoCopias.obtener();
        entorno.ejecutarSql("barberia_api", EntornoCopias.BASE, """
                INSERT INTO cliente (email, nombre, telefono) VALUES ('ana@prueba.pe', 'Ana Ñañez', '999999999');
                INSERT INTO barbero (sede_id, nombre) SELECT id, 'Luis' FROM sede;
                INSERT INTO servicio (sede_id, nombre, duracion_min, precio) SELECT id, 'Corte', 30, 25 FROM sede;
                INSERT INTO auditoria (actor, entidad, entidad_id, accion, valor_nuevo)
                VALUES ('Ana Ñañez', 'cita', '111111', 'CREAR', '{"estado": "CONFIRMADA"}');
                """ + INSERTAR_CITA.formatted("111111") + ";\n");
        // Una tabla creada después de dar los permisos, como hará una migración futura.
        entorno.ejecutarSql("barberia_owner", EntornoCopias.BASE, """
                CREATE TABLE tabla_futura (id bigserial PRIMARY KEY, dato text);
                INSERT INTO tabla_futura (dato) VALUES ('también se copia');
                """);
        JdbcTemplate original = conexion(EntornoCopias.BASE);
        citasOriginales = original.queryForList(CITAS);
        auditoriaOriginal = original.queryForList(AUDITORIA);

        copia = entorno.copiar(entorno.variables(PREFIJO));
        exito(copia);
        // Alguien con el token del almacenamiento deja una copia que "ultima" no debe elegir.
        entorno.ponerObjeto(PREFIJO, FUTURA);
        Resultado restauracion =
                entorno.restaurar(PREFIJO, "ultima", RESTAURADA, copia.sha256(), entorno.clavePrivada());
        exito(restauracion);
        assertThat(restauracion.salida()).contains("Copia elegida: " + copia.nombreCopia(), "SHA-256 correcto",
                        "copia con fecha futura, sospechosa: " + FUTURA,
                        "Citas: 1", "Auditoría: 1", "Restauración completa y comprobada")
                .doesNotContain("ana@prueba.pe");

        propiedades.add("spring.datasource.url", () -> entorno.urlJdbc(RESTAURADA) + "?logServerErrorDetail=false");
        propiedades.add("spring.datasource.username", () -> "barberia_api");
        propiedades.add("spring.datasource.password", () -> EntornoCopias.CLAVE_PRUEBA);
        propiedades.add("spring.flyway.user", () -> "barberia_owner");
        propiedades.add("spring.flyway.password", () -> EntornoCopias.CLAVE_PRUEBA);
    }

    private static JdbcTemplate conexion(String base) {
        return new JdbcTemplate(
                new DriverManagerDataSource(entorno.urlJdbc(base), "barberia_api", EntornoCopias.CLAVE_PRUEBA));
    }

    private static void exito(Resultado resultado) {
        assertThat(resultado.codigo()).as(resultado.salida()).isZero();
    }

    @Test
    void laApiArrancaSobreLaBaseRestauradaSinMigracionesPendientes() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.info().applied()).isNotEmpty();
    }

    @Test
    void conservaLasCitasYLaAuditoriaConSuFechaOriginal() {
        assertThat(citasOriginales).hasSize(1);
        assertThat(auditoriaOriginal).hasSize(1);
        assertThat(jdbc.queryForList(CITAS)).isEqualTo(citasOriginales);
        assertThat(jdbc.queryForList(AUDITORIA)).isEqualTo(auditoriaOriginal);
    }

    @Test
    void conservaLasReglasYLosPermisosDeLaBase() {
        assertThatThrownBy(() -> jdbc.update(INSERTAR_CITA.formatted("222222")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ex_cita_sin_solapamiento");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM auditoria"))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> entorno.ejecutarSql("barberia_owner", RESTAURADA, "DELETE FROM auditoria"))
                .hasStackTraceContaining("solo inserción");
        assertThat(jdbc.queryForObject("SELECT purgar_auditoria()", Long.class)).isZero();
    }

    /** F1-09: los valores de una fila rechazada (correos de clientes) no llegan al error ni al log de PostgreSQL. */
    @Test
    void unErrorDeLaBaseNoMuestraLaFilaNiEnLaConexionDeLaApiNiEnLaDeFlyway() {
        String insertar = "INSERT INTO cliente (email, nombre, telefono) VALUES (?, 'X', 'mal')";
        JdbcTemplate deFlyway = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        assertThat(deFlyway.queryForObject("SELECT current_user", String.class)).isEqualTo("barberia_owner");
        for (JdbcTemplate conexion : List.of(jdbc, deFlyway)) {
            assertThatThrownBy(() -> conexion.update(insertar, "privado@prueba.pe"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("violates check constraint")
                    .satisfies(e -> assertThat(e.getMessage()).doesNotContain("privado@prueba.pe"));
            assertThat(conexion.queryForObject("SHOW log_error_verbosity", String.class)).isEqualTo("terse");
        }
        assertThat(entorno.logDeLaBase()).contains("violates check constraint").doesNotContain("privado@prueba.pe");
    }

    /** F1-09: la cola de correos no necesita más permisos que los de cualquier tabla. */
    @Test
    void laApiEncolaDescartaYPurgaCorreosConSuRolDeProduccion() {
        String email = "ana@prueba.pe";
        transaccion.executeWithoutResult(t -> correos.enviar(new CorreoSaliente(TipoCorreo.RECUPERAR_CONTRASENA, email,
                "Asunto", ContenidoCorreo.titulado("Título"))));
        assertThat(jdbc.queryForList("SELECT id FROM email_enviado WHERE estado = 'PENDIENTE' FOR UPDATE SKIP LOCKED")).hasSize(1);
        assertThat(transaccion.<Integer>execute(t -> correos.descartarPendientes(TipoCorreo.RECUPERAR_CONTRASENA, email)))
                .isEqualTo(1);
        jdbc.update("UPDATE email_enviado SET creado_en = now() - interval '91 days'");

        assertThat(purgaCorreos.purgar()).isEqualTo(1);
    }

    @Test
    void elRolDeCopiasCopiaLasTablasFuturasPeroNoLeeLasContrasenasDeLosRolesNiEscribe() {
        assertThat(jdbc.queryForObject("SELECT dato FROM tabla_futura", String.class)).isEqualTo("también se copia");
        assertThatThrownBy(() -> entorno.ejecutarSql("barberia_copias", EntornoCopias.BASE, "SELECT rolpassword FROM pg_authid"))
                .hasStackTraceContaining("permission denied for table pg_authid");
        assertThatThrownBy(() -> entorno.ejecutarSql("barberia_copias", EntornoCopias.BASE, "DELETE FROM cita"))
                .hasStackTraceContaining("permission denied for table cita");
    }

    @Test
    void loGuardadoEstaCifrado() {
        assertThat(new String(entorno.primerosBytes(PREFIJO, copia.nombreCopia()))).startsWith("age-encryption.org/v1");
    }

    @Test
    void nuncaRestauraEncimaDeUnaBaseQueYaExiste() {
        rechaza(copia.nombreCopia(), EntornoCopias.BASE, copia.sha256(), entorno.clavePrivada(), "no se pudo crear la base");
        assertThat(conexion(EntornoCopias.BASE).queryForList(CITAS)).isEqualTo(citasOriginales);
    }

    @Test
    void sinElSha256DeLaCopiaNoRestauraNiCreaLaBase() {
        String clave = entorno.clavePrivada();
        rechaza("ultima", "rechazada", "0".repeat(64), clave, "el SHA-256 no coincide");
        rechaza("ultima", "rechazada", "", clave, "uso: restaurar.sh");
        rechaza("ultima", "rechazada", "abc", clave, "el SHA-256 no es válido");
        assertThat(existe("rechazada")).isFalse();
    }

    /** Un nombre con puntos, una IP escrita como un número y un servidor inaccesible. */
    @ParameterizedTest
    @CsvSource({
        "postgres.railway.internal, solo se admite con un PostgreSQL local",
        "10.0.0.5,                  solo se admite con un PostgreSQL local",
        "2886991875,                solo se admite con un PostgreSQL local",
        "0xAC140003,                solo se admite con un PostgreSQL local",
        "no-existe,                 no se pudo comprobar que el servidor esté vacío",
        "bd,                        exige un PostgreSQL recién creado y vacío",
    })
    void sinVerificarRechazaLosServidoresQueNoSonLocalesYVacios(String host, String mensaje) {
        Resultado resultado = sinVerificar(Map.of("PGHOST", host), "ultima");

        assertThat(resultado.codigo()).isNotZero();
        assertThat(resultado.salida()).contains(mensaje);
        assertThat(existe("sin_verificar")).isFalse();
    }

    @Test
    void sinVerificarRechazaUnServidorConTablasEnLaBasePostgres() {
        entorno.ejecutarSqlEnDesechable("CREATE TABLE cita (id int)");
        try {
            Resultado resultado = sinVerificar(Map.of("PGHOST", "desechable"), "ultima");

            assertThat(resultado.codigo()).isNotZero();
            assertThat(resultado.salida()).contains("exige un PostgreSQL recién creado y vacío");
        } finally {
            entorno.ejecutarSqlEnDesechable("DROP TABLE cita");
        }
    }

    @Test
    void sinVerificarRestauraEnUnServidorVacioConAdvertenciaYSinDesviosDeConexion() {
        // Si no se ignoraran, estas variables impedirían conectar (o llevarían a otro servidor).
        Resultado resultado = sinVerificar(Map.of("PGHOST", "desechable", "PGHOSTADDR", "192.0.2.1",
                "PGSERVICE", "otro", "PGSERVICEFILE", "/tmp/otro.conf"), "ultima");
        try {
            exito(resultado);
            assertThat(resultado.salida()).contains("SIN VERIFICAR", "nunca en el de producción", "Citas: 1");
        } finally {
            entorno.ejecutarSqlEnDesechable("DROP DATABASE IF EXISTS sin_verificar");
        }
    }

    private static Resultado sinVerificar(Map<String, String> cambios, String nombre) {
        return entorno.restaurar(cambios, PREFIJO, nombre, "sin_verificar", "--sin-verificar", entorno.clavePrivada());
    }

    @Test
    void conOtraClaveOConUnaCopiaTruncadaNoRestauraNiCreaLaBase() {
        rechaza("ultima", "rechazada", copia.sha256(), entorno.otraClavePrivada(), "age: error: no identity matched");

        // Con fecha antigua, para que "ultima" siga siendo la buena en las demás pruebas.
        String truncada = "barberia-20200101T000000Z-00000000.dump.age";
        entorno.ponerCopiaTruncada(PREFIJO, copia.nombreCopia(), truncada);
        rechaza(truncada, "rechazada", copia.sha256(), entorno.clavePrivada(), "el SHA-256 no coincide");
        assertThat(sinVerificar(Map.of("PGHOST", "desechable"), truncada).salida()).contains("el archivo está dañado");
        assertThat(existe("rechazada")).isFalse();
    }

    @Test
    void siFaltaUnRolLoDiceAntesDeCrearLaBase() {
        prepararBaseMinima("con_rol_extra", """
                CREATE ROLE rol_extra;
                GRANT SELECT ON flyway_schema_history TO rol_extra;
                """);
        Resultado copiaConRol = copiarBase("con_rol_extra");
        entorno.ejecutarSql("administrador", "con_rol_extra", "DROP OWNED BY rol_extra;\nDROP ROLE rol_extra;\n");

        Resultado resultado = entorno.restaurar("con_rol_extra", copiaConRol.nombreCopia(), "rechazada",
                copiaConRol.sha256(), entorno.clavePrivada());

        assertThat(resultado.codigo()).isNotZero();
        assertThat(resultado.salida()).contains("faltan roles en el servidor: rol_extra.");
        assertThat(existe("rechazada")).isFalse();
    }

    @Test
    void siFallaUnaFilaSusDatosNoSalenEnElLogNiEnElDelServidor() {
        // La fila solo es válida en la base de origen: en cualquier otra falla su COPY.
        prepararBaseMinima("con_fallo", """
                CREATE TABLE persona (nombre text, CONSTRAINT solo_origen CHECK (current_database() = 'con_fallo'));
                INSERT INTO persona VALUES (E'Rosa Quispe\\npg_restore: error: rosa@prueba.pe');
                GRANT SELECT ON persona TO barberia_copias;
                """);
        Resultado copiaConFallo = copiarBase("con_fallo");

        Resultado resultado = entorno.restaurar("con_fallo", copiaConFallo.nombreCopia(), "fallida",
                copiaConFallo.sha256(), entorno.clavePrivada());

        assertThat(resultado.codigo()).isNotZero();
        assertThat(resultado.salida()).contains("la restauración falló", "COPY failed for table \"persona\"", "\"solo_origen\"")
                .doesNotContain("Rosa", "rosa@prueba.pe");
        assertThat(entorno.logDelServidor()).doesNotContain("Rosa", "rosa@prueba.pe");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"Rosa table \"quispe\"\"", "'Rosa table \"quispe\"'", "«Rosa» \"quispe\""})
    void siElMensajeDeErrorCitaUnDatoSeOmite(String cita) {
        String mensaje = "pg_restore: error: COPY failed for table \"cliente\": ERROR:  invalid input syntax for type date: ";

        String detalle = entorno.detalleDeRestauracion(mensaje + cita + """

                CONTEXT:  COPY cliente, line 1, column fecha_nacimiento: "Rosa
                pg_restore: error: rosa@prueba.pe\
                """);

        assertThat(detalle.strip()).isEqualTo(mensaje + "<valor omitido>");
    }

    private void rechaza(String nombre, String base, String verificacion, String clave, String mensaje) {
        Resultado resultado = entorno.restaurar(PREFIJO, nombre, base, verificacion, clave);
        assertThat(resultado.codigo()).isNotZero();
        assertThat(resultado.salida()).contains(mensaje).doesNotContain("AGE-SECRET-KEY");
    }

    private boolean existe(String base) {
        return jdbc.queryForObject("SELECT count(*) FROM pg_database WHERE datname = ?", Integer.class, base) > 0;
    }

    /** Una base con lo justo para que la tarea la acepte. */
    private static void prepararBaseMinima(String base, String sql) {
        entorno.ejecutarSql("administrador", EntornoCopias.BASE, "CREATE DATABASE " + base);
        entorno.ejecutarSql("administrador", base, """
                CREATE TABLE flyway_schema_history (success boolean);
                INSERT INTO flyway_schema_history VALUES (true);
                GRANT SELECT ON flyway_schema_history TO barberia_copias;
                """ + sql);
    }

    private static Resultado copiarBase(String base) {
        Map<String, String> variables = entorno.variables(base);
        variables.put("PGDATABASE", base);
        Resultado resultado = entorno.copiar(variables);
        exito(resultado);
        return resultado;
    }
}
