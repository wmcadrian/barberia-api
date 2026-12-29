package com.barberia.seguridad;

import com.barberia.clientes.ClienteService;
import com.barberia.seguridad.AuthDtos.SesionResponse;
import com.barberia.seguridad.AuthDtos.UsuarioResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * F1-03: sesiones con access token corto (JWT) y refresh token rotativo.
 *
 * - El refresh token es un valor aleatorio opaco; en la base solo queda su hash SHA-256.
 * - Cada renovación marca el token como usado y emite otro de la misma familia (sesión).
 * - La sesión tiene un vencimiento absoluto desde el login (30 días): rotar no lo extiende.
 * - Si llega un token ya usado por rotación hace más que el periodo de gracia (reutilización:
 *   posible robo), se revocan todas las sesiones del usuario.
 * - Si llega un token revocado que nunca se rotó (p. ej. tras "salir"), solo se responde 401
 *   y se borra la cookie: no indica robo y no se revoca nada más.
 * - Si llega un token usado por rotación hace menos que el periodo de gracia (dos renovaciones
 *   casi simultáneas), solo se responde 401, sin revocar ni borrar la cookie.
 * - F1-05: cada refresh token guarda la versión de credenciales del usuario; si la contraseña
 *   se restableció después de crearlo, ya no renueva (401 y se borra la cookie).
 */
@Service
public class SesionService {

    private static final Logger log = LoggerFactory.getLogger(SesionService.class);

    private final TokenRefrescoRepository refrescos;
    private final UsuarioRepository usuarios;
    private final TokenService tokens;
    private final ClienteService fichas;
    private final Duration duracionRefresco;
    private final Duration duracionMaximaSesion;
    private final Duration gracia;

    public SesionService(TokenRefrescoRepository refrescos, UsuarioRepository usuarios, TokenService tokens,
                         ClienteService fichas,
                         @Value("${barberia.refresco.duracion}") Duration duracionRefresco,
                         @Value("${barberia.refresco.duracion-maxima-sesion}") Duration duracionMaximaSesion,
                         @Value("${barberia.refresco.gracia}") Duration gracia) {
        if (duracionMaximaSesion.compareTo(duracionRefresco) < 0) {
            throw new IllegalStateException("barberia.refresco.duracion-maxima-sesion no puede ser menor que barberia.refresco.duracion");
        }
        this.refrescos = refrescos;
        this.usuarios = usuarios;
        this.tokens = tokens;
        this.fichas = fichas;
        this.duracionRefresco = duracionRefresco;
        this.duracionMaximaSesion = duracionMaximaSesion;
        this.gracia = gracia;
    }

    /** Abre una sesión nueva (login o registro). */
    @Transactional
    public SesionEmitida iniciar(Usuario usuario) {
        Instant ahora = Instant.now();
        return emitir(usuario, UUID.randomUUID(), ahora, ahora.plus(duracionMaximaSesion));
    }

    /** Cambia un refresh token vigente por un access token nuevo y otro refresh token. */
    @Transactional(noRollbackFor = SesionInvalidaException.class)
    public SesionEmitida renovar(String valor) {
        if (valor == null || valor.isBlank()) {
            throw new SesionInvalidaException();
        }
        Instant ahora = Instant.now();
        TokenRefresco actual = refrescos.buscarParaActualizar(hash(valor))
                .orElseThrow(SesionInvalidaException::new);

        if (actual.usadoDentroDeLaGracia(ahora, gracia)) {
            throw new SesionInvalidaException(false);
        }
        if (actual.fueUsado()) {
            int revocados = refrescos.revocarDelUsuario(actual.getUsuarioId(), ahora);
            log.warn("Reutilización de refresh token del usuario {}: se revocaron {} tokens", actual.getUsuarioId(), revocados);
            throw new SesionInvalidaException();
        }
        if (actual.fueRevocado()) {
            // Revocado sin haberse rotado (p. ej. tras "salir"): sesión cerrada, nada más que revocar.
            throw new SesionInvalidaException();
        }
        if (actual.vencio(ahora)) {
            throw new SesionInvalidaException();
        }
        Usuario usuario = usuarios.findById(actual.getUsuarioId())
                .filter(Usuario::puedeIniciarSesion)
                .orElse(null);
        if (usuario == null || actual.deOtraVersionDeCredenciales(usuario.getVersionCredenciales())) {
            // Cuenta desactivada o contraseña restablecida después de crear este token (F1-05).
            // Cubre también la carrera con restablecer: un token emitido por un login o una
            // renovación simultáneos lleva la versión anterior y aquí deja de servir.
            refrescos.revocarFamilia(actual.getFamilia(), ahora);
            throw new SesionInvalidaException();
        }
        actual.marcarUsado(ahora);
        return emitir(usuario, actual.getFamilia(), ahora, actual.getSesionVenceEn());
    }

    /** Cierra la sesión del refresh token (toda su familia). No falla si el token no existe. */
    @Transactional
    public void cerrar(String valor) {
        if (valor == null || valor.isBlank()) {
            return;
        }
        refrescos.findByHash(hash(valor))
                .ifPresent(t -> refrescos.revocarFamilia(t.getFamilia(), Instant.now()));
    }

    /** Revoca todas las sesiones del usuario (p. ej. al restablecer la contraseña, F1-05). */
    @Transactional
    public int revocarTodas(UUID usuarioId) {
        return refrescos.revocarDelUsuario(usuarioId, Instant.now());
    }

    private SesionEmitida emitir(Usuario usuario, UUID familia, Instant ahora, Instant sesionVenceEn) {
        String valor = generarValor();
        TokenRefresco nuevo = refrescos.save(
                new TokenRefresco(usuario.getId(), usuario.getVersionCredenciales(), familia, hash(valor), ahora,
                        duracionRefresco, sesionVenceEn));
        TokenService.TokenEmitido acceso = tokens.emitir(usuario);
        String nombre = fichas.nombreDeCuenta(usuario.getId()).orElse(null);
        SesionResponse respuesta = new SesionResponse(acceso.valor(), acceso.expiraEn(), UsuarioResponse.de(usuario, nombre));
        return new SesionEmitida(respuesta, valor, nuevo.getVenceEn());
    }

    private static String generarValor() {
        return TokenOpaco.generar();
    }

    static String hash(String valor) {
        return TokenOpaco.hash(valor);
    }

    /** Lo que devuelve login, registro y renovación: el JSON y el refresh token para la cookie. */
    public record SesionEmitida(SesionResponse respuesta, String refresco, Instant refrescoVenceEn) {
    }
}
