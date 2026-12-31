package com.barberia.barberos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** F2-01: servicios del admin y listado público, con permisos y auditoría. Nombres únicos por prueba. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ServiciosTest {

    private static final String CONTRASENA = "Secreta123";
    private static final String ADMIN = "/api/admin/servicios";
    private static final String PUBLICO = "/api/publico/servicios";
    private static final String YAPE = "987654321";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    PlatformTransactionManager transacciones;

    private Usuario admin;
    private String nombre;

    @BeforeEach
    void preparar() throws Exception {
        admin = usuarioConRol("ADMIN");
        nombre = "Corte " + UUID.randomUUID();
    }

    // --- crear y editar ---

    @Test
    void adminCreaUnServicioConSusBarberosYSeOfreceAlReservar() throws Exception {
        UUID zoe = barbero("Zoe", true, YAPE);
        UUID ana = barbero("Ana", true, YAPE);
        String creado = con(post(ADMIN), cuerpo(nombre, "\"  Con tijera \"", "30", "25.5", zoe, ana))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombre").value(nombre))
                .andExpect(jsonPath("$.descripcion").value("Con tijera"))
                .andExpect(jsonPath("$.duracionMin").value(30))
                .andExpect(jsonPath("$.precio").value(25.5))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.seOfrece").value(true))
                .andExpect(jsonPath("$.motivoNoSeOfrece").value(nullValue()))
                .andExpect(jsonPath("$.barberos.length()").value(2))
                .andExpect(jsonPath("$.barberos[0].nombre").value("Ana"))
                .andExpect(jsonPath("$.barberos[0].activo").value(true))
                .andExpect(jsonPath("$.barberos[1].id").value(zoe.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(creado).doesNotContainIgnoringCase("yape").doesNotContain(YAPE);
        String id = JsonPath.read(creado, "$.id");

        assertThat(con(get(ADMIN + "/" + id)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .isEqualTo(creado);
        con(get(ADMIN)).andExpect(status().isOk()).andExpect(jsonPath("$[*].id").value(hasItem(id)));

        // Con dos barberos, cada servicio sale una sola vez
        assertThat(idsPublicos()).containsOnlyOnce(id);
        List<String> delAdmin = JsonPath.read(con(get(ADMIN)).andReturn().getResponse().getContentAsString(), "$[*].id");
        assertThat(delAdmin).containsOnlyOnce(id);

        Map<String, Object> publico = publicos().stream().filter(s -> s.get("id").equals(id)).findFirst().orElseThrow();
        assertThat(publico.keySet()).containsExactlyInAnyOrder("id", "nombre", "descripcion", "duracionMin", "precio");
    }

    @Test
    void editarReemplazaLosDatosYLosBarberosYSeAuditaConValorAnteriorYNuevo() throws Exception {
        UUID ana = barbero("Ana", true, YAPE);
        UUID beto = barbero("Beto", true, YAPE);
        UUID caro = barbero("Caro", true, YAPE);
        String id = crear(nombre, ana, beto);

        String otro = nombre + " nuevo";
        String editado = cuerpo(otro, "\"\"", "45", "30", beto, caro);
        con(put(ADMIN + "/" + id), editado)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value(otro))
                .andExpect(jsonPath("$.descripcion").value(nullValue()))
                .andExpect(jsonPath("$.barberos.length()").value(2));
        con(get(ADMIN + "/" + id))
                .andExpect(jsonPath("$.duracionMin").value(45))
                .andExpect(jsonPath("$.precio").value(30.0))
                .andExpect(jsonPath("$.barberos[0].id").value(beto.toString()))
                .andExpect(jsonPath("$.barberos[1].id").value(caro.toString()));
        // Guardar lo mismo no deja registro
        con(put(ADMIN + "/" + id), editado).andExpect(status().isOk());

        List<Map<String, Object>> filas = auditoria();
        assertThat(filas).hasSize(2);
        assertThat(filas).allSatisfy(f -> {
            assertThat(f.get("entidad")).isEqualTo("SERVICIO");
            assertThat(f.get("entidad_id")).isEqualTo(id);
            assertThat(f.get("actor")).isEqualTo("Administrador");
        });
        assertThat(filas.get(0).get("accion")).isEqualTo("CREAR");
        assertThat(filas.get(0).get("valor_anterior")).isNull();
        assertThat(filas.get(1).get("accion")).isEqualTo("ACTUALIZAR");
        String anterior = filas.get(1).get("valor_anterior").toString();
        String nuevo = filas.get(1).get("valor_nuevo").toString();
        assertThat((Integer) JsonPath.read(anterior, "$.duracionMin")).isEqualTo(30);
        assertThat((Double) JsonPath.read(anterior, "$.precio")).isEqualTo(25.0);
        assertThat((List<String>) JsonPath.read(anterior, "$.barberos[*].barbero")).containsExactly("Ana", "Beto");
        assertThat((Integer) JsonPath.read(nuevo, "$.duracionMin")).isEqualTo(45);
        assertThat((Double) JsonPath.read(nuevo, "$.precio")).isEqualTo(30.0);
        assertThat((List<String>) JsonPath.read(nuevo, "$.barberos[*].barberoId"))
                .containsExactly(beto.toString(), caro.toString());
        assertThat(anterior + nuevo).doesNotContain(YAPE);
    }

    @Test
    void cambiarSoloLosBarberosTambienSeAudita() throws Exception {
        UUID ana = barbero("Ana", true, YAPE);
        String id = crear(nombre, ana);
        con(put(ADMIN + "/" + id), cuerpo(nombre, "null", "30", "25")).andExpect(status().isOk());
        assertThat(auditoria()).hasSize(2);
        assertThat((List<?>) JsonPath.read(auditoria().get(1).get("valor_nuevo").toString(), "$.barberos")).isEmpty();
    }

    @Test
    void cambiarPrecioYDuracionNoTocaLasCitasYaCreadas() throws Exception {
        UUID ana = barbero("Ana", true, YAPE);
        String id = crear(nombre, ana);
        UUID cliente = UUID.randomUUID();
        UUID cita = UUID.randomUUID();
        jdbc.update("INSERT INTO cliente (id, email, nombre, telefono) VALUES (?, ?, 'Cliente', '999999999')", cliente,
                cliente + "@barberia.test");
        jdbc.update("""
                INSERT INTO cita (id, codigo, sede_id, cliente_id, barbero_id, servicio_id, inicio, fin, ocupa_hasta,
                                  precio, estado, origen, modo_adelanto)
                SELECT ?, '920101', id, ?, ?, ?::uuid, '2027-03-01T15:00:00Z', '2027-03-01T15:30:00Z',
                       '2027-03-01T15:40:00Z', 25, 'CONFIRMADA', 'INVITADO', 'EN_LINEA' FROM sede""",
                cita, cliente, ana, id);
        try {
            Map<String, Object> antes = jdbc.queryForMap("SELECT * FROM cita WHERE id = ?", cita);

            con(put(ADMIN + "/" + id), cuerpo(nombre, "null", "60", "40", ana)).andExpect(status().isOk());

            assertThat(jdbc.queryForMap("SELECT * FROM cita WHERE id = ?", cita)).isEqualTo(antes);
            assertThat(jdbc.queryForMap("SELECT duracion_min, precio::text FROM servicio WHERE id = ?::uuid", id).values()
                    .stream().map(String::valueOf)).containsExactly("60", "40.00");
        } finally {
            jdbc.update("DELETE FROM cita WHERE id = ?", cita);
        }
    }

    // --- activar y desactivar ---

    @Test
    void unServicioInactivoNoApareceAlReservarYSePuedeReactivar() throws Exception {
        String id = crear(nombre, barbero("Ana", true, YAPE));
        assertThat(idsPublicos()).contains(id);

        con(post(ADMIN + "/" + id + "/desactivar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(false))
                .andExpect(jsonPath("$.seOfrece").value(false))
                .andExpect(jsonPath("$.motivoNoSeOfrece").value("INACTIVO"))
                .andExpect(jsonPath("$.barberos.length()").value(1));
        assertThat(idsPublicos()).doesNotContain(id);
        con(get(ADMIN)).andExpect(jsonPath("$[*].id").value(hasItem(id)));
        // Repetirlo no falla ni se audita. Editarlo no lo reactiva.
        con(post(ADMIN + "/" + id + "/desactivar")).andExpect(status().isOk());
        assertThat(auditoria()).hasSize(2);
        con(put(ADMIN + "/" + id), cuerpo(nombre, "null", "35", "25")).andExpect(jsonPath("$.activo").value(false));

        con(put(ADMIN + "/" + id), cuerpo(nombre, "null", "30", "25", barbero("Beto", true, YAPE)))
                .andExpect(status().isOk());
        con(post(ADMIN + "/" + id + "/activar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seOfrece").value(true));
        assertThat(idsPublicos()).contains(id);
        String ultimo = auditoria().getLast().get("valor_nuevo").toString();
        assertThat((Boolean) JsonPath.read(ultimo, "$.activo")).isTrue();
    }

    @Test
    void losServiciosNoSeBorran() throws Exception {
        String id = crear(nombre);
        con(delete(ADMIN + "/" + id)).andExpect(status().isMethodNotAllowed());
        con(get(ADMIN + "/" + id)).andExpect(status().isOk());
    }

    // --- se ofrece o no ---

    @Test
    void unServicioActivoSinBarberoQuePuedaRecibirReservasSeGuardaPeroNoSeOfrece() throws Exception {
        String sinBarberos = crear(nombre);
        exigirNoSeOfrece(sinBarberos, "SIN_BARBEROS");

        UUID ana = barbero("Ana", true, YAPE);
        String soloInactivo = crear(nombre + " 2", ana);
        jdbc.update("UPDATE barbero SET activo = false WHERE id = ?", ana);
        exigirNoSeOfrece(soloInactivo, "SIN_BARBEROS");

        UUID sinYape = barbero("Beto", true, null);
        String soloSinYape = crear(nombre + " 3", sinYape);
        exigirNoSeOfrece(soloSinYape, "SIN_YAPE");

        // El Yape de un barbero inactivo no cuenta; basta un barbero activo con Yape
        con(put(ADMIN + "/" + soloInactivo), cuerpo(nombre + " 2", "null", "30", "25", ana, sinYape))
                .andExpect(jsonPath("$.motivoNoSeOfrece").value("SIN_YAPE"));
        jdbc.update("UPDATE barbero SET yape_numero = ? WHERE id = ?", YAPE, sinYape);
        con(get(ADMIN + "/" + soloInactivo)).andExpect(jsonPath("$.seOfrece").value(true));
        assertThat(idsPublicos()).contains(soloInactivo, soloSinYape).doesNotContain(sinBarberos);
    }

    // --- nombre único ---

    @Test
    void nombreRepetidoDevuelve409SinDistinguirMayusculasNiEspacios() throws Exception {
        String base = "Afeitado Clásico " + UUID.randomUUID();
        String id = crear(base);
        String parecido = "  " + base.toUpperCase().replace(" ", " \u00a0 ") + " ";

        con(post(ADMIN), cuerpo(parecido, "null", "30", "25"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Ya existe un servicio con ese nombre"));
        // La tilde escrita como dos caracteres es el mismo nombre
        con(post(ADMIN), cuerpo(base.replace("á", "a\u0301"), "null", "30", "25")).andExpect(status().isConflict());

        con(post(ADMIN + "/" + id + "/desactivar")).andExpect(status().isOk());
        String inactivo = "Ya existe un servicio con ese nombre, pero está inactivo. Reactívalo o usa otro nombre.";
        con(post(ADMIN), cuerpo(parecido, "null", "30", "25"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(inactivo));
        String otro = crear(nombre);
        con(put(ADMIN + "/" + otro), cuerpo(parecido, "null", "30", "25"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(inactivo));

        // El propio servicio sí puede cambiar mayúsculas; los espacios sobrantes no se guardan
        con(put(ADMIN + "/" + id), cuerpo(parecido, "null", "30", "25"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value(base.toUpperCase()));
    }

    @Test
    void dosAltasSimultaneasConElMismoNombreSoloCreanUna() throws Exception {
        int hilos = 6;
        CountDownLatch salida = new CountDownLatch(1);
        List<Integer> estados = new ArrayList<>();
        try (var ejecutor = Executors.newFixedThreadPool(hilos)) {
            List<Future<Integer>> altas = new ArrayList<>();
            for (int i = 0; i < hilos; i++) {
                altas.add(ejecutor.submit(() -> {
                    salida.await();
                    return con(post(ADMIN), cuerpo(nombre, "null", "30", "25")).andReturn().getResponse().getStatus();
                }));
            }
            salida.countDown();
            for (Future<Integer> alta : altas) {
                estados.add(alta.get());
            }
        }
        assertThat(estados).containsOnlyOnce(201).containsOnly(201, 409);
        assertThat(auditoria()).hasSize(1);
    }

    /** Las dos peticiones esperan a la vez en la base, así que la prueba no depende de la suerte. */
    @Test
    void editarYDesactivarALaVezNoReactivaNiPierdeDatos() throws Exception {
        UUID ana = barbero("Ana", true, YAPE);
        String id = crear(nombre);

        List<MockHttpServletResponse> respuestas = aLaVez(
                () -> jdbc.queryForList("SELECT id FROM servicio WHERE id = ?::uuid FOR UPDATE", id),
                put(ADMIN + "/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(nombre, "\"Nueva\"", "45", "40", ana)),
                post(ADMIN + "/" + id + "/desactivar"));

        assertThat(respuestas).extracting(MockHttpServletResponse::getStatus).containsExactly(200, 200);
        con(get(ADMIN + "/" + id))
                .andExpect(jsonPath("$.activo").value(false))
                .andExpect(jsonPath("$.descripcion").value("Nueva"))
                .andExpect(jsonPath("$.duracionMin").value(45))
                .andExpect(jsonPath("$.precio").value(40.0))
                .andExpect(jsonPath("$.barberos[*].id").value(contains(ana.toString())));
        // El segundo cambio parte de lo que dejó el primero
        List<Map<String, Object>> filas = auditoria();
        assertThat(filas).hasSize(3);
        assertThat(filas.get(2).get("valor_anterior")).isEqualTo(filas.get(1).get("valor_nuevo"));
    }

    @Test
    void dosServiciosQueSeRenombranALaVezAlMismoNombreDanUn200YUn409() throws Exception {
        String uno = crear(nombre + " 1");
        String dos = crear(nombre + " 2");
        String cuerpo = cuerpo(nombre, "null", "30", "25");

        // Un alta sin confirmar con ese nombre: ninguna la ve al comprobarlo y las dos esperan en el índice único
        List<MockHttpServletResponse> respuestas = aLaVez(
                () -> jdbc.update("INSERT INTO servicio (sede_id, nombre, duracion_min, precio) "
                        + "SELECT id, ?, 30, 25 FROM sede", nombre),
                put(ADMIN + "/" + uno).contentType(MediaType.APPLICATION_JSON).content(cuerpo),
                put(ADMIN + "/" + dos).contentType(MediaType.APPLICATION_JSON).content(cuerpo));

        assertThat(respuestas).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(200, 409);
        MockHttpServletResponse perdedora = respuestas.stream().filter(r -> r.getStatus() == 409).findFirst().orElseThrow();
        assertThat((String) JsonPath.read(perdedora.getContentAsString(), "$.detail"))
                .isEqualTo("Ya existe un servicio con ese nombre");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM servicio WHERE nombre = ?", Integer.class, nombre)).isOne();
        assertThat(auditoria()).as("dos altas y un solo cambio").hasSize(3);
    }

    // --- validación ---

    @Test
    void limpiarTextosEnormesEsRapido() {
        String espacios = "a" + " ".repeat(300_000) + "b";
        String marcas = "a" + "\u0301".repeat(150_000) + "\u0323".repeat(150_000);
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            for (String texto : List.of(espacios, marcas)) {
                var req = new ServicioDtos.ServicioRequest(texto, texto, null, null, List.of());
                assertThat(req.descripcion()).isEqualTo(texto);
            }
            assertThat(new ServicioDtos.ServicioRequest(espacios, null, null, null, List.of()).nombre()).isEqualTo("a b");
        });
    }

    @Test
    void losTextosSeGuardanSinEspaciosDeNingunTipoEnLosExtremos() throws Exception {
        String extremos = "\\u00a0\\t \\u3000";
        con(post(ADMIN), cuerpo(extremos + nombre + extremos, "\"" + extremos + "Dos  espacios" + extremos + "\"", "30", "25"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombre").value(nombre))
                .andExpect(jsonPath("$.descripcion").value("Dos  espacios"));
        con(post(ADMIN), cuerpo(nombre + " 2", "\"" + extremos + "\"", "30", "25"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.descripcion").value(nullValue()));
        // 80 letras con la tilde aparte caben: se cuentan ya unidas
        con(post(ADMIN), cuerpo(nombre + "a\u0301".repeat(80 - nombre.length()), "null", "30", "25"))
                .andExpect(status().isCreated());
    }

    @Test
    void datosInvalidosDevuelven400ConCadaCampo() throws Exception {
        exigirError(cuerpo("\u00a0 ", "null", "30", "25"), "nombre", "es obligatorio");
        exigirError(cuerpo("x".repeat(81), "null", "30", "25"), "nombre", "debe tener como máximo 80 caracteres");
        exigirError(cuerpo("Corte\\u0000", "null", "30", "25"), "nombre", "tiene caracteres no permitidos");
        exigirError(cuerpo("Corte\\u200b", "null", "30", "25"), "nombre", "tiene caracteres no permitidos");
        exigirError(cuerpo(nombre, "\"" + "x".repeat(251) + "\"", "30", "25"), "descripcion",
                "debe tener como máximo 250 caracteres");
        exigirError(cuerpo(nombre, "\"a\\u0000\"", "30", "25"), "descripcion", "tiene caracteres no permitidos");
        for (String duracion : List.of("0", "-5", "4", "7", "241", "245", "65541", "30.5", "1e2147483647", "1e-2147483647", "-1e2147483647")) {
            exigirError(cuerpo(nombre, "null", duracion, "25"), "duracionMin",
                    "debe ser de 5 a 240 minutos, de 5 en 5");
        }
        exigirError(cuerpo(nombre, "null", "null", "25"), "duracionMin", "es obligatorio");
        for (String precio : List.of("9.99", "0", "-10")) {
            exigirError(cuerpo(nombre, "null", "30", precio), "precio", "no puede ser menor a S/ 10");
        }
        for (String precio : List.of("10.001", "1000000", "999999.995", "1e2147483647", "10e2147483646")) {
            exigirError(cuerpo(nombre, "null", "30", precio), "precio",
                    "debe tener como máximo 6 dígitos enteros y 2 decimales");
        }
        // Fuera de los dos límites: los dos mensajes, una vez cada uno
        for (String precio : List.of("9.999", "1e-2147483647", "-1e2147483647")) {
            con(post(ADMIN), cuerpo(nombre, "null", "30", precio))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errores[*].campo").value(contains("precio", "precio")))
                    .andExpect(jsonPath("$.errores[*].mensaje").value(contains(
                            "debe tener como máximo 6 dígitos enteros y 2 decimales", "no puede ser menor a S/ 10")));
        }
        exigirError(cuerpo(nombre, "null", "30", "null"), "precio", "es obligatorio");
        con(post(ADMIN), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[*].campo").value(
                        contains("barberoIds", "duracionMin", "nombre", "precio")));
        assertThat(auditoria()).isEmpty();
    }

    @Test
    void losLimitesDePrecioYDuracionSeAceptan() throws Exception {
        con(post(ADMIN), cuerpo(nombre, "\"Dos\\nlíneas\"", "5", "10")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.descripcion").value("Dos\nlíneas"));
        con(post(ADMIN), cuerpo(nombre + " 2", "null", "240", "999999.99")).andExpect(status().isCreated());
    }

    @Test
    void barberosInexistentesRepetidosOInactivosDevuelven400EnSuCampo() throws Exception {
        UUID ana = barbero("Ana", true, YAPE);
        UUID inactivo = barbero("Beto", false, YAPE);
        exigirError(cuerpo(nombre, "null", "30", "25", ana, UUID.randomUUID()), "barberoIds",
                "incluye un barbero que no existe");
        exigirError(cuerpo(nombre, "null", "30", "25", ana, ana), "barberoIds", "no puede repetir un barbero");
        exigirError(cuerpo(nombre, "null", "30", "25", ana, inactivo), "barberoIds",
                "no se puede asignar un barbero inactivo");
        exigirError("{\"nombre\":\"%s\",\"duracionMin\":30,\"precio\":25,\"barberoIds\":[null]}".formatted(nombre),
                "barberoIds[0]", "es obligatorio");
        assertThat(auditoria()).isEmpty();
    }

    @Test
    void unBarberoInactivoYaAsignadoSeConservaPeroSiSeQuitaNoVuelve() throws Exception {
        UUID ana = barbero("Ana", true, YAPE);
        UUID beto = barbero("Beto", true, YAPE);
        String id = crear(nombre, ana, beto);
        jdbc.update("UPDATE barbero SET activo = false WHERE id = ?", beto);

        con(put(ADMIN + "/" + id), cuerpo(nombre, "null", "40", "25", ana, beto))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.barberos[1].id").value(beto.toString()))
                .andExpect(jsonPath("$.barberos[1].activo").value(false));
        con(put(ADMIN + "/" + id), cuerpo(nombre, "null", "40", "25", ana))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.barberos.length()").value(1));
        con(put(ADMIN + "/" + id), cuerpo(nombre, "null", "40", "25", ana, beto)).andExpect(status().isBadRequest());
    }

    @Test
    void unServicioQueNoExisteDevuelve404() throws Exception {
        String ruta = ADMIN + "/" + UUID.randomUUID();
        for (ResultActions respuesta : List.of(con(get(ruta)), con(post(ruta + "/activar")),
                con(post(ruta + "/desactivar")), con(put(ruta), cuerpo(nombre, "null", "30", "25")))) {
            respuesta.andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("El servicio no existe"));
        }
    }

    // --- barberos para elegir ---

    @Test
    void elAdminListaLosBarberosSinDatosDeYape() throws Exception {
        UUID ana = barbero("Ana", true, YAPE);
        UUID beto = barbero("Beto", false, YAPE);
        String cuerpo = con(get("/api/admin/barberos")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> lista = JsonPath.read(cuerpo, "$");
        assertThat(lista).contains(
                Map.of("id", ana.toString(), "nombre", "Ana", "activo", true),
                Map.of("id", beto.toString(), "nombre", "Beto", "activo", false));
        assertThat(cuerpo).doesNotContain(YAPE);
    }

    // --- permisos ---

    @Test
    void soloElAdminGestionaServiciosYVeLosBarberos() throws Exception {
        String id = crear(nombre);
        for (String rol : List.of("CLIENTE", "BARBERO")) {
            String token = usuarioConRol(rol).token();
            for (MockHttpServletRequestBuilder peticion : peticionesDeAdmin(id)) {
                mvc.perform(peticion.header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
            }
        }
        for (MockHttpServletRequestBuilder peticion : peticionesDeAdmin(id)) {
            mvc.perform(peticion).andExpect(status().isUnauthorized());
        }
        assertThat(jdbc.queryForObject("SELECT activo FROM servicio WHERE id = ?::uuid", Boolean.class, id)).isTrue();
    }

    private List<MockHttpServletRequestBuilder> peticionesDeAdmin(String id) {
        String cuerpo = cuerpo("Intruso", "null", "30", "25");
        return List.of(get(ADMIN), get(ADMIN + "/" + id), get("/api/admin/barberos"),
                post(ADMIN).contentType(MediaType.APPLICATION_JSON).content(cuerpo),
                put(ADMIN + "/" + id).contentType(MediaType.APPLICATION_JSON).content(cuerpo),
                post(ADMIN + "/" + id + "/activar"), post(ADMIN + "/" + id + "/desactivar"));
    }

    // --- ayudas ---

    private record Usuario(UUID id, String token) {
    }

    private Usuario usuarioConRol(String rol) throws Exception {
        String email = "servicios-" + UUID.randomUUID() + "@barberia.test";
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

    private ResultActions con(MockHttpServletRequestBuilder peticion) throws Exception {
        return mvc.perform(peticion.header("Authorization", "Bearer " + admin.token()));
    }

    private ResultActions con(MockHttpServletRequestBuilder peticion, String cuerpo) throws Exception {
        return con(peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

/**
 * Envía las dos peticiones mientras otra transacción retiene lo que hace {@code retener}, espera a que las dos
 * estén bloqueadas en la base y entonces la revierte. Devuelve las respuestas en el orden de las peticiones.
 */
private List<MockHttpServletResponse> aLaVez(Runnable retener, MockHttpServletRequestBuilder una,
                                             MockHttpServletRequestBuilder otra) throws Exception {
    try (var ejecutor = Executors.newFixedThreadPool(2)) {
        List<Future<MockHttpServletResponse>> envios = new TransactionTemplate(transacciones).execute(estado -> {
            estado.setRollbackOnly();
            retener.run();
            var enviadas = List.of(ejecutor.submit(() -> con(una).andReturn().getResponse()),
                    ejecutor.submit(() -> con(otra).andReturn().getResponse()));
            esperarBloqueadas(2);
            return enviadas;
        });
        return List.of(envios.get(0).get(), envios.get(1).get());
    }
}

private void esperarBloqueadas(int cuantas) {
    // En otra transacción: pg_stat_activity no se refresca dentro de la misma
    TransactionTemplate aparte = new TransactionTemplate(transacciones);
    aparte.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
    long limite = System.nanoTime() + Duration.ofSeconds(20).toNanos();
    while (aparte.execute(e -> jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity "
            + "WHERE datname = current_database() AND cardinality(pg_blocking_pids(pid)) > 0", Integer.class)) < cuantas) {
        assertThat(System.nanoTime()).as("las peticiones no llegaron a bloquearse").isLessThan(limite);
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}

private UUID barbero(String nombre, boolean activo, String yape) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO barbero (id, sede_id, nombre, activo, yape_numero) SELECT ?, id, ?, ?, ? FROM sede",
                id, nombre, activo, yape);
        return id;
    }

    private String crear(String nombre, UUID... barberos) throws Exception {
        return JsonPath.read(con(post(ADMIN), cuerpo(nombre, "null", "30", "25", barberos))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** {@code descripcion}, {@code duracion} y {@code precio} van tal cual en el JSON. */
    private static String cuerpo(String nombre, String descripcion, String duracion, String precio, UUID... barberos) {
        return "{\"nombre\":\"%s\",\"descripcion\":%s,\"duracionMin\":%s,\"precio\":%s,\"barberoIds\":[%s]}".formatted(
                nombre, descripcion, duracion, precio,
                Arrays.stream(barberos).map(b -> "\"" + b + "\"").collect(Collectors.joining(",")));
    }

    private void exigirError(String cuerpo, String campo, String mensaje) throws Exception {
        String respuesta = con(post(ADMIN), cuerpo).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Revisa los datos enviados. " + campo + ": " + mensaje))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<Map<String, String>>>read(respuesta, "$.errores"))
                .containsExactly(Map.of("campo", campo, "mensaje", mensaje));
    }

    private void exigirNoSeOfrece(String id, String motivo) throws Exception {
        con(get(ADMIN + "/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.seOfrece").value(false))
                .andExpect(jsonPath("$.motivoNoSeOfrece").value(motivo));
        mvc.perform(get(PUBLICO)).andExpect(jsonPath("$[*].id").value(not(hasItem(id))));
    }

    /** Sin sesión. */
    private List<Map<String, Object>> publicos() throws Exception {
        return JsonPath.read(mvc.perform(get(PUBLICO)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$");
    }

    private List<Object> idsPublicos() throws Exception {
        return publicos().stream().map(s -> s.get("id")).toList();
    }

    private List<Map<String, Object>> auditoria() {
        return jdbc.queryForList("""
                SELECT actor, entidad, entidad_id, accion, valor_anterior::text AS valor_anterior,
                       valor_nuevo::text AS valor_nuevo
                FROM auditoria WHERE usuario_id = ? ORDER BY id
                """, admin.id());
    }
}
