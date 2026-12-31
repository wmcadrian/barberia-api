package com.barberia.copias;

import com.github.dockerjava.api.command.InspectContainerResponse;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.ExecConfig;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.StartupCheckStrategy;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Lo que rodea a la tarea de copias (F1-08): una base con los roles de producción del README, un
 * almacenamiento compatible con S3 y la imagen real de {@code copias/}. Se crea una vez para todas
 * las pruebas del paquete; Testcontainers lo elimina al terminar.
 */
final class EntornoCopias {

    static final String BASE = "barberia";
    static final String CLAVE_PRUEBA = "clave-de-prueba-7731";
    private static final String BUCKET = "copias-prueba";
    private static final String S3_CLAVE = "acceso-prueba";
    private static final String S3_SECRETO = "secreto-prueba-9942";

    private static EntornoCopias instancia;

    private static final Pattern COPIA_SUBIDA = Pattern.compile("Copia (\\S+) subida .* SHA-256 ([0-9a-f]{64})");

    /** Servicio de avisos falso: anota la petición y responde 200, o 301 si la ruta lleva "redirige". */
    private static final String RECEPTOR_AVISOS = """
            #!/bin/sh
            read -r peticion
            echo "$peticion" >>/tmp/avisos.txt
            case "$peticion" in *redirige*) estado='301 Moved' ;; *) estado='200 OK' ;; esac
            printf "HTTP/1.1 $estado\\r\\nContent-Length: 0\\r\\nConnection: close\\r\\n\\r\\n"
            """;

    record Resultado(long codigo, String salida) {

        String nombreCopia() {
            return dato(1);
        }

        String sha256() {
            return dato(2);
        }

        private String dato(int grupo) {
            Matcher linea = COPIA_SUBIDA.matcher(salida);
            if (!linea.find()) {
                throw new IllegalStateException("La copia no terminó bien: " + salida);
            }
            return linea.group(grupo);
        }
    }

