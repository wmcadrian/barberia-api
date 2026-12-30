package com.barberia.copias;

import static org.assertj.core.api.Assertions.assertThat;

import com.barberia.copias.EntornoCopias.Resultado;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * F1-08: retención de 7 días, aviso externo y fallos de la tarea de copias, ejecutando su imagen real.
 * Cada prueba tiene su prefijo y su contenedor, y varias esperan a reintentos: corren en paralelo entre sí, pero no con
 * otras clases (por eso @Execution va en los métodos y no aquí).
 */
class CopiaSeguridadTest {

    private static final String PATRON = "barberia-\\d{8}T\\d{6}Z-[0-9a-f]{8}\\.dump\\.age";

    private static EntornoCopias entorno;

    private String prefijo;
    private String antigua;
    private Map<String, String> variables;

    @BeforeAll
    static void iniciar() {
        entorno = EntornoCopias.obtener();
    }

    /** Cada prueba tiene su prefijo, con una copia vencida que solo puede borrar una copia correcta. */
    @BeforeEach
    void preparar() {
        prefijo = "prueba-" + UUID.randomUUID();
        antigua = nombreEnDias(-8);
        entorno.ponerObjeto(prefijo, antigua);
        variables = entorno.variables(prefijo);
        variables.put("COPIAS_AVISO_URL", "http://avisos:8081/" + prefijo);
    }

    private static String nombreEnDias(int dias) {
        String fecha = LocalDate.now(ZoneOffset.UTC).plusDays(dias).format(DateTimeFormatter.BASIC_ISO_DATE);
        return "barberia-" + fecha + "T083000Z-0a1b2c3d.dump.age";
    }

    /** Si la medianoche UTC cayera durante la prueba, lo de "hace 7 días" pasaría a ser de hace 8. */
    private static void evitarElCambioDeDia() throws InterruptedException {
        Duration faltan = Duration.between(LocalTime.now(ZoneOffset.UTC), LocalTime.MAX);
        if (faltan.toSeconds() < 60) {
            Thread.sleep(faltan.plusSeconds(1));
        }
    }

    @Test
    @Execution(ExecutionMode.CONCURRENT)
    void borraSoloLasCopiasPropiasDeMasDeSieteDias() throws Exception {
        evitarElCambioDeDia();
        String deHaceSiete = nombreEnDias(-7);
        String muyAntigua = nombreEnDias(-400);
        String futura = nombreEnDias(30);
        String otroArchivo = "barberia-20200101.dump";
        String enSubcarpeta = "otra/" + nombreEnDias(-30);
        String fueraDelPrefijo = nombreEnDias(-30);
        for (String nombre : new String[] {deHaceSiete, muyAntigua, futura, otroArchivo, enSubcarpeta}) {
            entorno.ponerObjeto(prefijo, nombre);
        }
        entorno.ponerObjeto(prefijo + "-vecino", fueraDelPrefijo);

        Resultado resultado = entorno.copiar(variables);

        assertThat(resultado.codigo()).as(resultado.salida()).isZero();
        assertThat(entorno.objetos(prefijo)).containsExactlyInAnyOrder(
                deHaceSiete, futura, otroArchivo, enSubcarpeta, resultado.nombreCopia());
        assertThat(resultado.nombreCopia()).matches(PATRON);
        assertThat(entorno.objetos(prefijo + "-vecino")).containsExactly(fueraDelPrefijo);
        assertThat(resultado.salida()).contains("Copias antiguas borradas: 2.")
                .contains("AVISO: hay una copia con fecha futura que no hizo esta tarea: " + futura);
    }

    @Test
    @Execution(ExecutionMode.CONCURRENT)
    void alTerminarBienAvisaUnaVezYLaUrlNoSaleEnElLog() {
        variables.merge("COPIAS_AVISO_URL", "?rid=1&create=0", String::concat);
        Resultado resultado = entorno.copiar(variables);

        assertThat(resultado.codigo()).as(resultado.salida()).isZero();
        assertThat(entorno.avisosRecibidos(prefijo + "?rid=1&create=0 ")).isEqualTo(1);
        assertThat(resultado.salida()).contains("Aviso externo enviado.").doesNotContain("avisos:", prefijo);
    }

