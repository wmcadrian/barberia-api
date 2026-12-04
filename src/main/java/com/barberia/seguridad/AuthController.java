package com.barberia.seguridad;

import com.barberia.seguridad.AuthDtos.LoginRequest;
import com.barberia.seguridad.AuthDtos.RegistroRequest;
import com.barberia.seguridad.AuthDtos.SesionResponse;
import com.barberia.seguridad.AuthDtos.UsuarioResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    private final CuentaService cuentas;

    public AuthController(CuentaService cuentas) {
        this.cuentas = cuentas;
    }

    @PostMapping("/api/publico/auth/login")
    public SesionResponse login(@Valid @RequestBody LoginRequest req) {
        return cuentas.iniciarSesion(req);
    }

    @PostMapping("/api/publico/auth/registro")
    @ResponseStatus(HttpStatus.CREATED)
    public SesionResponse registro(@Valid @RequestBody RegistroRequest req) {
        return cuentas.registrarCliente(req);
    }

    /** Datos del usuario de la sesión actual. */
    @GetMapping("/api/yo")
    public UsuarioResponse yo(@AuthenticationPrincipal Jwt jwt) {
        return cuentas.obtener(UUID.fromString(jwt.getSubject()));
    }
}