    private final Network red = Network.newNetwork();
    // Nombre fijo y sin borrar la imagen: así Docker reutiliza sus capas entre ejecuciones.
    private final ImageFromDockerfile imagen = new ImageFromDockerfile("barberia-copias-prueba", false)
            .withDockerfile(Path.of("copias", "Dockerfile"));
    private final PostgreSQLContainer postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))
            .withDatabaseName(BASE)
            .withUsername("administrador")
            .withPassword(CLAVE_PRUEBA)
            .withNetwork(red)
            .withNetworkAliases("bd");
    /** Servidor vacío, el único que admite --sin-verificar. */
    private final PostgreSQLContainer desechable = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))
            .withDatabaseName("postgres")
            .withUsername("administrador")
            .withPassword(CLAVE_PRUEBA)
            .withNetwork(red)
            .withNetworkAliases("desechable");
    private final GenericContainer<?> almacen = new GenericContainer<>(DockerImageName.parse(
            "versity/versitygw:v1.12.0@sha256:6c597c8e9f7aa4ea25ebc1c414349949d1b385a08eac84705e1ec2a876bb8158"))
            .withEnv(Map.of("ROOT_ACCESS_KEY", S3_CLAVE, "ROOT_SECRET_KEY", S3_SECRETO, "VGW_ALLOW_ANY_REGION", "true"))
            // El almacenamiento es una carpeta: una subcarpeta es un bucket.
            .withCopyToContainer(Transferable.of(""), "/tmp/datos/" + BUCKET + "/.inicio")
            .withCommand("posix", "/tmp/datos")
            .withNetwork(red)
            .withNetworkAliases("almacen")
            .withExposedPorts(7070)
            .waitingFor(Wait.forListeningPort());
    /** La misma imagen, encendida, para preparar y mirar el almacenamiento, crear claves y recibir avisos. */
    private final GenericContainer<?> herramientas = new GenericContainer<>(imagen)
            .withNetwork(red)
            .withNetworkAliases("avisos")
            .withCopyToContainer(Transferable.of(RECEPTOR_AVISOS, 0755), "/tmp/receptor.sh")
            .withCommand("nc", "-lk", "-p", "8081", "-e", "/tmp/receptor.sh");

    private String clavePublica;
    private String clavePrivada;

    static synchronized EntornoCopias obtener() {
        if (instancia == null) {
            EntornoCopias nueva = new EntornoCopias();
            nueva.iniciar();
            instancia = nueva;
        }
        return instancia;
    }

    private void iniciar() {
        Startables.deepStart(postgres, desechable, almacen, herramientas).join();
        clavePrivada = otraClavePrivada();
        clavePublica = enHerramientas(Map.of("CLAVE", clavePrivada), "bash", "-c", "age-keygen -y <<<\"$CLAVE\"")
                .getStdout().trim();
        prepararBase();
        ejecutarEn(urlDesechable(), "administrador", """
                CREATE ROLE barberia_owner;
                CREATE ROLE barberia_api;
                CREATE ROLE barberia_copias;
                CREATE ROLE sin_permiso;
                """);
    }

    /** Mismos pasos que README.md, "Roles de base de datos en producción". */
    private void prepararBase() {
        ejecutarSql("administrador", BASE, """
                CREATE ROLE barberia_owner LOGIN PASSWORD '%1$s';
                CREATE ROLE barberia_api LOGIN PASSWORD '%1$s';
                CREATE ROLE barberia_copias LOGIN PASSWORD '%1$s';
                ALTER ROLE barberia_owner SET log_error_verbosity = 'terse';
                ALTER ROLE barberia_api SET log_error_verbosity = 'terse';
                ALTER ROLE barberia_copias SET log_error_verbosity = 'terse';
                GRANT CONNECT ON DATABASE barberia TO barberia_owner, barberia_api, barberia_copias;
                ALTER SCHEMA public OWNER TO barberia_owner;
                REVOKE CREATE ON SCHEMA public FROM PUBLIC;
                GRANT USAGE ON SCHEMA public TO barberia_api, barberia_copias;
                CREATE EXTENSION IF NOT EXISTS btree_gist;
                GRANT SET ON PARAMETER barberia.purga_auditoria TO barberia_owner;
                -- Puede leer el historial de Flyway, pero no los datos.
                CREATE ROLE sin_permiso LOGIN PASSWORD '%1$s';
                GRANT USAGE ON SCHEMA public TO sin_permiso;
                CREATE DATABASE vacia;
                """.formatted(CLAVE_PRUEBA));
        Flyway.configure().dataSource(urlJdbc(BASE), "barberia_owner", CLAVE_PRUEBA)
                .locations("classpath:db/migration").load().migrate();
        ejecutarSql("barberia_owner", BASE, """
                GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO barberia_api;
                GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO barberia_api;
                REVOKE ALL ON flyway_schema_history FROM barberia_api;
                REVOKE UPDATE, DELETE, TRUNCATE ON auditoria FROM barberia_api;
                GRANT SELECT, INSERT ON auditoria TO barberia_api;
                GRANT EXECUTE ON FUNCTION purgar_auditoria() TO barberia_api;
                ALTER DEFAULT PRIVILEGES FOR ROLE barberia_owner IN SCHEMA public
                    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO barberia_api;
                ALTER DEFAULT PRIVILEGES FOR ROLE barberia_owner IN SCHEMA public
                    GRANT USAGE, SELECT ON SEQUENCES TO barberia_api;
                GRANT SELECT ON ALL TABLES IN SCHEMA public TO barberia_copias;
                GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO barberia_copias;
                ALTER DEFAULT PRIVILEGES FOR ROLE barberia_owner IN SCHEMA public GRANT SELECT ON TABLES TO barberia_copias;
                ALTER DEFAULT PRIVILEGES FOR ROLE barberia_owner IN SCHEMA public GRANT SELECT ON SEQUENCES TO barberia_copias;
                GRANT SELECT ON flyway_schema_history TO sin_permiso;
                """);
    }

    String logDeLaBase() {
        return postgres.getLogs();
    }

    String urlJdbc(String base) {
        return "jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/" + base;
    }

    void ejecutarSql(String usuario, String base, String sql) {
        ejecutarEn(urlJdbc(base), usuario, sql);
    }

    void ejecutarSqlEnDesechable(String sql) {
        ejecutarEn(urlDesechable(), "administrador", sql);
    }

    private String urlDesechable() {
        return "jdbc:postgresql://" + desechable.getHost() + ":" + desechable.getMappedPort(5432) + "/postgres";
    }

    private static void ejecutarEn(String url, String usuario, String sql) {
        try (Connection conexion = DriverManager.getConnection(url, usuario, CLAVE_PRUEBA);
                Statement sentencia = conexion.createStatement()) {
            // CREATE DATABASE no puede ir con otras sentencias: una a una.
            for (String parte : sql.split(";\\s*\\n")) {
                if (!parte.isBlank()) {
                    sentencia.execute(parte);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Variables con las que la tarea funciona; cada prueba usa su propio prefijo y cambia lo que necesite. */
    Map<String, String> variables(String prefijo) {
        Map<String, String> variables = new HashMap<>(Map.of(
                "PGHOST", "bd",
                "PGPORT", "5432",
                "PGDATABASE", BASE,
                "PGUSER", "barberia_copias",
                "PGPASSWORD", CLAVE_PRUEBA,
                "COPIAS_CLAVE_PUBLICA", clavePublica));
        variables.putAll(Map.of(
                "COPIAS_S3_ENDPOINT", "http://almacen:7070",
                "COPIAS_S3_BUCKET", BUCKET,
                "COPIAS_S3_ACCESS_KEY_ID", S3_CLAVE,
                "COPIAS_S3_SECRET_ACCESS_KEY", S3_SECRETO,
                "COPIAS_S3_PREFIJO", prefijo,
                "COPIAS_PERMITIR_HTTP", "solo-en-pruebas-locales",
                // Sin reintentos, para que las pruebas de fallos no se alarguen.
                "RCLONE_RETRIES", "1",
                "RCLONE_LOW_LEVEL_RETRIES", "1"));
        return variables;
    }

    /** Ejecuta la tarea como lo hará Railway: un contenedor nuevo con el comando por defecto de la imagen. */
    Resultado copiar(Map<String, String> variables) {
        return ejecutarTarea(variables, null);
    }

    /** Igual que {@link #copiar}, con un programa falso delante de rclone. */
    Resultado copiarConRclone(Map<String, String> variables, String guion) {
        return ejecutarTarea(variables, guion);
    }

    private Resultado ejecutarTarea(Map<String, String> variables, String rcloneFalso) {
        try (GenericContainer<?> tarea = new GenericContainer<>(imagen)) {
            tarea.withNetwork(red).withEnv(variables).withStartupCheckStrategy(new HastaQueTermine());
            if (rcloneFalso != null) {
                tarea.withCopyToContainer(Transferable.of(rcloneFalso, 0755), "/usr/local/bin/rclone");
            }
            tarea.start();
            return new Resultado(tarea.getCurrentContainerInfo().getState().getExitCodeLong(), tarea.getLogs());
        }
    }

    Resultado restaurar(String prefijo, String copia, String baseNueva, String verificacion, String clave) {
        return restaurar(Map.of(), prefijo, copia, baseNueva, verificacion, clave);
    }

    Resultado restaurar(Map<String, String> cambios, String prefijo, String... argumentosYClave) {
        Map<String, String> variables = variables(prefijo);
        variables.put("PGUSER", "administrador");
        variables.put("CLAVE", argumentosYClave[3]);
        variables.putAll(cambios);
        ExecResult resultado = enHerramientas(variables, "bash", "-c",
                "/copias/restaurar.sh \"$0\" \"$1\" $2 <<<\"$CLAVE\"",
                argumentosYClave[0], argumentosYClave[1], argumentosYClave[2]);
        return new Resultado(resultado.getExitCode(), resultado.getStdout() + resultado.getStderr());
    }

    /** Deja en {@code nueva} la copia {@code nombre} sin sus últimos bytes. */
    void ponerCopiaTruncada(String prefijo, String nombre, String nueva) {
        exigirExito(enHerramientas(variables(prefijo), "bash", "-c", """
                source /copias/comun.sh; preparar_almacenamiento
                rclone cat "$destino/$0" | head -c -20 | rclone rcat "$destino/$1"
                """, nombre, nueva));
    }

    /** Lo que mostraría el log si pg_restore hubiera escrito {@code errores}. */
    String detalleDeRestauracion(String errores) {
        ExecResult resultado = enHerramientas(Map.of("ERRORES", errores), "bash", "-c",
                "source /copias/comun.sh; echo \"$ERRORES\" >\"$errores_restauracion\"; mostrar_detalle");
        exigirExito(resultado);
        return resultado.getStderr();
    }

    String logDelServidor() {
        return postgres.getLogs();
    }

    long avisosRecibidos(String ruta) {
        return enHerramientas(Map.of(), "sh", "-c", "touch /tmp/avisos.txt; cat /tmp/avisos.txt").getStdout().lines()
                .filter(linea -> linea.contains(ruta)).count();
    }

    String otraClavePrivada() {
        return enHerramientas(Map.of(), "age-keygen").getStdout().lines()
                .filter(linea -> linea.startsWith("AGE-SECRET-KEY-")).findFirst().orElseThrow();
    }

    String clavePrivada() {
        return clavePrivada;
    }

    void ponerObjeto(String prefijo, String nombre) {
        rclone("rcat", prefijo, nombre);
    }

    byte[] primerosBytes(String prefijo, String nombre) {
        return rclone("cat", prefijo, nombre).getStdout().getBytes();
    }

    List<String> objetos(String prefijo) {
        ExecResult resultado = enHerramientas(variables(prefijo), "bash", "-c", """
                source /copias/comun.sh; preparar_almacenamiento
                rclone lsf -R --files-only "copias:$COPIAS_S3_BUCKET" --include "/$COPIAS_S3_PREFIJO/**"
                """);
        exigirExito(resultado);
        return resultado.getStdout().lines().map(linea -> linea.substring(prefijo.length() + 1)).sorted().toList();
    }

    private ExecResult rclone(String accion, String prefijo, String nombre) {
        ExecResult resultado = enHerramientas(variables(prefijo), "bash", "-c", """
                source /copias/comun.sh; preparar_almacenamiento
                echo contenido | rclone "$0" "$destino/$1" | head -c 200
                """, accion, nombre);
        // "cat" se corta a propósito al leer solo el principio.
        if (!accion.equals("cat")) {
            exigirExito(resultado);
        }
        return resultado;
    }

    private ExecResult enHerramientas(Map<String, String> variables, String... comando) {
        try {
            return herramientas.execInContainer(ExecConfig.builder().envVars(variables).command(comando).build());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void exigirExito(ExecResult resultado) {
        if (resultado.getExitCode() != 0) {
            throw new IllegalStateException(resultado.getStderr());
        }
    }

    /** Da por arrancado el contenedor cuando termina, con cualquier código de salida. */
    private static final class HastaQueTermine extends StartupCheckStrategy {

        private HastaQueTermine() {
            withTimeout(Duration.ofSeconds(90));
        }

        @Override
        public StartupStatus checkStartupState(com.github.dockerjava.api.DockerClient cliente, String id) {
            InspectContainerResponse.ContainerState estado = getCurrentState(cliente, id);
            return "exited".equals(estado.getStatus()) ? StartupStatus.SUCCESSFUL : StartupStatus.NOT_YET_KNOWN;
        }
    }
}
