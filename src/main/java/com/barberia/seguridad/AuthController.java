package com.barberia.seguridad;

import com.barberia.seguridad.AuthDtos.LoginRequest;
import com.barberia.seguridad.AuthDtos.RegistroRequest;
import com.barberia.seguridad.AuthDtos.SesionResponse;
import com.barberia.seguridad.AuthDtos.UsuarioResponse;
import com.barberia.seguridad.SesionService.SesionEmitida;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * F1-03: login, registro, renovación y cierre de sesión.
 * El access token va en el JSON; el refresh token solo en la cookie httpOnly.
 */
@RestController
public class AuthController {

    private final CuentaService cuentas;
    private final SesionService sesiones;
    private final CookieRefresco cookie;

    public AuthController(CuentaService cuentas, SesionService sesiones, CookieRefresco cookie) {
        this.cuentas = cuentas;
        this.sesiones = sesiones;
        this.cookie = cookie;
    }

    @PostMapping("/api/publico/auth/login")
    public ResponseEntity<SesionResponse> login(@Valid @RequestBody LoginRequest req, HttpServletRequest peticion) {
        return conCookie(HttpStatus.OK, cuentas.iniciarSesion(req, peticion.getRemoteAddr()));
    }

    @PostMapping("/api/publico/auth/registro")
    public ResponseEntity<SesionResponse> registro(@Valid @RequestBody RegistroRequest req, HttpServletRequest peticion) {
        return conCookie(HttpStatus.CREATED, cuentas.registrarCliente(req, peticion.getRemoteAddr()));
    }

    /** Lee el refresh token de la cookie, lo rota y devuelve un access token nuevo. */
    @PostMapping("/api/publico/auth/renovar")
    public ResponseEntity<SesionResponse> renovar(HttpServletRequest peticion) {
        return conCookie(HttpStatus.OK, sesiones.renovar(cookie.leer(peticion)));
    }

    /** Revoca la sesión del refresh token y borra la cookie. Siempre 204. */
    @PostMapping("/api/publico/auth/salir")
    public ResponseEntity<Void> salir(HttpServletRequest peticion) {
        sesiones.cerrar(cookie.leer(peticion));
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie.borrar().toString())
                .build();
    }

    /** Datos del usuario de la sesión actual. */
    @GetMapping("/api/yo")
    public UsuarioResponse yo(@AuthenticationPrincipal Jwt jwt) {
        return cuentas.obtener(UUID.fromString(jwt.getSubject()));
    }

    /**
     * Refresh token inválido: 401 y se borra la cookie para que el navegador no la siga enviando
     * (salvo en el periodo de gracia, donde el navegador ya puede tener la cookie nueva).
     */
    @ExceptionHandler(SesionInvalidaException.class)
    ResponseEntity<ProblemDetail> sesionInvalida(SesionInvalidaException ex) {
        ResponseEntity.BodyBuilder respuesta = ResponseEntity.status(ex.getStatusCode());
        if (ex.isBorrarCookie()) {
            respuesta.header(HttpHeaders.SET_COOKIE, cookie.borrar().toString());
        }
        return respuesta.body(ex.getBody());
    }

    private ResponseEntity<SesionResponse> conCookie(HttpStatus estado, SesionEmitida sesion) {
        return ResponseEntity.status(estado)
                .header(HttpHeaders.SET_COOKIE, cookie.crear(sesion.refresco(), sesion.refrescoVenceEn()).toString())
                .body(sesion.respuesta());
    }
}
