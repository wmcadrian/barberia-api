package com.barberia.auditoria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.TestcontainersConfiguration;
import com.barberia.ZonaNegocio;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** F1-07: consulta de la auditoría por el admin (permisos, filtros, paginación y fechas de Lima). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuditoriaConsultaTest {

    private static final String CONTRASENA = "Secreta123";
    private static final String AUDITORIA = "/api/admin/auditoria";
    private static final String CATALOGO = "/api/admin/auditoria/catalogo";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    TransactionTemplate transaccion;

    record Usuario(UUID id, String token) {
    }

    // --- permisos ---

    @Test
    void soloElAdminConsultaLaAuditoria() throws Exception {
        for (String rol : List.of("CLIENTE", "BARBERO")) {
            Usuario otro = usuarioConRol(rol);
            con(get(AUDITORIA), otro).andExpect(status().isForbidden());
            con(get(CATALOGO), otro).andExpect(status().isForbidden());
        }
        mvc.perform(get(AUDITORIA)).andExpect(status().isUnauthorized());
        mvc.perform(get(CATALOGO)).andExpect(status().isUnauthorized());

        Usuario admin = usuarioConRol("ADMIN");
        con(get(AUDITORIA), admin).andExpect(status().isOk());
        con(get(CATALOGO), admin).andExpect(status().isOk());
    }

    // --- contenido ---

    @Test
    void unCambioDeConfiguracionSeVeConUsuarioFechaYValores() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        Instant antes = Instant.now().minusSeconds(5); // margen por el reloj del contenedor
        String sede = jdbc.queryForObject("SELECT id::text FROM sede", String.class);
        try {
            con(put("/api/admin/configuracion/reglas").contentType(MediaType.APPLICATION_JSON).content("""
                    {"intervaloInicioMin":15,"margenMin":10,"anticipacionMin":60,"diasMaxAdelante":30,
                     "adelantoMonto":12.5,"minutosParaPagar":20,"horasParaValidar":2,"horasLimiteCancelar":24,
                     "toleranciaNoAsistioMin":15,"maxCitasActivas":2}
                    """), admin).andExpect(status().isOk());

            String cuerpo = con(get(AUDITORIA).param("usuarioId", admin.id().toString()), admin)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElementos").value(1))
                    .andExpect(jsonPath("$.contenido[0].id").isNumber())
                    .andExpect(jsonPath("$.contenido[0].actor").value("Administrador"))
                    .andExpect(jsonPath("$.contenido[0].usuarioId").value(admin.id().toString()))
                    .andExpect(jsonPath("$.contenido[0].entidad").value("REGLAS_NEGOCIO"))
                    .andExpect(jsonPath("$.contenido[0].etiquetaEntidad").value("Reglas del negocio"))
                    .andExpect(jsonPath("$.contenido[0].entidadId").value(sede))
                    .andExpect(jsonPath("$.contenido[0].accion").value("ACTUALIZAR"))
                    .andExpect(jsonPath("$.contenido[0].etiquetaAccion").value("Modificación"))
                    .andExpect(jsonPath("$.contenido[0].valorAnterior.intervaloInicioMin").value(30))
                    .andExpect(jsonPath("$.contenido[0].valorAnterior.adelantoMonto").value(10.0))
                    .andExpect(jsonPath("$.contenido[0].valorNuevo.intervaloInicioMin").value(15))
                    .andExpect(jsonPath("$.contenido[0].valorNuevo.adelantoMonto").value(12.5))
                    .andReturn().getResponse().getContentAsString();
            Instant fecha = Instant.parse(JsonPath.read(cuerpo, "$.contenido[0].fecha"));
            assertThat(fecha).isBetween(antes, Instant.now().plusSeconds(5));
        } finally {
            jdbc.update("""
                    UPDATE sede SET intervalo_inicio_min = DEFAULT, adelanto_monto = DEFAULT
                    """);
        }
    }

    @Test
    void sinValorAnteriorOSinValorNuevoDevuelveNull() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        String id = unico();
        insertar("PRUEBA", id, "CREAR", null, "{\"nombre\":\"a\"}", Instant.now());
        con(get(AUDITORIA).param("entidadId", id), admin)
                .andExpect(jsonPath("$.contenido[0].valorAnterior").isEmpty())
                .andExpect(jsonPath("$.contenido[0].valorNuevo.nombre").value("a"))
                .andExpect(jsonPath("$.contenido[0].usuarioId").isEmpty())
                .andExpect(jsonPath("$.contenido[0].actor").value("Sistema"))
                // Entidad fuera del catálogo: la etiqueta es el propio código
                .andExpect(jsonPath("$.contenido[0].etiquetaEntidad").value("PRUEBA"));
    }

    // --- filtros ---

    @Test
    void filtraPorEntidadEntidadIdYAccion() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        String entidad = "PRUEBA_" + UUID.randomUUID().toString().substring(0, 8);
        String id1 = unico();
        String id2 = unico();
        Instant ahora = Instant.now();
        insertar(entidad, id1, "CREAR", null, "{}", ahora.minusSeconds(30));
        insertar(entidad, id1, "ACTUALIZAR", "{}", "{}", ahora.minusSeconds(20));
        insertar(entidad, id2, "BORRAR", "{}", null, ahora.minusSeconds(10));

        assertThat(ids(con(get(AUDITORIA).param("entidad", entidad), admin))).hasSize(3);
        assertThat(entidadIds(con(get(AUDITORIA).param("entidad", entidad).param("entidadId", id1), admin)))
                .containsExactly(id1, id1);
        con(get(AUDITORIA).param("entidad", entidad).param("accion", "BORRAR"), admin)
                .andExpect(jsonPath("$.totalElementos").value(1))
                .andExpect(jsonPath("$.contenido[0].entidadId").value(id2))
                .andExpect(jsonPath("$.contenido[0].etiquetaAccion").value("Eliminación"));
        // Parámetros vacíos no filtran
        assertThat(ids(con(get(AUDITORIA).param("entidad", entidad).param("entidadId", "")
                .param("accion", "").param("usuarioId", ""), admin))).hasSize(3);
        // Sin resultados
        con(get(AUDITORIA).param("entidad", entidad).param("usuarioId", UUID.randomUUID().toString()), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contenido.length()").value(0))
                .andExpect(jsonPath("$.totalElementos").value(0))
                .andExpect(jsonPath("$.totalPaginas").value(0));
    }

    @Test
    void filtraPorUsuario() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        Usuario otro = usuarioConRol("ADMIN");
        String id = unico();
        insertarDe(otro.id(), "PRUEBA", id, Instant.now());
        insertar("PRUEBA", id, "ACTUALIZAR", "{}", "{}", Instant.now());

        con(get(AUDITORIA).param("usuarioId", otro.id().toString()), admin)
                .andExpect(jsonPath("$.totalElementos").value(1))
                .andExpect(jsonPath("$.contenido[0].usuarioId").value(otro.id().toString()))
                .andExpect(jsonPath("$.contenido[0].entidadId").value(id));
    }

    @Test
    void elRangoDeFechasSonDiasDeLimaInclusive() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        String id = unico();
        // Un día de Lima (UTC-5) de hace 10 días: va de las 05:00Z de ese día a las 05:00Z del siguiente
        LocalDate dia = LocalDate.now(ZonaNegocio.ZONA).minusDays(10);
        Instant inicio = dia.atStartOfDay(ZonaNegocio.ZONA).toInstant();
        Instant siguiente = dia.plusDays(1).atStartOfDay(ZonaNegocio.ZONA).toInstant();
        assertThat(inicio.toString()).endsWith("T05:00:00Z");
        insertar("PRUEBA", id, "CREAR", null, "{\"n\":1}", inicio.minusSeconds(1));    // día anterior 23:59:59
        insertar("PRUEBA", id, "CREAR", null, "{\"n\":2}", inicio);                    // 00:00
        insertar("PRUEBA", id, "CREAR", null, "{\"n\":3}", siguiente.minusSeconds(1)); // 23:59:59
        insertar("PRUEBA", id, "CREAR", null, "{\"n\":4}", siguiente);                 // día siguiente 00:00

        String d = dia.toString();
        String d1 = dia.plusDays(1).toString();
        con(get(AUDITORIA).param("entidadId", id).param("desde", d).param("hasta", d), admin)
                .andExpect(jsonPath("$.totalElementos").value(2))
                .andExpect(jsonPath("$.contenido[0].valorNuevo.n").value(3))
                .andExpect(jsonPath("$.contenido[0].fecha").value(siguiente.minusSeconds(1).toString()))
                .andExpect(jsonPath("$.contenido[1].valorNuevo.n").value(2));
        con(get(AUDITORIA).param("entidadId", id).param("desde", d), admin)
                .andExpect(jsonPath("$.totalElementos").value(3));
        con(get(AUDITORIA).param("entidadId", id).param("hasta", d), admin)
                .andExpect(jsonPath("$.totalElementos").value(3))
                .andExpect(jsonPath("$.contenido[2].valorNuevo.n").value(1));
        con(get(AUDITORIA).param("entidadId", id).param("desde", d1).param("hasta", d1), admin)
                .andExpect(jsonPath("$.totalElementos").value(1))
                .andExpect(jsonPath("$.contenido[0].valorNuevo.n").value(4));
    }

    // --- paginación ---

    @Test
    void paginaDelMasRecienteAlMasAntiguo() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        String id = unico();
        Instant base = Instant.parse("2026-06-01T15:00:00Z");
        for (int i = 1; i <= 4; i++) {
            insertar("PRUEBA", id, "ACTUALIZAR", "{}", "{\"n\":" + i + "}", base.plusSeconds(i * 60L));
        }
        // Misma fecha que el último: desempata el id (el insertado después va primero)
        insertar("PRUEBA", id, "ACTUALIZAR", "{}", "{\"n\":5}", base.plusSeconds(4 * 60L));

        con(get(AUDITORIA).param("entidadId", id).param("tamano", "2"), admin)
                .andExpect(jsonPath("$.pagina").value(0))
                .andExpect(jsonPath("$.tamano").value(2))
                .andExpect(jsonPath("$.totalElementos").value(5))
                .andExpect(jsonPath("$.totalPaginas").value(3))
                .andExpect(jsonPath("$.contenido.length()").value(2))
                .andExpect(jsonPath("$.contenido[0].valorNuevo.n").value(5))
                .andExpect(jsonPath("$.contenido[1].valorNuevo.n").value(4));
        con(get(AUDITORIA).param("entidadId", id).param("tamano", "2").param("pagina", "2"), admin)
                .andExpect(jsonPath("$.pagina").value(2))
                .andExpect(jsonPath("$.contenido.length()").value(1))
                .andExpect(jsonPath("$.contenido[0].valorNuevo.n").value(1));
        con(get(AUDITORIA).param("entidadId", id).param("tamano", "2").param("pagina", "9"), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contenido.length()").value(0))
                .andExpect(jsonPath("$.totalElementos").value(5));
        con(get(AUDITORIA).param("entidadId", id), admin)
                .andExpect(jsonPath("$.tamano").value(20))
                .andExpect(jsonPath("$.pagina").value(0));
        con(get(AUDITORIA).param("entidadId", id).param("tamano", "100"), admin).andExpect(status().isOk());
    }

    // --- errores ---

    @Test
    void parametrosInvalidosDevuelven400EnEspanol() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        LocalDate hoy = LocalDate.now(ZonaNegocio.ZONA);
        con(get(AUDITORIA).param("desde", hoy.minusDays(1).toString()).param("hasta", hoy.minusDays(2).toString()), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "Revisa los datos enviados. hasta: no puede ser anterior a la fecha desde"))
                .andExpect(jsonPath("$.errores[0].campo").value("hasta"));
        con(get(AUDITORIA).param("tamano", "101"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Revisa los datos enviados. tamano: debe ser menor o igual que 100"));
        con(get(AUDITORIA).param("tamano", "0"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].mensaje").value("debe ser mayor o igual que 1"));
        con(get(AUDITORIA).param("pagina", "-1"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("pagina"))
                .andExpect(jsonPath("$.errores[0].mensaje").value("debe ser mayor o igual que 0"));
        // Páginas enormes: 400, no un desborde del offset (500)
        con(get(AUDITORIA).param("pagina", "10001"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Revisa los datos enviados. pagina: debe ser menor o igual que 10000"));
        con(get(AUDITORIA).param("pagina", "30000000").param("tamano", "100"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("pagina"));
        con(get(AUDITORIA).param("pagina", "10000").param("tamano", "100"), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagina").value(10000));
        con(get(AUDITORIA).param("entidad", "X".repeat(41)), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].mensaje").value("debe tener como máximo 40 caracteres"));
        for (String[] malo : List.of(new String[] {"desde", "10/03/2026"}, new String[] {"hasta", "2026-02-30"},
                new String[] {"usuarioId", "no-es-uuid"}, new String[] {"accion", "INVENTADA"},
                new String[] {"pagina", "uno"})) {
            con(get(AUDITORIA).param(malo[0], malo[1]), admin)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Revisa los datos enviados. " + malo[0] + ": tiene un tipo incorrecto"))
                    .andExpect(jsonPath("$.errores[0].campo").value(malo[0]));
        }
    }

    @Test
    void lasFechasDebenEstarEntreHace13MesesYManana() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        LocalDate hoy = LocalDate.now(ZonaNegocio.ZONA);
        String mensaje = "debe estar entre hace 13 meses y mañana";

        for (String campo : List.of("desde", "hasta")) {
            for (String mala : List.of(hoy.minusMonths(13).minusDays(1).toString(), hoy.plusDays(2).toString(),
                    "+999999999-12-31", "-999999999-01-01", "0001-01-01", "9999-12-31")) {
                con(get(AUDITORIA).param(campo, mala), admin)
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errores[0].campo").value(campo))
                        .andExpect(jsonPath("$.errores[0].mensaje").value(mensaje));
            }
            for (String buena : List.of(hoy.minusMonths(13).toString(), hoy.toString(), hoy.plusDays(1).toString())) {
                con(get(AUDITORIA).param(campo, buena), admin).andExpect(status().isOk());
            }
        }
        con(get(AUDITORIA).param("desde", "0001-01-01").param("hasta", "+999999999-12-31"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "Revisa los datos enviados. desde: " + mensaje + "; hasta: " + mensaje));
    }

    // --- catálogo ---

    @Test
    void elCatalogoTieneEntidadesYAccionesConEtiqueta() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        String cuerpo = con(get(CATALOGO), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retencionMeses").value(12))
                .andExpect(jsonPath("$.entidades[?(@.codigo=='REGLAS_NEGOCIO')].etiqueta").value("Reglas del negocio"))
                .andExpect(jsonPath("$.entidades[?(@.codigo=='HORARIO_APERTURA')].etiqueta").value("Horario de apertura"))
                .andExpect(jsonPath("$.entidades[?(@.codigo=='FERIADO')].etiqueta").value("Feriado"))
                .andExpect(jsonPath("$.acciones[?(@.codigo=='CREAR')].etiqueta").value("Creación"))
                .andExpect(jsonPath("$.acciones[?(@.codigo=='ACTUALIZAR')].etiqueta").value("Modificación"))
                .andExpect(jsonPath("$.acciones[?(@.codigo=='BORRAR')].etiqueta").value("Eliminación"))
                .andReturn().getResponse().getContentAsString();
        // Campos con etiqueta; valores solo en los enumerables
        assertThat(JsonPath.<List<String>>read(cuerpo,
                "$.entidades[?(@.codigo=='REGLAS_NEGOCIO')].campos[?(@.clave=='intervaloInicioMin')].etiqueta"))
                .containsExactly("Intervalo entre inicios (min)");
        assertThat(JsonPath.<List<String>>read(cuerpo,
                "$.entidades[?(@.codigo=='REGLAS_NEGOCIO')].campos[?(@.clave=='adelantoMonto')].etiqueta"))
                .containsExactly("Adelanto (S/)");
        assertThat(JsonPath.<List<Object>>read(cuerpo,
                "$.entidades[?(@.codigo=='REGLAS_NEGOCIO')].campos[?(@.valores)]")).isEmpty();
        assertThat(JsonPath.<List<String>>read(cuerpo,
                "$.entidades[?(@.codigo=='HORARIO_APERTURA')].campos[*].clave"))
                .containsExactly("dias", "diaSemana", "abre", "cierra");
        assertThat(JsonPath.<List<Map<String, String>>>read(cuerpo,
                "$.entidades[?(@.codigo=='HORARIO_APERTURA')].campos[?(@.clave=='diaSemana')].valores"))
                .singleElement()
                .satisfies(valores -> assertThat(valores.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()))
                        .containsExactly("1=Lunes", "2=Martes", "3=Miércoles", "4=Jueves", "5=Viernes",
                                "6=Sábado", "7=Domingo"));
        assertThat(JsonPath.<List<String>>read(cuerpo, "$.entidades[?(@.codigo=='FERIADO')].campos[*].etiqueta"))
                .containsExactly("Fecha", "Descripción");
        List<String> acciones = JsonPath.read(cuerpo, "$.acciones[*].codigo");
        assertThat(acciones).containsExactlyElementsOf(
                Arrays.stream(AccionAuditoria.values()).map(Enum::name).toList());
    }

    // --- ayudas ---

    /** Con la fecha elegida (la base la fija al insertar; ver {@link RegistrosConFecha}). */
    private void insertar(String entidad, String entidadId, String accion, String anterior, String nuevo, Instant fecha) {
        new RegistrosConFecha(jdbc, transaccion)
                .insertar(null, "Sistema", entidad, entidadId, accion, anterior, nuevo, fecha);
    }

    private void insertarDe(UUID usuarioId, String entidad, String entidadId, Instant fecha) {
        new RegistrosConFecha(jdbc, transaccion)
                .insertar(usuarioId, "Administrador", entidad, entidadId, "CREAR", null, "{}", fecha);
    }

    private static String unico() {
        return UUID.randomUUID().toString();
    }

    private static List<Integer> ids(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.contenido[*].id");
    }

    private static List<String> entidadIds(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.contenido[*].entidadId");
    }

    private Usuario usuarioConRol(String rol) throws Exception {
        String email = "auditoria-" + UUID.randomUUID() + "@barberia.test";
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO usuario (id, email, hash_contrasena, verificado) VALUES (?, ?, ?, true)",
                id, email, encoder.encode(CONTRASENA));
        jdbc.update("INSERT INTO usuario_rol (usuario_id, rol) VALUES (?, ?)", id, rol);
        String body = mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"contrasena\":\"%s\"}".formatted(email, CONTRASENA)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return new Usuario(id, JsonPath.read(body, "$.token"));
    }

    private ResultActions con(MockHttpServletRequestBuilder peticion, Usuario usuario) throws Exception {
        return mvc.perform(peticion.header("Authorization", "Bearer " + usuario.token()));
    }
}
