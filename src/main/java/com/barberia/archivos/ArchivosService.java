package com.barberia.archivos;

import com.barberia.archivos.AlmacenS3.Objeto;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * F1-10: imágenes (fotos, QR de Yape y capturas de pago) en un bucket privado. El navegador las sube y las ve directamente
 * en el almacenamiento, con URLs prefirmadas de pocos minutos; aquí nunca pasa el archivo entero.
 *
 * <p><b>Este servicio no comprueba permisos.</b> Quien lo llama debe comprobar antes, con el usuario del token (o el enlace
 * de gestión), que esa persona puede subir o ver ese archivo. En particular, una {@link TipoArchivo#CAPTURA_PAGO} solo la
 * pueden ver <b>el barbero de esa cita y el admin</b>; el cliente no, ni siquiera la suya. Y la clave que se
 * pasa a {@link #enlaceLectura} sale siempre de la base, nunca de la petición.
 *
 * <p>Uso, con {@code dueno} = id del barbero o de la cita que recibirá el archivo (ver {@link TipoArchivo}):
 * <ol>
 * <li>{@link #pedirSubida}: devuelve la URL. El navegador sube el archivo a una zona temporal.
 * <li>{@link #confirmar}, <b>fuera de una transacción</b> (llama al almacenamiento): comprueba el archivo real y lo copia a
 *     su clave definitiva, a la que ninguna URL de subida da acceso.
 * <li>{@link #vincular}, <b>dentro de la transacción</b> que guarda la clave devuelta en su tabla. Si reemplaza a otra,
 *     {@link #descartar} la anterior en esa misma transacción.
 * </ol>
 * Lo que no llega a vincularse en 24 horas se borra ({@link LimpiezaArchivos}).
 *
 * <p>Tampoco limita cuántas subidas se piden: si las puede pedir alguien sin cuenta, el límite lo pone quien llama.
 *
 * <p>Los errores son {@link ResponseStatusException} con un mensaje para el usuario: 400 archivo no válido, 404 subida
 * desconocida o de otro dueño, 409 estado que no toca, 503 almacenamiento sin configurar o caído.
 */
@Service
public class ArchivosService {

    static final int TAMANO_MAXIMO = 5 * 1024 * 1024;
    static final Duration DURACION_SUBIDA = Duration.ofMinutes(5);
    static final Duration DURACION_LECTURA = Duration.ofMinutes(5);
    static final Duration PLAZO_CONFIRMAR = Duration.ofHours(1);
    static final Duration PLAZO_VINCULAR = Duration.ofHours(24);

    static final String NO_DISPONIBLE = "El servicio de imágenes no está disponible en este momento. Inténtalo más tarde.";
    static final String FORMATO_NO_ADMITIDO = "Solo se admiten imágenes JPG, PNG o WebP";
    static final String HEIC_NO_ADMITIDO = "Las fotos HEIC (el formato habitual del iPhone) no se admiten. Guárdala como JPG, "
            + "PNG o WebP y vuelve a subirla";
    static final String DEMASIADO_GRANDE = "La imagen no puede pesar más de 5 MB";
    static final String VACIA = "La imagen está vacía";
    static final String CONTENIDO_DISTINTO = "El archivo no es una imagen válida o no coincide con el tipo y el tamaño "
            + "indicados. Vuelve a subirla";
    static final String NO_ENCONTRADA = "No encontramos esa subida";
    static final String SIN_SUBIR = "La imagen todavía no se ha subido";
    static final String VENCIDA = "La subida venció. Vuelve a subir la imagen";
    static final String EN_CURSO = "La imagen ya se está comprobando. Si no termina, vuelve a subirla";
    static final String YA_USADA = "Esta subida ya no se puede usar. Vuelve a subir la imagen";

    private static final Logger log = LoggerFactory.getLogger(ArchivosService.class);

    private final AlmacenS3 almacen;
    private final SubidaArchivoRepository subidas;
    private final TransactionTemplate transaccion;
    private final Clock reloj;

    @Autowired
    ArchivosService(AlmacenS3 almacen, SubidaArchivoRepository subidas, PlatformTransactionManager transacciones) {
        this(almacen, subidas, transacciones, Clock.systemUTC());
    }

    ArchivosService(AlmacenS3 almacen, SubidaArchivoRepository subidas, PlatformTransactionManager transacciones,
                    Clock reloj) {
        this.almacen = almacen;
        this.subidas = subidas;
        this.transaccion = new TransactionTemplate(transacciones);
        this.reloj = reloj;
    }

    /** False si faltan las variables del almacenamiento: todo lo demás responde 503. */
    public boolean configurado() {
        return almacen.configurado();
    }

    /**
     * Autoriza una subida. El tipo y el tamaño declarados se validan y van en la firma de la URL, pero el archivo no se da
     * por bueno hasta {@link #confirmar}.
     */
    public SubidaAutorizada pedirSubida(TipoArchivo tipo, UUID dueno, String tipoContenido, long tamano) {
        exigirConfigurado();
        FormatoImagen formato = FormatoImagen.declarado(tipoContenido).orElseThrow(() -> error(HttpStatus.BAD_REQUEST,
                FormatoImagen.esTipoHeic(tipoContenido) ? HEIC_NO_ADMITIDO : FORMATO_NO_ADMITIDO));
        if (tamano <= 0) {
            throw error(HttpStatus.BAD_REQUEST, VACIA);
        }
        if (tamano > TAMANO_MAXIMO) {
            throw error(HttpStatus.BAD_REQUEST, DEMASIADO_GRANDE);
        }
        Instant ahora = reloj.instant();
        SubidaArchivo subida = SubidaArchivo.pedida(tipo, dueno, formato, (int) tamano, ahora, ahora.plus(PLAZO_VINCULAR));
        String url = almacen.firmarSubida(subida.getClaveTemporal(), formato, tamano, DURACION_SUBIDA);
        subidas.save(subida);
        return new SubidaAutorizada(subida.getId(), url, "PUT", Map.of("Content-Type", formato.tipoContenido()),
                ahora.plus(DURACION_SUBIDA));
    }

    /**
     * Comprueba el archivo subido (tamaño y contenido reales) y lo copia a su clave definitiva. Si no es válido, lo borra.
     * Repetirla tras un éxito no hace nada, para poder reintentar si falló lo que venía después.
     */
    @Transactional(propagation = Propagation.NEVER)
    public void confirmar(UUID id, TipoArchivo tipo, UUID dueno) {
        exigirConfigurado();
        SubidaArchivo subida = transaccion.execute(t -> tomar(id, tipo, dueno));
        if (subida.getEstado() == EstadoSubida.CONFIRMADA) {
            return;
        }
        // Si algo falla sin que el archivo sea el culpable, se puede volver a confirmar.
        EstadoSubida resultado = EstadoSubida.PEDIDA;
        try {
            enAlmacen("comprobar una imagen", () -> comprobarYCopiar(subida));
            resultado = EstadoSubida.CONFIRMADA;
        } catch (ArchivoNoValidoException e) {
            resultado = EstadoSubida.RECHAZADA;
            throw error(HttpStatus.BAD_REQUEST, e.getMessage());
        } finally {
            EstadoSubida estado = resultado;
            transaccion.executeWithoutResult(t -> subidas.buscarParaActualizar(id, tipo, dueno)
                    .filter(s -> s.getEstado() == EstadoSubida.COMPROBANDO)
                    .ifPresent(s -> s.pasarA(estado)));
            if (estado != EstadoSubida.PEDIDA) {
                borrarTemporal(subida);
            }
        }
        log.info("Imagen {} {} confirmada", tipo, id);
    }

    /**
     * Da por usada una subida confirmada y devuelve su clave definitiva, para guardarla en la misma transacción. Si la
     * transacción se revierte, la subida sigue confirmada y se puede volver a intentar.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String vincular(UUID id, TipoArchivo tipo, UUID dueno) {
        SubidaArchivo subida = subidas.buscarParaActualizar(id, tipo, dueno)
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, NO_ENCONTRADA));
        if (subida.getEstado() != EstadoSubida.CONFIRMADA || !subida.getBorrarDesde().isAfter(reloj.instant())) {
            throw error(HttpStatus.CONFLICT, YA_USADA);
        }
        subida.pasarA(EstadoSubida.VINCULADA);
        return subida.getClaveDefinitiva();
    }

    /**
     * Encarga borrar un archivo que deja de usarse, en la transacción que quita o reemplaza su clave. También hace falta antes
     * de borrar la fila que la guarda: después, nada recordaría que el archivo existe.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void descartar(TipoArchivo tipo, String clave) {
        exigirClave(tipo, clave);
        subidas.save(SubidaArchivo.descartada(tipo, clave, reloj.instant()));
    }

    /** URL para ver un archivo durante unos minutos. Antes, comprobar el permiso: ver la descripción de la clase. */
    public EnlaceLectura enlaceLectura(TipoArchivo tipo, String clave) {
        exigirConfigurado();
        exigirClave(tipo, clave);
        return new EnlaceLectura(almacen.firmarLectura(tipo, clave, DURACION_LECTURA), reloj.instant().plus(DURACION_LECTURA));
    }

    /**
     * Borra ya un archivo definitivo; si no existe, no hace nada. Es para las purgas, que quitan la clave de la base
     * después. Al reemplazar un archivo, usar {@link #descartar}.
     */
    @Transactional(propagation = Propagation.NEVER)
    public void borrar(TipoArchivo tipo, String clave) {
        exigirConfigurado();
        exigirClave(tipo, clave);
        enAlmacen("borrar una imagen", () -> almacen.borrar(clave));
    }

    private SubidaArchivo tomar(UUID id, TipoArchivo tipo, UUID dueno) {
        SubidaArchivo subida = subidas.buscarParaActualizar(id, tipo, dueno)
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, NO_ENCONTRADA));
        switch (subida.getEstado()) {
            case PEDIDA -> {
                if (!subida.getCreadaEn().plus(PLAZO_CONFIRMAR).isAfter(reloj.instant())) {
                    throw error(HttpStatus.CONFLICT, VENCIDA);
                }
                subida.pasarA(EstadoSubida.COMPROBANDO);
            }
            case CONFIRMADA -> { }
            case COMPROBANDO -> throw error(HttpStatus.CONFLICT, EN_CURSO);
            case RECHAZADA, VINCULADA, DESCARTADA -> throw error(HttpStatus.CONFLICT, YA_USADA);
        }
        return subida;
    }

    /**
     * La URL de subida puede seguir viva: entre una llamada y la siguiente podrían cambiar el archivo. Por eso se lee y se
     * copia solo si sigue siendo el del ETag del principio.
     */
    private void comprobarYCopiar(SubidaArchivo subida) {
        Objeto objeto = almacen.buscar(subida.getClaveTemporal())
                .orElseThrow(() -> error(HttpStatus.CONFLICT, SIN_SUBIR));
        if (objeto.tamano() > TAMANO_MAXIMO) {
            throw new ArchivoNoValidoException(DEMASIADO_GRANDE);
        }
        if (objeto.tamano() != subida.getTamano()) {
            throw new ArchivoNoValidoException(CONTENIDO_DISTINTO);
        }
        try {
            byte[] inicio = almacen.leerInicio(subida.getClaveTemporal(), objeto.etag(), FormatoImagen.BYTES_FIRMA);
            if (FormatoImagen.detectar(inicio).filter(f -> f == subida.getFormato()).isEmpty()) {
                throw new ArchivoNoValidoException(
                        FormatoImagen.pareceHeic(inicio) ? HEIC_NO_ADMITIDO : CONTENIDO_DISTINTO);
            }
            almacen.copiar(subida.getClaveTemporal(), objeto.etag(), subida.getClaveDefinitiva(), subida.getFormato());
        } catch (ObjetoCambiadoException e) {
            throw new ArchivoNoValidoException(CONTENIDO_DISTINTO);
        }
    }

    /** Si falla no pasa nada: la limpieza vuelve a borrarlo. */
    private void borrarTemporal(SubidaArchivo subida) {
        try {
            almacen.borrar(subida.getClaveTemporal());
        } catch (AlmacenNoDisponibleException e) {
            log.warn("No se pudo borrar el archivo temporal de la subida {}: {}", subida.getId(), e.getMessage());
        }
    }

    private void enAlmacen(String accion, Runnable operacion) {
        try {
            operacion.run();
        } catch (AlmacenNoDisponibleException e) {
            log.error("El almacenamiento falló al {}: {}", accion, e.getMessage());
            throw error(HttpStatus.SERVICE_UNAVAILABLE, NO_DISPONIBLE);
        }
    }

    private void exigirConfigurado() {
        if (!almacen.configurado()) {
            log.error("Se intentó usar una imagen, pero faltan las variables ARCHIVOS_S3_*");
            throw error(HttpStatus.SERVICE_UNAVAILABLE, NO_DISPONIBLE);
        }
    }

    /** Una clave de otro tipo es un error de programación: por ejemplo, una captura servida como foto. */
    private static void exigirClave(TipoArchivo tipo, String clave) {
        if (clave == null || !clave.startsWith(tipo.prefijo())
                || !clave.substring(tipo.prefijo().length()).matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.(jpg|png|webp)")) {
            throw new IllegalArgumentException("La clave no es de un archivo " + tipo);
        }
    }

    private static ResponseStatusException error(HttpStatus estado, String mensaje) {
        return new ResponseStatusException(estado, mensaje);
    }

    private static final class ArchivoNoValidoException extends RuntimeException {

        private ArchivoNoValidoException(String mensaje) {
            super(mensaje);
        }
    }
}
