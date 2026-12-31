package com.barberia.seguridad;

import com.barberia.correos.ContenidoCorreo;
import com.barberia.correos.CorreoSaliente;
import com.barberia.correos.EnvioCorreos;
import com.barberia.correos.TipoCorreo;
import com.barberia.seguridad.AuthDtos.RestablecerContrasenaRequest;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * F1-05: recuperar la contraseña con un enlace por correo. El mismo flujo para clientes,
 * barberos y admins.
 *
 * - Pedir el enlace responde siempre lo mismo, exista o no la cuenta: el trabajo (buscar la
 *   cuenta, crear el enlace, encolar el correo) se hace en {@link ColaRecuperacion}, después de
 *   responder, para que tampoco el tiempo de respuesta lo revele.
 * - El correo se encola en la misma transacción que crea el enlace (F1-09), vence con él, y se descarta
 *   si aún no ha salido cuando el enlace deja de valer (se pide otro o se cambia la contraseña).
 * - Solo reciben enlace las cuentas activas y con contraseña (un barbero que aún no aceptó su
 *   invitación no la tiene).
 * - El enlace lleva un token aleatorio de 256 bits; en la base solo queda su hash SHA-256.
 *   Vence a los 30 minutos, es de un solo uso, y pedir uno nuevo invalida los anteriores.
 * - Al restablecer se cierran al momento todas las sesiones: se revocan los refresh tokens y sube
 *   la versión de credenciales, con lo que los access tokens ya emitidos dejan de valer
 *   ({@link VersionCredenciales}). Se reinician los fallos de login del correo. No se inicia
 *   sesión: el usuario entra con la nueva contraseña.
 */
@Service
public class RecuperacionService {

    static final Duration DURACION_ENLACE = Duration.ofMinutes(30);
    static final String RUTA_FRONTEND = "/restablecer-contrasena";
    static final String MENSAJE_SOLICITUD = "Si el correo pertenece a una cuenta, te enviamos un enlace para "
            + "restablecer tu contraseña. Revisa tu bandeja de entrada y la carpeta de spam.";
    static final String ENLACE_INVALIDO = "El enlace para restablecer la contraseña no es válido o ya venció. "
            + "Solicita uno nuevo.";
    static final String ASUNTO = "Restablece tu contraseña";

    private static final Logger log = LoggerFactory.getLogger(RecuperacionService.class);

    private final UsuarioRepository usuarios;
    private final TokenRecuperacionRepository enlaces;
    private final SesionService sesiones;
    private final PasswordEncoder encoder;
    private final LimiteRecuperacion limite;
    private final LimiteIntentosLogin limiteLogin;
    private final VersionCredenciales versiones;
    private final ColaRecuperacion cola;
    private final TopeDiarioRecuperacion tope;
    private final EnvioCorreos correos;
    private final TransactionTemplate transaccion;
    private final String urlEnlace;

    public RecuperacionService(UsuarioRepository usuarios, TokenRecuperacionRepository enlaces, SesionService sesiones,
                               PasswordEncoder encoder, LimiteRecuperacion limite, LimiteIntentosLogin limiteLogin,
                               VersionCredenciales versiones, ColaRecuperacion cola, TopeDiarioRecuperacion tope,
                               EnvioCorreos correos, PlatformTransactionManager transacciones,
                               @Value("${barberia.frontend.url:}") String urlFrontend, Environment entorno) {
        this.usuarios = usuarios;
        this.enlaces = enlaces;
        this.sesiones = sesiones;
        this.encoder = encoder;
        this.limite = limite;
        this.limiteLogin = limiteLogin;
        this.versiones = versiones;
        this.cola = cola;
        this.tope = tope;
        this.correos = correos;
        this.transaccion = new TransactionTemplate(transacciones);
        this.urlEnlace = validarUrlFrontend(urlFrontend, entorno) + RUTA_FRONTEND + "#token=";
    }

    /**
     * Pide un enlace. Solo puede fallar por datos inválidos (400) o por el límite por IP (429), y
     * ninguno de los dos depende de que la cuenta exista. Si se supera el límite por correo o el
     * global, no se hace nada y se responde igual.
     */
    public void solicitar(String email, String ip) {
        String normalizado = email.trim().toLowerCase(Locale.ROOT);
        if (limite.reservarSolicitud(normalizado, ip)) {
            cola.ejecutar(TipoCorreo.RECUPERAR_CONTRASENA, () -> procesarSolicitud(normalizado));
        }
    }

    /** En la cola: crea el enlace (si la cuenta puede usarlo) y encola su correo, todo o nada. */
    void procesarSolicitud(String email) {
        transaccion.executeWithoutResult(estado -> crearEnlace(email));
    }

