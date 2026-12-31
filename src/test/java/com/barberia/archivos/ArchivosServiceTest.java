package com.barberia.archivos;

import static com.barberia.archivos.AlmacenDePrueba.conInicio;
import static com.barberia.archivos.AlmacenDePrueba.imagen;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.barberia.TestcontainersConfiguration;
import com.barberia.seguridad.RelojManual;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** F1-10: subida, comprobación, uso, lectura y limpieza de imágenes, contra un S3 simulado. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ArchivosServiceTest {

    private static final TipoArchivo TIPO = TipoArchivo.CAPTURA_PAGO;
    private static final String JPEG = "image/jpeg";
    private static final int TAMANO = 2000;

    /** El de la aplicación: en las pruebas arranca sin configurar. */
    @Autowired
    ArchivosService sinConfigurar;

    @Autowired
    SubidaArchivoRepository subidas;

    @Autowired
    PlatformTransactionManager transacciones;

    @Autowired
    TransactionTemplate transaccion;

    @Autowired
    JdbcTemplate jdbc;

    private final AlmacenDePrueba s3 = AlmacenDePrueba.obtener();
    private final AlmacenS3 almacen = spy(s3.almacen);
    private final RelojManual reloj = new RelojManual(Instant.now().truncatedTo(ChronoUnit.MILLIS));
    private final UUID dueno = UUID.randomUUID();
    private ArchivosService servicio;

    @BeforeEach
    void preparar() {
        jdbc.update("DELETE FROM subida_archivo");
        servicio = new ArchivosService(almacen, subidas, transacciones, reloj);
    }

    // --- camino correcto ---

    @ParameterizedTest
    @EnumSource(FormatoImagen.class)
    void subeConfirmaUsaYVeUnaImagen(FormatoImagen formato) throws Exception {
        byte[] imagen = imagen(formato, TAMANO);
        SubidaAutorizada subida = servicio.pedirSubida(TIPO, dueno, formato.tipoContenido(), TAMANO);
        assertThat(subida.metodo()).isEqualTo("PUT");
        assertThat(subida.cabeceras()).isEqualTo(Map.of("Content-Type", formato.tipoContenido()));
        assertThat(subida.venceEn()).isEqualTo(reloj.instant().plus(Duration.ofMinutes(5)));

        assertThat(s3.subir(subida.url(), formato.tipoContenido(), imagen)).isEqualTo(200);
        servicio.confirmar(subida.id(), TIPO, dueno);
        String clave = vincular(subida);

        assertThat(clave).matches("capturas/[0-9a-f-]{36}\\" + formato.extension()).doesNotContain(subida.id().toString(), dueno.toString());
        assertThat(s3.leer(clave)).isEqualTo(imagen);
        assertThat(s3.existe(claveTemporal(subida))).isFalse();
        EnlaceLectura enlace = servicio.enlaceLectura(TIPO, clave);
        assertThat(enlace.venceEn()).isEqualTo(reloj.instant().plus(Duration.ofMinutes(5)));
        HttpResponse<byte[]> vista = s3.ver(enlace.url());
        assertThat(vista.statusCode()).isEqualTo(200);
        assertThat(vista.body()).isEqualTo(imagen);
        assertThat(vista.headers().firstValue("Content-Type")).contains(formato.tipoContenido());
        assertThat(vista.headers().firstValue("Cache-Control")).contains("private, no-store");
        assertThat(vista.headers().firstValue("Content-Disposition"))
                .contains("inline; filename=\"captura" + formato.extension() + "\"");
    }

    @Test
    void soloLasCapturasProhibenGuardarseEnCache() throws Exception {
        String clave = "fotos/" + UUID.randomUUID() + ".png";
        s3.poner(clave, imagen(FormatoImagen.PNG, TAMANO));

        HttpResponse<byte[]> vista = s3.ver(servicio.enlaceLectura(TipoArchivo.FOTO_BARBERO, clave).url());

        assertThat(vista.headers().firstValue("Cache-Control")).isEmpty();
        assertThat(vista.headers().firstValue("Content-Disposition")).contains("inline; filename=\"foto.png\"");
    }

    @Test
    void cincoMegasJustosSeAdmiten() throws Exception {
        SubidaAutorizada subida = subir(imagen(FormatoImagen.JPEG, ArchivosService.TAMANO_MAXIMO));

        servicio.confirmar(subida.id(), TIPO, dueno);

        assertThat(s3.almacen.buscar(vincular(subida)).orElseThrow().tamano()).isEqualTo(5L * 1024 * 1024);
    }

    @Test
    void elBucketEsPrivado() throws Exception {
        String clave = usada();
        String url = servicio.enlaceLectura(TIPO, clave).url();
        assertThat(s3.ver(url.substring(0, url.indexOf('?'))).statusCode()).isEqualTo(403);
        // Ni sirve la firma de un archivo para otro
        assertThat(s3.ver(url.replace(clave, usada())).statusCode()).isEqualTo(403);
    }

    // --- lo declarado ---

    @ParameterizedTest
    @ValueSource(strings = {"", "image/gif", "image/svg+xml", "application/pdf", "image/jpeg; charset=x"})
    void rechazaOtrosTipos(String tipo) {
        exige(HttpStatus.BAD_REQUEST, ArchivosService.FORMATO_NO_ADMITIDO,
                () -> servicio.pedirSubida(TIPO, dueno, tipo, TAMANO));
        exige(HttpStatus.BAD_REQUEST, ArchivosService.FORMATO_NO_ADMITIDO,
                () -> servicio.pedirSubida(TIPO, dueno, null, TAMANO));
    }

    @ParameterizedTest
    @ValueSource(strings = {"image/heic", "IMAGE/HEIF"})
    void rechazaHeicConUnMensajeClaro(String tipo) {
        exige(HttpStatus.BAD_REQUEST, ArchivosService.HEIC_NO_ADMITIDO,
                () -> servicio.pedirSubida(TIPO, dueno, tipo, TAMANO));
    }

    @Test
    void rechazaUnTamanoDeclaradoFueraDeLimites() {
        exige(HttpStatus.BAD_REQUEST, ArchivosService.VACIA, () -> servicio.pedirSubida(TIPO, dueno, JPEG, 0));
        exige(HttpStatus.BAD_REQUEST, ArchivosService.DEMASIADO_GRANDE,
                () -> servicio.pedirSubida(TIPO, dueno, JPEG, ArchivosService.TAMANO_MAXIMO + 1));
        assertThat(subidas.count()).isZero();
    }

    // --- lo real frente a lo declarado ---

    @Test
    void laUrlNoAdmiteOtroTamanoNiOtroTipo() throws Exception {
        SubidaAutorizada subida = servicio.pedirSubida(TIPO, dueno, JPEG, TAMANO);

        assertThat(s3.subir(subida.url(), JPEG, imagen(FormatoImagen.JPEG, TAMANO + 1))).isEqualTo(403);
        assertThat(s3.subir(subida.url(), "text/html", imagen(FormatoImagen.JPEG, TAMANO))).isEqualTo(403);
        assertThat(s3.existe(claveTemporal(subida))).isFalse();
        exige(HttpStatus.CONFLICT, ArchivosService.SIN_SUBIR, () -> servicio.confirmar(subida.id(), TIPO, dueno));

        // El intento fallido no gasta la subida
        s3.subir(subida.url(), JPEG, imagen(FormatoImagen.JPEG, TAMANO));
        servicio.confirmar(subida.id(), TIPO, dueno);
    }

    /** Con esa cabecera, un PUT copia otro objeto en vez de guardar el cuerpo. */
    @Test
    void laUrlDeSubidaNoSirveParaCopiarOtroObjeto() throws Exception {
        String ajena = usada();
        SubidaAutorizada subida = servicio.pedirSubida(TIPO, dueno, JPEG, TAMANO);

        int estado = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(subida.url()))
                .header("Content-Type", JPEG).header("x-amz-copy-source", "/" + AlmacenDePrueba.BUCKET + "/" + ajena)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(new byte[TAMANO])).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();

        assertThat(estado).isBetween(400, 499);
        assertThat(s3.existe(claveTemporal(subida))).isFalse();
    }

    /** Aunque el almacenamiento no hiciera cumplir la firma, el servidor mira el tamaño real. */
    @Test
    void siElTamanoRealNoEsElDeclaradoLoRechazaYLoBorra() {
        SubidaAutorizada distinta = servicio.pedirSubida(TIPO, dueno, JPEG, TAMANO);
        s3.poner(claveTemporal(distinta), imagen(FormatoImagen.JPEG, TAMANO - 1));
        rechazada(distinta, ArchivosService.CONTENIDO_DISTINTO);

        SubidaAutorizada enorme = servicio.pedirSubida(TIPO, dueno, JPEG, TAMANO);
        s3.poner(claveTemporal(enorme), imagen(FormatoImagen.JPEG, ArchivosService.TAMANO_MAXIMO + 1));
        rechazada(enorme, ArchivosService.DEMASIADO_GRANDE);
    }

    @Test
    void unTipoFalsificadoSeRechazaYSeBorra() throws Exception {
        rechazada(subir(conInicio("<html><script>alert(1)</script>", TAMANO)), ArchivosService.CONTENIDO_DISTINTO);
        rechazada(subir(imagen(FormatoImagen.PNG, TAMANO)), ArchivosService.CONTENIDO_DISTINTO);
        rechazada(subir(new byte[] {1}), ArchivosService.CONTENIDO_DISTINTO);
        rechazada(subir(conInicio("\0\0\0\30ftypheic", TAMANO)), ArchivosService.HEIC_NO_ADMITIDO);
    }

    @Test
    void elTipoConQueSeSirveEsElComprobado() {
        SubidaAutorizada subida = servicio.pedirSubida(TIPO, dueno, JPEG, TAMANO);
        s3.poner(claveTemporal(subida), imagen(FormatoImagen.JPEG, TAMANO)); // guardado como text/html

        servicio.confirmar(subida.id(), TIPO, dueno);

        assertThat(s3.tipoContenido(vincular(subida))).isEqualTo(JPEG);
    }

    // --- la URL de subida sigue viva ---

    @Test
    void reusarLaUrlTrasConfirmarNoCambiaElArchivo() throws Exception {
        byte[] original = imagen(FormatoImagen.JPEG, TAMANO);
        SubidaAutorizada subida = subir(original);
        servicio.confirmar(subida.id(), TIPO, dueno);
        byte[] otra = original.clone();
        otra[100] = 7;

        assertThat(s3.subir(subida.url(), JPEG, otra)).isEqualTo(200);
        servicio.confirmar(subida.id(), TIPO, dueno); // repetir no vuelve a copiar
        String clave = vincular(subida);

        assertThat(s3.leer(clave)).isEqualTo(original);
        exige(HttpStatus.CONFLICT, ArchivosService.YA_USADA, () -> servicio.confirmar(subida.id(), TIPO, dueno));
        exige(HttpStatus.CONFLICT, ArchivosService.YA_USADA, () -> vincular(subida));

        // Lo que se volvió a subir se borra; el archivo en uso, no
        assertThat(s3.existe(claveTemporal(subida))).isTrue();
        String temporal = claveTemporal(subida);
        reloj.avanzar(Duration.ofHours(25));
        assertThat(limpieza().limpiar()).isEqualTo(1);
        assertThat(s3.existe(temporal)).isFalse();
        assertThat(s3.leer(clave)).isEqualTo(original);
        assertThat(subidas.count()).isZero();
    }

    @Test
    void cambiarElArchivoMientrasSeCompruebaLoRechaza() throws Exception {
        byte[] malo = conInicio("<html>", TAMANO);
        SubidaAutorizada antesDeCopiar = subir(imagen(FormatoImagen.JPEG, TAMANO));
        doAnswer(i -> {
            assertThat(s3.subir(antesDeCopiar.url(), JPEG, malo)).isEqualTo(200);
            return i.callRealMethod();
        }).when(almacen).copiar(any(), any(), any(), any());
        rechazada(antesDeCopiar, ArchivosService.CONTENIDO_DISTINTO);

        SubidaAutorizada antesDeLeer = subir(malo);
        doAnswer(i -> {
            assertThat(s3.subir(antesDeLeer.url(), JPEG, imagen(FormatoImagen.JPEG, TAMANO))).isEqualTo(200);
            return i.callRealMethod();
        }).when(almacen).leerInicio(any(), any(), anyInt());
        rechazada(antesDeLeer, ArchivosService.CONTENIDO_DISTINTO);
    }

    @Test
    void dosConfirmacionesALaVezNoSeCruzan() throws Exception {
        SubidaAutorizada subida = subir(imagen(FormatoImagen.JPEG, TAMANO));
        doAnswer(i -> {
            exige(HttpStatus.CONFLICT, ArchivosService.EN_CURSO, () -> servicio.confirmar(subida.id(), TIPO, dueno));
            return i.callRealMethod();
        }).when(almacen).copiar(any(), any(), any(), any());

        servicio.confirmar(subida.id(), TIPO, dueno);

        assertThat(estado(subida)).isEqualTo(EstadoSubida.CONFIRMADA);
    }

    @Test
    void unaUrlVencidaNoSirve() throws Exception {
        String clave = "temporal/capturas/" + UUID.randomUUID();
        String subida = s3.almacen.firmarSubida(clave, FormatoImagen.JPEG, TAMANO, Duration.ofSeconds(1));
        String enUso = usada();
        String lectura = s3.almacen.firmarLectura(TIPO, enUso, Duration.ofSeconds(1));
        Thread.sleep(2500);

        assertThat(s3.subir(subida, JPEG, imagen(FormatoImagen.JPEG, TAMANO))).isEqualTo(403);
        assertThat(s3.existe(clave)).isFalse();
        assertThat(s3.ver(lectura).statusCode()).isEqualTo(403);
    }

    // --- de quién es ---

    @Test
    void nadieConfirmaNiUsaLaSubidaDeOtro() throws Exception {
        SubidaAutorizada subida = subir(imagen(FormatoImagen.JPEG, TAMANO));
        UUID otro = UUID.randomUUID();

        exige(HttpStatus.NOT_FOUND, ArchivosService.NO_ENCONTRADA, () -> servicio.confirmar(subida.id(), TIPO, otro));
        exige(HttpStatus.NOT_FOUND, ArchivosService.NO_ENCONTRADA,
                () -> servicio.confirmar(subida.id(), TipoArchivo.FOTO_BARBERO, dueno));
        exige(HttpStatus.NOT_FOUND, ArchivosService.NO_ENCONTRADA,
                () -> servicio.confirmar(UUID.randomUUID(), TIPO, dueno));
        exige(HttpStatus.CONFLICT, ArchivosService.YA_USADA, () -> vincular(subida)); // sin confirmar

        servicio.confirmar(subida.id(), TIPO, dueno);
        exige(HttpStatus.NOT_FOUND, ArchivosService.NO_ENCONTRADA,
                () -> transaccion.execute(t -> servicio.vincular(subida.id(), TIPO, otro)));
        assertThat(vincular(subida)).startsWith("capturas/");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "capturas/", "capturas/../fotos/x", "otra/clave", "temporal/capturas/%s.jpg", "fotos/%s.jpg",
        "capturas/%s", "capturas/%s.html", "capturas/%s.jpg/x", "%s.jpg"})
    void noAceptaClavesAjenas(String patron) {
        String clave = patron.formatted(UUID.randomUUID());
        for (ThrowingCallable uso : new ThrowingCallable[] {() -> servicio.enlaceLectura(TIPO, clave),
            () -> servicio.borrar(TIPO, clave), () -> servicio.descartar(TIPO, clave)}) {
            assertThatThrownBy(uso).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> servicio.enlaceLectura(TIPO, null)).isInstanceOf(IllegalArgumentException.class);
    }

    // --- transacciones y plazos ---

    @Test
    void siLaTransaccionSeRevierteSePuedeVolverAUsar() throws Exception {
        SubidaAutorizada subida = subir(imagen(FormatoImagen.JPEG, TAMANO));
        servicio.confirmar(subida.id(), TIPO, dueno);
        String primera = transaccion.execute(t -> {
            t.setRollbackOnly();
            return servicio.vincular(subida.id(), TIPO, dueno);
        });

        servicio.confirmar(subida.id(), TIPO, dueno);

        assertThat(vincular(subida)).isEqualTo(primera);
    }

    @Test
    void lasLlamadasHttpNoSeHacenDentroDeUnaTransaccionYLasDemasLaExigen() {
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> transaccion.executeWithoutResult(t -> sinConfigurar.confirmar(id, TIPO, dueno)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> transaccion.executeWithoutResult(t -> sinConfigurar.borrar(TIPO, "capturas/" + id)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> sinConfigurar.vincular(id, TIPO, dueno))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> sinConfigurar.descartar(TIPO, "capturas/" + id))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void confirmarYUsarTienenPlazo() throws Exception {
        SubidaAutorizada tarde = subir(imagen(FormatoImagen.JPEG, TAMANO));
        SubidaAutorizada aTiempo = subir(imagen(FormatoImagen.JPEG, TAMANO));
        reloj.avanzar(Duration.ofHours(1).minusMillis(1));
        servicio.confirmar(aTiempo.id(), TIPO, dueno);
        reloj.avanzar(Duration.ofMillis(1));
        exige(HttpStatus.CONFLICT, ArchivosService.VENCIDA, () -> servicio.confirmar(tarde.id(), TIPO, dueno));

        reloj.avanzar(Duration.ofHours(23));
        exige(HttpStatus.CONFLICT, ArchivosService.YA_USADA, () -> vincular(aTiempo));
    }

    // --- sin configurar o con el almacenamiento caído ---

    @Test
    void sinConfigurarRespondeQueNoEstaDisponible(CapturedOutput salida) {
        String clave = "capturas/" + UUID.randomUUID() + ".jpg";
        assertThat(sinConfigurar.configurado()).isFalse();
        for (ThrowingCallable uso : new ThrowingCallable[] {
            () -> sinConfigurar.pedirSubida(TIPO, dueno, JPEG, TAMANO),
            () -> sinConfigurar.confirmar(UUID.randomUUID(), TIPO, dueno),
            () -> sinConfigurar.enlaceLectura(TIPO, clave), () -> sinConfigurar.borrar(TIPO, clave)}) {
            exige(HttpStatus.SERVICE_UNAVAILABLE, ArchivosService.NO_DISPONIBLE, uso);
        }
        assertThat(salida).contains("ARCHIVOS_S3_");
    }

    @Test
    void siElAlmacenamientoFallaSePuedeVolverAConfirmarYElLogNoLlevaSecretos(CapturedOutput salida) throws Exception {
        SubidaAutorizada subida = subir(imagen(FormatoImagen.JPEG, TAMANO));
        ArchivosService caido = new ArchivosService(AlmacenDePrueba.cliente("http://127.0.0.1:1", "x"), subidas,
                transacciones, reloj);
        ArchivosService malaClave = new ArchivosService(s3.conOtroSecreto(), subidas, transacciones, reloj);
        for (ArchivosService roto : new ArchivosService[] {caido, malaClave}) {
            exige(HttpStatus.SERVICE_UNAVAILABLE, ArchivosService.NO_DISPONIBLE,
                    () -> roto.confirmar(subida.id(), TIPO, dueno));
            assertThat(estado(subida)).isEqualTo(EstadoSubida.PEDIDA);
        }

        servicio.confirmar(subida.id(), TIPO, dueno);
        EnlaceLectura enlace = servicio.enlaceLectura(TIPO, vincular(subida));

        assertThat(subida.toString() + enlace).doesNotContain("http", "Signature");
        assertThat(salida).contains("El almacenamiento falló", "HTTP 403")
                .doesNotContain("X-Amz-", AlmacenDePrueba.SECRETO, claveTemporal(subida));
    }

    // --- limpieza ---

    @Test
    void borraLasSubidasAbandonadasAlDiaSiguiente() throws Exception {
        SubidaAutorizada sinConfirmar = subir(imagen(FormatoImagen.JPEG, TAMANO));
        SubidaAutorizada sinUsar = subir(imagen(FormatoImagen.JPEG, TAMANO));
        servicio.confirmar(sinUsar.id(), TIPO, dueno);
        String temporal = claveTemporal(sinConfirmar);
        String definitiva = subidas.findById(sinUsar.id()).orElseThrow().getClaveDefinitiva();

        reloj.avanzar(Duration.ofHours(24));
        assertThat(limpieza().limpiar()).isZero();
        assertThat(s3.existe(temporal)).isTrue();
        assertThat(s3.existe(definitiva)).isTrue();

        reloj.avanzar(LimpiezaArchivos.MARGEN);
        assertThat(limpieza().limpiar()).isEqualTo(2);
        assertThat(s3.existe(temporal)).isFalse();
        assertThat(s3.existe(definitiva)).isFalse();
        assertThat(subidas.count()).isZero();
        assertThat(limpieza().limpiar()).isZero();
    }

    @Test
    void unArchivoDescartadoSeBorraSoloSiLaTransaccionSeConfirma() throws Exception {
        String conservada = usada();
        String descartada = usada();
        transaccion.executeWithoutResult(t -> {
            servicio.descartar(TIPO, conservada);
            t.setRollbackOnly();
        });
        transaccion.executeWithoutResult(t -> servicio.descartar(TIPO, descartada));
        reloj.avanzar(LimpiezaArchivos.MARGEN);

        assertThat(limpieza().limpiar()).isEqualTo(1);

        assertThat(s3.existe(descartada)).isFalse();
        assertThat(s3.existe(conservada)).isTrue();
    }

    @Test
    void unFalloAlLimpiarNoDetieneLasDemasYSeReintenta() throws Exception {
        for (int i = 0; i < 5; i++) {
            subir(imagen(FormatoImagen.JPEG, TAMANO));
        }
        String mala = subidas.findAll().get(2).getClaveTemporal();
        doThrow(new AlmacenNoDisponibleException("HTTP 500 InternalError")).when(almacen).borrar(mala);
        reloj.avanzar(Duration.ofHours(25));

        assertThat(limpieza().limpiar()).isEqualTo(4);
        assertThat(subidas.findAll()).extracting(SubidaArchivo::getClaveTemporal).containsExactly(mala);

        doAnswer(i -> i.callRealMethod()).when(almacen).borrar(any());
        assertThat(limpieza().limpiar()).isEqualTo(1);
        assertThat(s3.existe(mala)).isFalse();
    }

    @Test
    void conElAlmacenamientoCaidoLaLimpiezaSeCortaTrasTresFallosSeguidos(CapturedOutput salida) throws Exception {
        for (int i = 0; i < 7; i++) {
            servicio.pedirSubida(TIPO, dueno, JPEG, TAMANO);
        }
        reloj.avanzar(Duration.ofHours(25));
        AlmacenNoDisponibleException caido = new AlmacenNoDisponibleException("HTTP 503");
        // Fallan la 1.ª, la 2.ª y, tras un acierto, todas: solo cuentan los fallos seguidos. Cada fila son dos borrados.
        doThrow(caido).doThrow(caido).doNothing().doNothing().doThrow(caido).when(almacen).borrar(any());

        assertThat(limpieza().limpiar()).isEqualTo(1);

        verify(almacen, times(7)).borrar(any());
        assertThat(subidas.count()).isEqualTo(6);
        assertThat(salida).contains("Limpieza de archivos cortada");
    }

    @Test
    void laLimpiezaSeCortaAlPasarSuTiempoMaximo() {
        for (int i = 0; i < 5; i++) {
            servicio.pedirSubida(TIPO, dueno, JPEG, TAMANO);
        }
        reloj.avanzar(Duration.ofHours(25));
        doAnswer(i -> {
            reloj.avanzar(LimitePasada.DURACION_MAXIMA.dividedBy(4)); // dos borrados por fila: caben dos filas
            return null;
        }).when(almacen).borrar(any());

        assertThat(limpieza().limpiar()).isEqualTo(2);
        assertThat(subidas.count()).isEqualTo(3);
    }

    /** Se vinculó a tiempo, pero su transacción sigue abierta cuando ya tocaría borrarla. */
    @Test
    void laLimpiezaNoBorraUnArchivoQueSeEstaVinculando() throws Exception {
        SubidaAutorizada subida = subir(imagen(FormatoImagen.JPEG, TAMANO));
        servicio.confirmar(subida.id(), TIPO, dueno);
        String definitiva = subidas.findById(subida.id()).orElseThrow().getClaveDefinitiva();
        CountDownLatch vinculada = new CountDownLatch(1);
        CountDownLatch terminar = new CountDownLatch(1);
        try (ExecutorService hilos = Executors.newFixedThreadPool(2)) {
            try {
                Future<String> clave = hilos.submit(() -> transaccion.execute(t -> {
                    String suya = servicio.vincular(subida.id(), TIPO, dueno);
                    vinculada.countDown();
                    esperar(terminar);
                    return suya;
                }));
                assertThat(vinculada.await(20, TimeUnit.SECONDS)).isTrue();
                reloj.avanzar(Duration.ofHours(25));

                Future<Integer> limpias = hilos.submit(() -> limpieza().limpiar());
                await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(20))
                        .until(() -> s3.existe(definitiva));
                assertThat(limpias.get(20, TimeUnit.SECONDS)).isZero();

                terminar.countDown();
                assertThat(s3.existe(clave.get(20, TimeUnit.SECONDS))).isTrue();
                assertThat(limpieza().limpiar()).isEqualTo(1);
                assertThat(s3.existe(clave.get())).isTrue();
            } finally {
                terminar.countDown();
            }
        }
    }

    // --- ayudas ---

    private static void esperar(CountDownLatch pestillo) {
        try {
            pestillo.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private LimpiezaArchivos limpieza() {
        return new LimpiezaArchivos(subidas, almacen, transacciones, 2, reloj);
    }

    private SubidaAutorizada subir(byte[] contenido) throws Exception {
        SubidaAutorizada subida = servicio.pedirSubida(TIPO, dueno, JPEG, contenido.length);
        assertThat(s3.subir(subida.url(), JPEG, contenido)).isEqualTo(200);
        return subida;
    }

    private String usada() throws Exception {
        SubidaAutorizada subida = subir(imagen(FormatoImagen.JPEG, TAMANO));
        servicio.confirmar(subida.id(), TIPO, dueno);
        return vincular(subida);
    }

    private String vincular(SubidaAutorizada subida) {
        return transaccion.execute(t -> servicio.vincular(subida.id(), TIPO, dueno));
    }

    private String claveTemporal(SubidaAutorizada subida) {
        return subidas.findById(subida.id()).orElseThrow().getClaveTemporal();
    }

    private EstadoSubida estado(SubidaAutorizada subida) {
        return subidas.findById(subida.id()).orElseThrow().getEstado();
    }

    private void rechazada(SubidaAutorizada subida, String mensaje) {
        exige(HttpStatus.BAD_REQUEST, mensaje, () -> servicio.confirmar(subida.id(), TIPO, dueno));
        SubidaArchivo fila = subidas.findById(subida.id()).orElseThrow();
        assertThat(fila.getEstado()).isEqualTo(EstadoSubida.RECHAZADA);
        assertThat(s3.existe(fila.getClaveTemporal())).isFalse();
        assertThat(s3.existe(fila.getClaveDefinitiva())).isFalse();
        exige(HttpStatus.CONFLICT, ArchivosService.YA_USADA, () -> vincular(subida));
    }

    private static void exige(HttpStatus estado, String mensaje, ThrowingCallable accion) {
        assertThatThrownBy(accion).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode()).isEqualTo(estado);
            assertThat(e.getReason()).isEqualTo(mensaje);
        });
    }
}
