package com.barberia.seguridad;

import com.barberia.clientes.Cliente;
import com.barberia.clientes.ClienteRepository;
import com.barberia.seguridad.AuthDtos.LoginRequest;
import com.barberia.seguridad.AuthDtos.RegistroRequest;
import com.barberia.seguridad.AuthDtos.SesionResponse;
import com.barberia.seguridad.AuthDtos.UsuarioResponse;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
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
    private final ClienteRepository clientes;
    private final PasswordEncoder encoder;
    private final TokenService tokens;
    /** Para comparar contra algo aunque el correo no exista y no revelar cuáles existen por el tiempo de respuesta. */
    private final String hashFicticio;

    public CuentaService(UsuarioRepository usuarios, ClienteRepository clientes,
                         PasswordEncoder encoder, TokenService tokens) {
        this.usuarios = usuarios;
        this.clientes = clientes;
        this.encoder = encoder;
        this.tokens = tokens;
        this.hashFicticio = encoder.encode(UUID.randomUUID().toString());
    }

    @Transactional(readOnly = true)
    public SesionResponse iniciarSesion(LoginRequest req) {
        Usuario usuario = usuarios.findByEmailIgnoreCase(normalizar(req.email())).orElse(null);
        String hash = usuario != null && usuario.getHashContrasena() != null ? usuario.getHashContrasena() : hashFicticio;
        boolean coincide = encoder.matches(req.contrasena(), hash);
        if (usuario == null || !coincide || usuario.getHashContrasena() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, CREDENCIALES_INVALIDAS);
        }
        if (!usuario.puedeIniciarSesion()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La cuenta está desactivada");
        }
        return sesion(usuario);
    }

    /**
     * Crea la cuenta de un cliente. Si ya reservó como invitado con ese correo,
     * su ficha de cliente (y sus visitas) pasan a la nueva cuenta.
     */
    @Transactional
    public SesionResponse registrarCliente(RegistroRequest req) {
        String email = normalizar(req.email());
        if (usuarios.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe una cuenta con ese correo");
        }
        Usuario usuario = usuarios.save(new Usuario(email, encoder.encode(req.contrasena()), Rol.CLIENTE));

        Cliente cliente = clientes.findByEmailIgnoreCase(email).orElseGet(() -> new Cliente(email));
        if (cliente.getUsuarioId() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe una cuenta con ese correo");
        }
        cliente.vincularCuenta(usuario.getId(), req.nombre().trim(), req.telefono(), req.fechaNacimiento(),
                Instant.now(), req.aceptaMarketing());
        clientes.save(cliente);
        return sesion(usuario);
    }

    @Transactional(readOnly = true)
    public UsuarioResponse obtener(UUID id) {
        return usuarios.findById(id)
                .filter(Usuario::isActivo)
                .map(UsuarioResponse::de)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private SesionResponse sesion(Usuario usuario) {
        TokenService.TokenEmitido token = tokens.emitir(usuario);
        return new SesionResponse(token.valor(), token.expiraEn(), UsuarioResponse.de(usuario));
    }

    private static String normalizar(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
