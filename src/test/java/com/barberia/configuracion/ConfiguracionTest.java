package com.barberia.configuracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barberia.TestcontainersConfiguration;
import com.barberia.auditoria.AuditoriaService;
import com.barberia.seguridad.CuentaService;
import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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

/** F1-06: horario, feriados y reglas del negocio, con permisos y auditoría. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ConfiguracionTest {

    private static final String CONTRASENA = "Secreta123";
    private static final String REGLAS = "/api/admin/configuracion/reglas";
    private static final String HORARIO = "/api/admin/configuracion/horario";
    private static final String FERIADOS = "/api/admin/configuracion/feriados";
    private static final String PUBLICO = "/api/publico/configuracion";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder encoder;

    /**
     * Las pruebas comparten la sede única (la crea V6) y el contexto de Spring con otras clases.
     * Las reglas, el horario semanal y los feriados son de esa sede única: no se pueden aislar con
     * datos únicos por prueba, así que al terminar cada una se dejan como los deja la migración
     * (reglas por defecto, sin horario de apertura y sin feriados; la semilla dev no se carga en pruebas).
     * Así ninguna prueba ni otra clase ve un horario o un feriado de otra.
     */
    @AfterEach
    void restaurar() {
        jdbc.update("DELETE FROM feriado");
        jdbc.update("""
                UPDATE sede SET intervalo_inicio_min = DEFAULT, margen_min = DEFAULT, anticipacion_min = DEFAULT,
                    dias_max_adelante = DEFAULT, adelanto_monto = DEFAULT, minutos_para_pagar = DEFAULT,
                    horas_para_validar = DEFAULT, horas_limite_cancelar = DEFAULT,
                    tolerancia_no_asistio_min = DEFAULT, max_citas_activas = DEFAULT
                """);
        jdbc.update("DELETE FROM horario_apertura");
    }

    // --- reglas ---

    @Test
    void reglasPorDefectoSonLasDeLaHistoriaYLaZonaEsLima() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(get(REGLAS), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zonaHoraria").value("America/Lima"))
                .andExpect(jsonPath("$.intervaloInicioMin").value(30))
                .andExpect(jsonPath("$.margenMin").value(10))
                .andExpect(jsonPath("$.anticipacionMin").value(60))
                .andExpect(jsonPath("$.diasMaxAdelante").value(30))
                .andExpect(jsonPath("$.adelantoMonto").value(10.0))
                .andExpect(jsonPath("$.minutosParaPagar").value(20))
                .andExpect(jsonPath("$.horasParaValidar").value(2))
                .andExpect(jsonPath("$.horasLimiteCancelar").value(24))
                .andExpect(jsonPath("$.toleranciaNoAsistioMin").value(15))
                .andExpect(jsonPath("$.maxCitasActivas").value(2));
    }

    @Test
    void adminCambiaLasReglasYQuedaEnLaAuditoriaConValorAnteriorYNuevo() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(put(REGLAS).contentType(MediaType.APPLICATION_JSON)
                        .content(reglas(15, 5, 120, 60, "15.5", 30, 3, 12, 10, 3)), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intervaloInicioMin").value(15))
                .andExpect(jsonPath("$.adelantoMonto").value(15.5))
                .andExpect(jsonPath("$.horasLimiteCancelar").value(12))
                .andExpect(jsonPath("$.zonaHoraria").value("America/Lima"));

        con(get(REGLAS), admin)
                .andExpect(jsonPath("$.margenMin").value(5))
                .andExpect(jsonPath("$.anticipacionMin").value(120))
                .andExpect(jsonPath("$.diasMaxAdelante").value(60))
                .andExpect(jsonPath("$.minutosParaPagar").value(30))
                .andExpect(jsonPath("$.horasParaValidar").value(3))
                .andExpect(jsonPath("$.toleranciaNoAsistioMin").value(10))
                .andExpect(jsonPath("$.maxCitasActivas").value(3));

        List<Map<String, Object>> filas = auditoriaDe(admin.id());
        assertThat(filas).hasSize(1);
        Map<String, Object> fila = filas.getFirst();
        assertThat(fila.get("entidad")).isEqualTo("REGLAS_NEGOCIO");
        assertThat(fila.get("accion")).isEqualTo("ACTUALIZAR");
        // Sin ficha de cliente: la etiqueta del rol, nunca el correo
        assertThat(fila.get("actor")).isEqualTo("Administrador");
        assertThat(fila.get("entidad_id")).isEqualTo(jdbc.queryForObject("SELECT id::text FROM sede", String.class));
        String anterior = fila.get("valor_anterior").toString();
        String nuevo = fila.get("valor_nuevo").toString();
        assertThat((Integer) JsonPath.read(anterior, "$.intervaloInicioMin")).isEqualTo(30);
        assertThat(JsonPath.read(anterior, "$.adelantoMonto").toString()).isEqualTo("10.0");
        assertThat((Integer) JsonPath.read(anterior, "$.horasLimiteCancelar")).isEqualTo(24);
        assertThat((Integer) JsonPath.read(nuevo, "$.intervaloInicioMin")).isEqualTo(15);
        assertThat(JsonPath.read(nuevo, "$.adelantoMonto").toString()).isEqualTo("15.5");
        assertThat((Integer) JsonPath.read(nuevo, "$.horasLimiteCancelar")).isEqualTo(12);
    }

    @Test
    void guardarLasMismasReglasNoDejaRegistroDeAuditoria() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(put(REGLAS).contentType(MediaType.APPLICATION_JSON)
                        .content(reglas(30, 10, 60, 30, "10", 20, 2, 24, 15, 2)), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.adelantoMonto").value(10.0));
        assertThat(auditoriaDe(admin.id())).isEmpty();
    }

    @Test
    void reglasFueraDeLimitesDevuelven400ConCadaCampo() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        String cuerpo = con(put(REGLAS).contentType(MediaType.APPLICATION_JSON)
                        .content(reglas(25, -1, 1441, 0, "10.555", 4, 0, 169, 61, 0)), admin)
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertThat(mensajeDe(cuerpo, "intervaloInicioMin")).isEqualTo("debe ser 5, 10, 15, 20, 30, 60 o 120");
        assertThat(mensajeDe(cuerpo, "margenMin")).isEqualTo("debe ser mayor o igual que 0");
        assertThat(mensajeDe(cuerpo, "anticipacionMin")).isEqualTo("debe ser menor o igual que 1440");
        assertThat(mensajeDe(cuerpo, "diasMaxAdelante")).isEqualTo("debe ser mayor o igual que 1");
        assertThat(mensajeDe(cuerpo, "adelantoMonto")).isEqualTo("debe tener como máximo 3 dígitos enteros y 2 decimales");
        assertThat(mensajeDe(cuerpo, "minutosParaPagar")).isEqualTo("debe ser mayor o igual que 5");
        assertThat(mensajeDe(cuerpo, "horasParaValidar")).isEqualTo("debe ser mayor o igual que 1");
        assertThat(mensajeDe(cuerpo, "horasLimiteCancelar")).isEqualTo("debe ser menor o igual que 168");
        assertThat(mensajeDe(cuerpo, "toleranciaNoAsistioMin")).isEqualTo("debe ser menor o igual que 60");
        assertThat(mensajeDe(cuerpo, "maxCitasActivas")).isEqualTo("debe ser mayor o igual que 1");

        con(put(REGLAS).contentType(MediaType.APPLICATION_JSON).content("{\"intervaloInicioMin\":30}"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[?(@.campo=='adelantoMonto')].mensaje").value("es obligatorio"));
        con(put(REGLAS).contentType(MediaType.APPLICATION_JSON)
                        .content(reglas(30, 10, 60, 30, "500.01", 20, 2, 24, 15, 2)), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].mensaje").value("debe ser menor o igual que 500.00"));
        assertThat(auditoriaDe(admin.id())).isEmpty();
    }

    @Test
    void laZonaHorariaNoSeEditaAunqueVengaEnElCuerpo() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        String cuerpo = reglas(30, 10, 60, 30, "10", 20, 2, 24, 15, 2)
                .replaceFirst("\\{", "{\"zonaHoraria\":\"Europe/Madrid\",");
        con(put(REGLAS).contentType(MediaType.APPLICATION_JSON).content(cuerpo), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zonaHoraria").value("America/Lima"));
    }

    // --- horario ---

    @Test
    void adminReemplazaElHorarioSemanalYCadaCambioSeAudita() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("""
                {"dias":[{"diaSemana":6,"abre":"09:00","cierra":"16:00"},
                         {"diaSemana":1,"abre":"09:00","cierra":"20:00"},
                         {"diaSemana":2,"abre":"10:30","cierra":"19:00"}]}
                """), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dias.length()").value(3))
                .andExpect(jsonPath("$.dias[0].diaSemana").value(1))
                .andExpect(jsonPath("$.dias[1].abre").value("10:30"))
                .andExpect(jsonPath("$.dias[2].diaSemana").value(6))
                .andExpect(jsonPath("$.dias[2].cierra").value("16:00"));

        // Cambia el lunes, cierra el martes y abre el domingo
        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("""
                {"dias":[{"diaSemana":1,"abre":"08:00","cierra":"20:00"},
                         {"diaSemana":6,"abre":"09:00","cierra":"16:00"},
                         {"diaSemana":7,"abre":"10:00","cierra":"14:00"}]}
                """), admin)
                .andExpect(status().isOk());

        con(get(HORARIO), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dias.length()").value(3))
                .andExpect(jsonPath("$.dias[0].abre").value("08:00"))
                .andExpect(jsonPath("$.dias[*].diaSemana").value(not(hasItem(2))))
                .andExpect(jsonPath("$.dias[2].diaSemana").value(7));
        // La hora se guarda tal cual (hora local), sin desplazarla por la zona de la JVM
        assertThat(jdbc.queryForObject("SELECT abre::text || '-' || cierra::text FROM horario_apertura WHERE dia_semana = 1",
                String.class)).isEqualTo("08:00:00-20:00:00");

        List<Map<String, Object>> filas = auditoriaDe(admin.id());
        assertThat(filas).hasSize(2);
        assertThat(filas).allSatisfy(f -> {
            assertThat(f.get("entidad")).isEqualTo("HORARIO_APERTURA");
            assertThat(f.get("accion")).isEqualTo("ACTUALIZAR");
        });
        assertThat((List<?>) JsonPath.read(filas.get(0).get("valor_anterior").toString(), "$.dias")).isEmpty();
        String anterior = filas.get(1).get("valor_anterior").toString();
        String nuevo = filas.get(1).get("valor_nuevo").toString();
        assertThat((List<Integer>) JsonPath.read(anterior, "$.dias[*].diaSemana")).containsExactly(1, 2, 6);
        assertThat((String) JsonPath.read(anterior, "$.dias[0].abre")).isEqualTo("09:00");
        assertThat((List<Integer>) JsonPath.read(nuevo, "$.dias[*].diaSemana")).containsExactly(1, 6, 7);
        assertThat((String) JsonPath.read(nuevo, "$.dias[0].abre")).isEqualTo("08:00");

        // Sin cambios: no se audita
        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("""
                {"dias":[{"diaSemana":7,"abre":"10:00","cierra":"14:00"},
                         {"diaSemana":1,"abre":"08:00","cierra":"20:00"},
                         {"diaSemana":6,"abre":"09:00","cierra":"16:00"}]}
                """), admin)
                .andExpect(status().isOk());
        assertThat(auditoriaDe(admin.id())).hasSize(2);
    }

    @Test
    void horarioVacioCierraTodaLaSemana() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dias\":[{\"diaSemana\":3,\"abre\":\"09:00\",\"cierra\":\"18:00\"}]}"), admin)
                .andExpect(status().isOk());
        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("{\"dias\":[]}"), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dias.length()").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM horario_apertura", Integer.class)).isZero();
    }

    @Test
    void horarioInvalidoDevuelve400ConElCampo() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        String cuerpo = con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("""
                {"dias":[{"diaSemana":1,"abre":"18:00","cierra":"09:00"},
                         {"diaSemana":8,"abre":"9:00","cierra":"24:00"},
                         {"diaSemana":3,"abre":"10:00","cierra":"10:00"}]}
                """), admin)
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(mensajeDe(cuerpo, "dias[0].cierra")).isEqualTo("debe ser posterior a la hora de apertura");
        assertThat(mensajeDe(cuerpo, "dias[1].diaSemana")).isEqualTo("debe ser menor o igual que 7");
        assertThat(mensajeDe(cuerpo, "dias[1].abre")).isEqualTo("debe tener el formato HH:mm (00:00 a 23:59)");
        assertThat(mensajeDe(cuerpo, "dias[1].cierra")).isEqualTo("debe tener el formato HH:mm (00:00 a 23:59)");
        assertThat(mensajeDe(cuerpo, "dias[2].cierra")).isEqualTo("debe ser posterior a la hora de apertura");

        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("""
                {"dias":[{"diaSemana":2,"abre":"09:00","cierra":"12:00"},
                         {"diaSemana":2,"abre":"15:00","cierra":"20:00"}]}
                """), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("dias"))
                .andExpect(jsonPath("$.errores[0].mensaje").value("no puede repetir un día de la semana"));

        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("{}"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("dias"));
        assertThat(auditoriaDe(admin.id())).isEmpty();
    }

    // --- feriados ---

    @Test
    void adminCreaYBorraUnFeriadoYAmbosCambiosSeAuditan() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        LocalDate fecha = hoy().plusDays(100);
        String creado = con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON)
                        .content(feriado(fecha, "  Aniversario de la barbería ")), admin)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.fecha").value(fecha.toString()))
                .andExpect(jsonPath("$.descripcion").value("Aniversario de la barbería"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(creado, "$.id");

        con(get(FERIADOS), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].fecha").value(hasItem(fecha.toString())));

        con(delete(FERIADOS + "/" + id), admin).andExpect(status().isNoContent());
        con(get(FERIADOS), admin).andExpect(jsonPath("$[*].id").value(not(hasItem(id))));
        con(delete(FERIADOS + "/" + id), admin)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("El feriado no existe"));

        List<Map<String, Object>> filas = auditoriaDe(admin.id());
        assertThat(filas).hasSize(2);
        assertThat(filas).allSatisfy(f -> {
            assertThat(f.get("entidad")).isEqualTo("FERIADO");
            assertThat(f.get("entidad_id")).isEqualTo(id);
        });
        assertThat(filas.get(0).get("accion")).isEqualTo("CREAR");
        assertThat(filas.get(0).get("valor_anterior")).isNull();
        assertThat((String) JsonPath.read(filas.get(0).get("valor_nuevo").toString(), "$.fecha")).isEqualTo(fecha.toString());
        assertThat(filas.get(1).get("accion")).isEqualTo("BORRAR");
        assertThat((String) JsonPath.read(filas.get(1).get("valor_anterior").toString(), "$.descripcion"))
                .isEqualTo("Aniversario de la barbería");
        assertThat(filas.get(1).get("valor_nuevo")).isNull();
    }

    @Test
    void feriadoRepetidoDevuelve409() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        LocalDate fecha = hoy().plusDays(101);
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(fecha, "Uno")), admin)
                .andExpect(status().isCreated());
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(fecha, "Otro")), admin)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Ya hay un feriado registrado para esa fecha"));
        assertThat(auditoriaDe(admin.id())).hasSize(1);
    }

    @Test
    void feriadoDeHoySePermitePeroNoEnElPasadoNiAMasDeDosAnios() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(hoy(), "Hoy")), admin)
                .andExpect(status().isCreated());
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(hoy().minusDays(1), "Ayer")), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("La fecha del feriado no puede estar en el pasado"));
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON)
                        .content(feriado(hoy().plusYears(2).plusDays(1), "Lejos")), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("La fecha del feriado no puede ser de más de 2 años en el futuro"));
    }

    @Test
    void feriadoSinDescripcionOSinFechaDevuelve400() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(hoy().plusDays(102), "   ")), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("descripcion"))
                .andExpect(jsonPath("$.errores[0].mensaje").value("es obligatorio"));
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON)
                        .content(feriado(hoy().plusDays(102), "x".repeat(121))), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].mensaje").value("debe tener como máximo 120 caracteres"));
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content("{\"descripcion\":\"Sin fecha\"}"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores[0].campo").value("fecha"));
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fecha\":\"31/12/2027\",\"descripcion\":\"Mal formato\"}"), admin)
                .andExpect(status().isBadRequest());
    }

    @Test
    void unFeriadoQueYaPasoNoSeBorraPeroSeListaConDesde() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        UUID id = UUID.randomUUID();
        LocalDate pasado = hoy().minusDays(103);
        jdbc.update("INSERT INTO feriado (id, sede_id, fecha, descripcion) SELECT ?, id, ?, 'Pasado' FROM sede", id, pasado);

        con(get(FERIADOS), admin).andExpect(jsonPath("$[*].id").value(not(hasItem(id.toString()))));
        con(get(FERIADOS).param("desde", pasado.toString()), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id.toString()));
        con(delete(FERIADOS + "/" + id), admin)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("No se puede borrar un feriado que ya pasó"));
        assertThat(auditoriaDe(admin.id())).isEmpty();
    }

    // --- permisos ---

    @Test
    void soloElAdminEntraALaConfiguracion() throws Exception {
        for (String rol : List.of("CLIENTE", "BARBERO")) {
            Usuario otro = usuarioConRol(rol);
            con(get(REGLAS), otro).andExpect(status().isForbidden());
            con(put(REGLAS).contentType(MediaType.APPLICATION_JSON)
                    .content(reglas(15, 5, 120, 60, "15.5", 30, 3, 12, 10, 3)), otro).andExpect(status().isForbidden());
            con(get(HORARIO), otro).andExpect(status().isForbidden());
            con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("{\"dias\":[]}"), otro)
                    .andExpect(status().isForbidden());
            con(get(FERIADOS), otro).andExpect(status().isForbidden());
            con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON)
                    .content(feriado(hoy().plusDays(104), "No")), otro).andExpect(status().isForbidden());
            con(delete(FERIADOS + "/" + UUID.randomUUID()), otro).andExpect(status().isForbidden());
            assertThat(auditoriaDe(otro.id())).isEmpty();
        }
        mvc.perform(get(REGLAS)).andExpect(status().isUnauthorized());
        mvc.perform(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("{\"dias\":[]}"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feriado WHERE fecha = ?", Integer.class, hoy().plusDays(104)))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT intervalo_inicio_min FROM sede", Integer.class)).isEqualTo(30);
    }

    // --- público ---

    @Test
    void laConfiguracionPublicaSeLeeSinSesionYSoloTraeFeriadosDelRangoReservable() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dias\":[{\"diaSemana\":5,\"abre\":\"09:00\",\"cierra\":\"20:00\"}]}"), admin)
                .andExpect(status().isOk());
        LocalDate cerca = hoy().plusDays(5);
        LocalDate lejos = hoy().plusDays(31);   // fuera de los 30 días reservables
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(cerca, "Cerca")), admin)
                .andExpect(status().isCreated());
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(lejos, "Lejos")), admin)
                .andExpect(status().isCreated());

        mvc.perform(get(PUBLICO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zonaHoraria").value("America/Lima"))
                .andExpect(jsonPath("$.intervaloInicioMin").value(30))
                .andExpect(jsonPath("$.anticipacionMin").value(60))
                .andExpect(jsonPath("$.diasMaxAdelante").value(30))
                .andExpect(jsonPath("$.adelantoMonto").value(10.0))
                .andExpect(jsonPath("$.minutosParaPagar").value(20))
                .andExpect(jsonPath("$.horasParaValidar").value(2))
                .andExpect(jsonPath("$.horasLimiteCancelar").value(24))
                .andExpect(jsonPath("$.maxCitasActivas").value(2))
                .andExpect(jsonPath("$.margenMin").doesNotExist())
                .andExpect(jsonPath("$.toleranciaNoAsistioMin").doesNotExist())
                .andExpect(jsonPath("$.horario.length()").value(1))
                .andExpect(jsonPath("$.horario[0].diaSemana").value(5))
                .andExpect(jsonPath("$.feriados[*].fecha").value(hasItem(cerca.toString())))
                .andExpect(jsonPath("$.feriados[*].fecha").value(not(hasItem(lejos.toString()))));
    }

    // --- lectura para otros módulos ---

    @Autowired
    ConfiguracionService lectura;

    @Test
    void elHorarioDelDiaTieneEnCuentaDiasCerradosYFeriados() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        LocalDate feriado = hoy().plusDays(140);
        LocalDate mismoDiaOtraSemana = feriado.plusWeeks(1);
        LocalDate diaCerrado = feriado.plusDays(1);
        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("{\"dias\":[{\"diaSemana\":%d,\"abre\":\"09:00\",\"cierra\":\"18:30\"}]}"
                .formatted(feriado.getDayOfWeek().getValue())), admin).andExpect(status().isOk());
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(feriado, "Cerrado")), admin)
                .andExpect(status().isCreated());

        assertThat(lectura.esFeriado(feriado)).isTrue();
        assertThat(lectura.horarioDelDia(feriado)).isEmpty();
        assertThat(lectura.horarioDelDia(diaCerrado)).isEmpty();
        assertThat(lectura.horarioDelDia(mismoDiaOtraSemana)).contains(new TramoHorario(
                mismoDiaOtraSemana.getDayOfWeek(), java.time.LocalTime.of(9, 0), java.time.LocalTime.of(18, 30)));
        ReglasNegocio reglas = lectura.reglas();
        assertThat(reglas.zonaHoraria()).isEqualTo(ZoneId.of("America/Lima"));
        assertThat(reglas.anticipacion()).isEqualTo(java.time.Duration.ofHours(1));
        assertThat(reglas.limiteCancelar()).isEqualTo(java.time.Duration.ofHours(24));
        assertThat(reglas.adelantoMonto()).isEqualByComparingTo("10.00");
    }

    // --- base de datos ---

    @Test
    void laBaseSoloAdmiteUnaSedeYReglasDentroDeLosLimites() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sede", Integer.class)).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                jdbc.update("INSERT INTO sede (id, nombre) VALUES (?, 'Otra')", UUID.randomUUID()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                jdbc.update("UPDATE sede SET intervalo_inicio_min = 25"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                jdbc.update("UPDATE sede SET zona_horaria = 'Europe/Madrid'"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    // --- correcciones de revisión ---

    @Test
    void parametrosConTipoIncorrectoDevuelven400EnEspanolSinRepetirElValor() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        String cuerpo = con(delete(FERIADOS + "/no-es-un-uuid"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("El parámetro 'id' tiene un tipo incorrecto"))
                .andExpect(jsonPath("$.errores[0].campo").value("id"))
                .andReturn().getResponse().getContentAsString();
        // Solo "instance" (la ruta pedida, estándar de Problem Details) lleva el valor; detail y errores no
        assertThat(cuerpo.replace("\"instance\":\"" + FERIADOS + "/no-es-un-uuid\"", ""))
                .doesNotContain("no-es-un-uuid").doesNotContain("java.").doesNotContain("UUID");

        cuerpo = con(get(FERIADOS).param("desde", "31-12-2026<b>"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("El parámetro 'desde' tiene un tipo incorrecto"))
                .andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain("31-12-2026").doesNotContain("<b>").doesNotContain("LocalDate");
    }

    @Test
    void laListaDeFeriadosMiraComoMuchoUnAnioAtras() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(get(FERIADOS).param("desde", hoy().minusYears(1).toString()), admin).andExpect(status().isOk());
        con(get(FERIADOS).param("desde", hoy().minusYears(1).minusDays(1).toString()), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("La fecha 'desde' no puede ser de hace más de un año"));
    }

    @Test
    void descripcionSoloConEspaciosUnicodeDevuelve400() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        for (String vacia : List.of("　　", " ", "   ")) {
            con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(hoy().plusDays(110), vacia)), admin)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(anyOf(
                            org.hamcrest.Matchers.is("La descripción del feriado es obligatoria"),
                            org.hamcrest.Matchers.startsWith("Revisa los datos enviados"))));
        }
        // Los espacios Unicode de los extremos se quitan; los del medio se conservan
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON)
                        .content(feriado(hoy().plusDays(110), " Día　libre ")), admin)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.descripcion").value("Día　libre"));
        assertThat(auditoriaDe(admin.id())).hasSize(1);
    }

    @Test
    void horarioDeTodoElDiaDe0000A2359() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dias\":[{\"diaSemana\":4,\"abre\":\"00:00\",\"cierra\":\"23:59\"}]}"), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dias[0].abre").value("00:00"))
                .andExpect(jsonPath("$.dias[0].cierra").value("23:59"));
        assertThat(jdbc.queryForObject("SELECT abre::text || '-' || cierra::text FROM horario_apertura", String.class))
                .isEqualTo("00:00:00-23:59:00");
        assertThat(lectura.horarioSemanal()).containsExactly(
                new TramoHorario(DayOfWeek.THURSDAY, LocalTime.MIN, LocalTime.of(23, 59)));
    }

    @Test
    void adelantoEnLosBordesCeroY500() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(put(REGLAS).contentType(MediaType.APPLICATION_JSON).content(reglas(30, 10, 60, 30, "0", 20, 2, 24, 15, 2)), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.adelantoMonto").value(0.0));
        assertThat(lectura.reglas().adelantoMonto()).isEqualByComparingTo("0.00");
        con(put(REGLAS).contentType(MediaType.APPLICATION_JSON)
                        .content(reglas(30, 10, 60, 30, "500.00", 20, 2, 24, 15, 2)), admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.adelantoMonto").value(500.0));
        assertThat(lectura.reglas().adelantoMonto()).isEqualByComparingTo("500.00");
        assertThat(auditoriaDe(admin.id())).hasSize(2);
    }

    @Test
    void horariosEntreDevuelveLosDiasAbiertosSinFeriadosLeyendoTodoUnaVez() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        con(put(HORARIO).contentType(MediaType.APPLICATION_JSON).content("""
                {"dias":[{"diaSemana":1,"abre":"09:00","cierra":"20:00"},
                         {"diaSemana":3,"abre":"10:00","cierra":"14:00"}]}
                """), admin).andExpect(status().isOk());
        LocalDate lunes = hoy().plusDays(150).with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY));
        con(post(FERIADOS).contentType(MediaType.APPLICATION_JSON).content(feriado(lunes.plusWeeks(1), "Feriado")), admin)
                .andExpect(status().isCreated());

        assertThat(lectura.horariosEntre(lunes, lunes.plusDays(13))).containsExactly(
                new DiaAbierto(lunes, LocalTime.of(9, 0), LocalTime.of(20, 0)),
                new DiaAbierto(lunes.plusDays(2), LocalTime.of(10, 0), LocalTime.of(14, 0)),
                new DiaAbierto(lunes.plusDays(9), LocalTime.of(10, 0), LocalTime.of(14, 0)));
        assertThat(lectura.horariosEntre(lunes.plusDays(3), lunes.plusDays(3))).isEmpty();
        assertThatThrownBy(() -> lectura.horariosEntre(lunes, lunes.minusDays(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> lectura.horariosEntre(lunes, lunes.plusDays(366)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Autowired
    SedeRepository sedes;

    @Autowired
    HorarioAperturaRepository horarios;

    @Autowired
    FeriadoRepository feriadosRepo;

    @Autowired
    AuditoriaService auditoria;

    @Autowired
    CuentaService cuentas;

    @Autowired
    TransactionTemplate transaccion;

    /** 2027-01-01T04:59:59Z = 31/12/2026 23:59:59 en Lima (UTC-5); un segundo después ya es 1/1/2027. */
    private static final Instant ANTES_DE_MEDIANOCHE_LIMA = Instant.parse("2027-01-01T04:59:59Z");

    private ConfiguracionAdminService adminConReloj(Instant ahora) {
        ConfiguracionService conReloj = new ConfiguracionService(sedes, horarios, feriadosRepo,
                Clock.fixed(ahora, ZoneOffset.UTC));
        return new ConfiguracionAdminService(sedes, horarios, feriadosRepo, conReloj, auditoria, cuentas);
    }

    @Test
    void hoyCambiaALaMedianocheDeLimaNoDeUtc() {
        assertThat(new ConfiguracionService(sedes, horarios, feriadosRepo,
                Clock.fixed(ANTES_DE_MEDIANOCHE_LIMA, ZoneOffset.UTC)).hoy()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(new ConfiguracionService(sedes, horarios, feriadosRepo,
                Clock.fixed(ANTES_DE_MEDIANOCHE_LIMA.plusSeconds(1), ZoneOffset.UTC)).hoy()).isEqualTo(LocalDate.of(2027, 1, 1));
    }

    @Test
    void bordesDeFechasDeFeriadosConRelojFijo() throws Exception {
        Usuario admin = usuarioConRol("ADMIN");
        ConfiguracionAdminService antes = adminConReloj(ANTES_DE_MEDIANOCHE_LIMA);
        ConfiguracionAdminService despues = adminConReloj(ANTES_DE_MEDIANOCHE_LIMA.plusSeconds(1));
        LocalDate hoy = LocalDate.of(2026, 12, 31);

        // Exactamente hoy + 2 años se permite; un día más, no
        enTransaccion(() -> antes.crearFeriado(admin.id(), new ConfiguracionDtos.FeriadoRequest(hoy.plusYears(2), "Límite")));
        assertThatThrownBy(() -> enTransaccion(() ->
                antes.crearFeriado(admin.id(), new ConfiguracionDtos.FeriadoRequest(hoy.plusYears(2).plusDays(1), "Lejos"))))
                .hasMessageContaining(ConfiguracionAdminService.FERIADO_MUY_LEJANO);

        // El feriado de hoy se crea y se borra hasta las 23:59:59 de Lima
        var deHoy = enTransaccion(() -> antes.crearFeriado(admin.id(), new ConfiguracionDtos.FeriadoRequest(hoy, "Hoy")));
        enTransaccion(() -> {
            antes.borrarFeriado(admin.id(), deHoy.id());
            return null;
        });
        // Pasada la medianoche de Lima, ese día ya pasó: no se crea ni se borra
        var otro = enTransaccion(() -> antes.crearFeriado(admin.id(), new ConfiguracionDtos.FeriadoRequest(hoy, "Hoy otra vez")));
        assertThatThrownBy(() -> enTransaccion(() -> {
            despues.borrarFeriado(admin.id(), otro.id());
            return null;
        })).hasMessageContaining(ConfiguracionAdminService.FERIADO_YA_PASO);
        assertThatThrownBy(() -> enTransaccion(() ->
                despues.crearFeriado(admin.id(), new ConfiguracionDtos.FeriadoRequest(hoy.minusDays(1), "Ayer"))))
                .hasMessageContaining(ConfiguracionAdminService.FERIADO_PASADO);
        // Y la lista sin "desde" empieza en el nuevo hoy
        assertThat(enTransaccion(() -> despues.feriados(null))).extracting(ConfiguracionDtos.FeriadoResponse::fecha)
                .containsExactly(hoy.plusYears(2));
        assertThat(auditoriaDe(admin.id())).extracting(f -> f.get("accion"))
                .containsExactly("CREAR", "CREAR", "BORRAR", "CREAR");
    }

    @Test
    void elActorDeLaAuditoriaNuncaEsElCorreo() throws Exception {
        assertThat(cuentas.nombreVisible(usuarioConRol("ADMIN").id())).isEqualTo("Administrador");
        assertThat(cuentas.nombreVisible(usuarioConRol("BARBERO").id())).isEqualTo("Barbero");
        assertThat(cuentas.nombreVisible(usuarioConRol("CLIENTE").id())).isEqualTo("Cliente");
    }

    private <T> T enTransaccion(java.util.function.Supplier<T> accion) {
        return transaccion.execute(t -> accion.get());
    }

    // --- ayudas ---

    private record Usuario(UUID id, String email, String token) {
    }

    private Usuario usuarioConRol(String rol) throws Exception {
        String email = "config-" + UUID.randomUUID() + "@barberia.test";
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO usuario (id, email, hash_contrasena, verificado) VALUES (?, ?, ?, true)",
                id, email, encoder.encode(CONTRASENA));
        jdbc.update("INSERT INTO usuario_rol (usuario_id, rol) VALUES (?, ?)", id, rol);
        String body = mvc.perform(post("/api/publico/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"contrasena\":\"%s\"}".formatted(email, CONTRASENA)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return new Usuario(id, email, JsonPath.read(body, "$.token"));
    }

    private ResultActions con(MockHttpServletRequestBuilder peticion, Usuario usuario) throws Exception {
        return mvc.perform(peticion.header("Authorization", "Bearer " + usuario.token()));
    }

    private List<Map<String, Object>> auditoriaDe(UUID usuarioId) {
        return jdbc.queryForList("""
                SELECT actor, entidad, entidad_id, accion, valor_anterior::text AS valor_anterior,
                       valor_nuevo::text AS valor_nuevo
                FROM auditoria WHERE usuario_id = ? ORDER BY id
                """, usuarioId);
    }

    private static String mensajeDe(String cuerpo, String campo) {
        List<String> mensajes = JsonPath.read(cuerpo, "$.errores[?(@.campo=='" + campo + "')].mensaje");
        assertThat(mensajes).as("error del campo %s en %s", campo, cuerpo).hasSize(1);
        return mensajes.getFirst();
    }

    private static LocalDate hoy() {
        return LocalDate.now(ZoneId.of("America/Lima"));
    }

    private static String reglas(int intervalo, int margen, int anticipacion, int diasMax, String adelanto,
                                 int minutosPagar, int horasValidar, int horasCancelar, int tolerancia, int maxCitas) {
        return """
                {"intervaloInicioMin":%d,"margenMin":%d,"anticipacionMin":%d,"diasMaxAdelante":%d,
                 "adelantoMonto":%s,"minutosParaPagar":%d,"horasParaValidar":%d,"horasLimiteCancelar":%d,
                 "toleranciaNoAsistioMin":%d,"maxCitasActivas":%d}
                """.formatted(intervalo, margen, anticipacion, diasMax, adelanto, minutosPagar, horasValidar,
                horasCancelar, tolerancia, maxCitas);
    }

    private static String feriado(LocalDate fecha, String descripcion) {
        return "{\"fecha\":\"%s\",\"descripcion\":\"%s\"}".formatted(fecha, descripcion);
    }
}
