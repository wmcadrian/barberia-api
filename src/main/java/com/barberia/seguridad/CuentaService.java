package com.barberia.seguridad;

import com.barberia.clientes.ClienteService;
import com.barberia.seguridad.AuthDtos.LoginRequest;
import com.barberia.seguridad.AuthDtos.RegistroRequest;
import com.barberia.seguridad.AuthDtos.UsuarioResponse;
import com.barberia.seguridad.SesionService.SesionEmitida;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** F1-03: registro de clientes e inicio de sesión. */
@Service
public class CuentaService {

    static final String CREDENCIALES_INVALIDAS = "Correo o contraseña incorrectos";

    private final UsuarioRepository usuarios;
    private final PasswordEncoder encoder;
    private final SesionService sesiones;
    private final LimiteIntentosLogin limite;
    private final LimiteRegistros limiteRegistros;
    private final ClienteService fichas;
    /** Para comparar contra algo aunque el correo no exista y no revelar cuáles existen por el tiempo de respuesta. */
    private final String hashFicticio;

    public CuentaService(UsuarioRepository usuarios, PasswordEncoder encoder,
                         SesionService sesiones, LimiteIntentosLogin limite, LimiteRegistros limiteRegistros,
                         ClienteService fichas) {
        this.usuarios = usuarios;
        this.encoder = encoder;
        this.sesiones = sesiones;
        this.limite = limite;
        this.limiteRegistros = limiteRegistros;
        this.fichas = fichas;
        this.hashFicticio = encoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Login con límite de intentos (pareja correo+IP, correo e IP). El intento se cuenta antes
     * de BCrypt; mientras el límite está superado se responde 429 aunque la contraseña sea
     * correcta, con el mismo mensaje exista o no el correo. Una cuenta desactivada recibe el
     * mismo 401 genérico que una contraseña incorrecta y su intento cuenta como fallo.
     */
    @Transactional
    public SesionEmitida iniciarSesion(LoginRequest req, String ip) {
        String email = normalizar(req.email());
        Instant reserva = limite.reservar(email, ip);

        Usuario usuario = usuarios.findByEmailIgnoreCase(email).orElse(null);
        String hash = usuario != null && usuario.getHashContrasena() != null ? usuario.getHashContrasena() : hashFicticio;
        boolean coincide = encoder.matches(req.contrasena(), hash);
        if (usuario == null || !coincide || !usuario.puedeIniciarSesion()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, CREDENCIALES_INVALIDAS);
        }
        limite.exito(email, ip, reserva);
        return sesiones.iniciar(usuario);
    }

    /**
     * Crea la cuenta de un cliente, con su propia ficha, y abre su sesión. Limitado por IP.
     * Si existe una ficha de invitado con ese correo, no se toca: unirla exige verificar el
     * correo (otra historia).
     */
    @Transactional
    public SesionEmitida registrarCliente(RegistroRequest req, String ip) {
        limiteRegistros.reservar(ip);
        String email = normalizar(req.email());
        if (usuarios.existsByEmailIgnoreCase(email)) {
            throw correoRepetido();
        }
        Usuario usuario;
        try {
            // Flush inmediato: si otro registro con el mismo correo ganó la carrera, el índice único lo detecta aquí.
            usuario = usuarios.saveAndFlush(new Usuario(email, encoder.encode(req.contrasena()), Rol.CLIENTE));
        } catch (DataIntegrityViolationException e) {
            throw correoRepetido();
        }
        fichas.crearFichaDeCuenta(usuario.getId(), email, req.nombre().trim(), req.telefono(),
                req.fechaNacimiento(), req.aceptaMarketing());
        return sesiones.iniciar(usuario);
    }

    private static ResponseStatusException correoRepetido() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe una cuenta con ese correo");
    }

    @Transactional(readOnly = true)
    public UsuarioResponse obtener(UUID id) {
        return usuarios.findById(id)
                .filter(Usuario::isActivo)
                .map(u -> UsuarioResponse.de(u, fichas.nombreDeCuenta(u.getId()).orElse(null)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    /**
     * F1-06: nombre con el que el usuario aparece en la auditoría: el de su ficha de cliente o, si no
     * tiene, una etiqueta de su rol ("Administrador", "Barbero", "Cliente"). Nunca el correo ni otro
     * dato de contacto. (Cuando exista el módulo de barberos, se podrá usar el nombre de su ficha.)
     */
    @Transactional(readOnly = true)
    public String nombreVisible(UUID usuarioId) {
        return usuarios.findById(usuarioId)
                .map(u -> fichas.nombreDeCuenta(u.getId()).orElseGet(() -> etiquetaDeRol(u)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private static String etiquetaDeRol(Usuario usuario) {
        if (usuario.getRoles().contains(Rol.ADMIN)) {
            return "Administrador";
        }
        if (usuario.getRoles().contains(Rol.BARBERO)) {
            return "Barbero";
        }
        return "Cliente";
    }

    private static String normalizar(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