    @ParameterizedTest(name = "{0}")
    @Execution(ExecutionMode.CONCURRENT)
    @CsvSource({
        "aviso caído,     http://avisos:5999/secreto-del-aviso,  no se pudo enviar el aviso externo",
        "redirección,     http://avisos:8081/redirige/secreto-del-aviso, HTTP 301",
        "aviso no válido, ftp://avisos/secreto-del-aviso,        no es una URL https válida",
        "inyección,       'http://avisos:8081/secreto-del-aviso\"\nurl = \"http://avisos:8081/inyectada', no es una URL https válida",
    })
    void unAvisoQueFallaNoEstropeaLaCopia(String caso, String url, String mensaje) {
        variables.put("COPIAS_AVISO_URL", url);

        Resultado resultado = entorno.copiar(variables);

        assertThat(resultado.codigo()).as(resultado.salida()).isZero();
        assertThat(resultado.salida()).contains(mensaje, "La copia es válida.").doesNotContain("secreto-del-aviso");
        assertThat(entorno.objetos(prefijo)).containsExactly(resultado.nombreCopia());
        assertThat(entorno.avisosRecibidos("inyectada")).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @Execution(ExecutionMode.CONCURRENT)
    @CsvSource({
        "base inaccesible,            PGPORT,               5999,          no se pudo conectar con la base",
        "contraseña incorrecta,       PGPASSWORD,           otra-clave-55, no se pudo conectar con la base",
        "base equivocada,             PGDATABASE,           vacia,         ¿es la base correcta?",
        "usuario sin permisos,        PGUSER,               sin_permiso,   pg_dump o el cifrado fallaron",
        "clave pública inválida,      COPIAS_CLAVE_PUBLICA, age1invalida,  age: error:",
        "clave privada por error,     COPIAS_CLAVE_PUBLICA, AGE-SECRET-KEY-1ABC, contiene la clave PRIVADA",
        "falta una variable,          COPIAS_S3_BUCKET,     '',            falta la variable de entorno COPIAS_S3_BUCKET",
        "almacenamiento inaccesible,  COPIAS_S3_ENDPOINT,   http://almacen:5999, no se pudo subir la copia",
        "credenciales incorrectas,    COPIAS_S3_SECRET_ACCESS_KEY, otro-secreto-66, no se pudo subir la copia",
        "sin https,                   COPIAS_PERMITIR_HTTP, true,          debe ser una URL https",
        "sin https en Railway,        RAILWAY_PROJECT_ID,   un-proyecto,   debe ser una URL https",
    })
    void siAlgoFallaTerminaConErrorYNoTocaLoGuardado(String caso, String variable, String valor, String mensaje) {
        variables.put(variable, valor);

        Resultado resultado = entorno.copiar(variables);

        assertThat(resultado.codigo()).as(resultado.salida()).isNotZero();
        assertThat(resultado.salida()).contains("ERROR: ").contains(mensaje);
        assertThat(entorno.objetos(prefijo)).containsExactly(antigua);
        assertThat(entorno.avisosRecibidos(prefijo)).isZero();
        assertThat(resultado.salida()).as("el log no lleva secretos ni datos de conexión")
                .doesNotContain(EntornoCopias.CLAVE_PRUEBA, "secreto-prueba", "acceso-prueba", "otra-clave-55",
                        "otro-secreto-66", "AGE-SECRET-KEY-1ABC", "barberia_copias", "sin_permiso", "almacen:", "avisos:");
    }

    /** Un rclone falso falla en una orden concreta; el resto lo hace el verdadero. */
    @ParameterizedTest(name = "{0}")
    @Execution(ExecutionMode.CONCURRENT)
    @CsvSource(quoteCharacter = '`', value = {
        "falla la verificación,             *'--format s'*) exit 1,                      no se pudo verificar,              true",
        "tamaño erróneo,                    *'--format s'*) echo 1,                      y se retiró,                       false",
        "tamaño erróneo y bucket bloqueado, *'--format s'*) echo 1 ;; deletefile*) exit 1, SIGUE en el almacenamiento,     true",
        "falla el listado de antiguas,      'lsf --files-only copias:'*) exit 1,         no se pudieron listar las antiguas, true",
        "falla el borrado de antiguas,      deletefile*) exit 1,                         no se pudo borrar la antigua,      true",
    })
    void siFallaAlgoDespuesDeSubirTerminaConErrorYNoBorraLasAnteriores(
            String caso, String orden, String mensaje, boolean quedaLaNueva) {
        String rcloneFalso = """
                #!/bin/sh
                case "$*" in %s ;; *) exec /usr/bin/rclone "$@" ;; esac
                """.formatted(orden);

        Resultado resultado = entorno.copiarConRclone(variables, rcloneFalso);

        assertThat(resultado.codigo()).as(resultado.salida()).isNotZero();
        assertThat(resultado.salida()).contains(mensaje);
        assertThat(entorno.objetos(prefijo)).contains(antigua).hasSize(quedaLaNueva ? 2 : 1);
        assertThat(entorno.avisosRecibidos(prefijo)).isZero();
    }
}