    private void crearEnlace(String email) {
        Usuario usuario = usuarios.findByEmailIgnoreCase(email)
                .filter(Usuario::puedeIniciarSesion)
                .orElse(null);
        // Al superar el tope diario no se toca nada: el último enlace enviado sigue valiendo.
        if (usuario == null || !tope.permite(usuario.getId(), usuario.getEmail())) {
            return;
        }
        Instant ahora = Instant.now();
        enlaces.invalidarVigentes(usuario.getId(), ahora);
        correos.descartarPendientes(TipoCorreo.RECUPERAR_CONTRASENA, usuario.getEmail());
        String token = TokenOpaco.generar();
        enlaces.save(new TokenRecuperacion(usuario.getId(), TokenOpaco.hash(token), ahora, DURACION_ENLACE));
        correos.enviar(new CorreoSaliente(TipoCorreo.RECUPERAR_CONTRASENA, usuario.getEmail(), ASUNTO,
                contenidoCorreo(urlEnlace + token)).conVencimiento(ahora.plus(DURACION_ENLACE)));
        log.info("Enlace para restablecer la contraseña creado para el usuario {}", usuario.getId());
    }

    /**
     * Cambia la contraseña con el token del enlace y lo marca como usado. Token desconocido,
     * vencido, usado o invalidado (o cuenta desactivada): 400 con el mismo mensaje.
     */
    @Transactional
    public void restablecer(RestablecerContrasenaRequest req, String ip) {
        limite.reservarRestablecer(ip);
        Instant ahora = Instant.now();
        TokenRecuperacion enlace = enlaces.buscarParaActualizar(TokenOpaco.hash(req.token()))
                .filter(t -> t.sePuedeUsar(ahora))
                .orElseThrow(RecuperacionService::enlaceInvalido);
        Usuario usuario = usuarios.buscarParaActualizar(enlace.getUsuarioId())
                .filter(Usuario::puedeIniciarSesion)
                .orElseThrow(RecuperacionService::enlaceInvalido);

        // Sube la versión de credenciales: los access tokens y refresh tokens anteriores dejan de
        // valer, también los que emita un login o una renovación simultáneos (ver SesionService).
        usuario.cambiarContrasena(encoder.encode(req.contrasena()));
        enlace.marcarUsado(ahora);
        int revocadas = sesiones.revocarTodas(usuario.getId());
        versiones.invalidar(usuario.getId());
        correos.descartarPendientes(TipoCorreo.RECUPERAR_CONTRASENA, usuario.getEmail());
        String email = usuario.getEmail().toLowerCase(Locale.ROOT);
        alConfirmar(() -> limiteLogin.reiniciarCorreo(email));
        log.info("Contraseña restablecida para el usuario {}; {} refresh tokens revocados", usuario.getId(), revocadas);
    }

    /** Ejecuta la acción solo si la transacción actual se confirma. */
    private static void alConfirmar(Runnable accion) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                accion.run();
            }
        });
    }

    private static ResponseStatusException enlaceInvalido() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, ENLACE_INVALIDO);
    }

    private static ContenidoCorreo contenidoCorreo(String enlace) {
        return ContenidoCorreo.titulado(ASUNTO)
                .parrafo("Hola:")
                .parrafo("Recibimos una solicitud para restablecer la contraseña de tu cuenta en la barbería.\n"
                        + "Para elegir una nueva, abre este enlace (vence en 30 minutos y solo se puede usar una vez):")
                .boton("Restablecer contraseña", enlace)
                .nota("Si no fuiste tú, ignora este correo: tu contraseña no cambiará.");
    }

    /** Debe ser una URL absoluta, sin fragmento ni consulta; https fuera del perfil dev. */
    static String validarUrlFrontend(String url, Environment entorno) {
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("Falta FRONTEND_URL (barberia.frontend.url): la URL del frontend, "
                    + "por ejemplo https://app.midominio.pe. Se usa en los enlaces de los correos.");
        }
        String limpia = url.trim();
        while (limpia.endsWith("/")) {
            limpia = limpia.substring(0, limpia.length() - 1);
        }
        URI uri;
        try {
            uri = new URI(limpia);
        } catch (URISyntaxException e) {
            throw new IllegalStateException("FRONTEND_URL (barberia.frontend.url) no es una URL válida");
        }
        boolean esHttps = "https".equalsIgnoreCase(uri.getScheme());
        boolean esHttpEnDev = "http".equalsIgnoreCase(uri.getScheme()) && entorno.matchesProfiles("dev");
        if (!(esHttps || esHttpEnDev) || uri.getHost() == null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalStateException("FRONTEND_URL (barberia.frontend.url) debe ser una URL https absoluta, "
                    + "sin consulta ni fragmento (http solo con el perfil dev)");
        }
        return limpia;
    }
}
