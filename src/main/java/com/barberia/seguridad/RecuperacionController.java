package com.barberia.seguridad;

import com.barberia.seguridad.AuthDtos.MensajeResponse;
import com.barberia.seguridad.AuthDtos.RestablecerContrasenaRequest;
import com.barberia.seguridad.AuthDtos.SolicitarRecuperacionRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** F1-05: pedir un enlace para restablecer la contraseña y usarlo. */
@RestController
public class RecuperacionController {

    private final RecuperacionService recuperacion;
    private final CookieRefresco cookie;

    public RecuperacionController(RecuperacionService recuperacion, CookieRefresco cookie) {
        this.recuperacion = recuperacion;
        this.cookie = cookie;
    }

    /** Siempre 202 con el mismo mensaje, exista o no la cuenta. */
    @PostMapping("/api/publico/auth/recuperar-contrasena")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MensajeResponse solicitar(@Valid @RequestBody SolicitarRecuperacionRequest req, HttpServletRequest peticion) {
        recuperacion.solicitar(req.email(), peticion.getRemoteAddr());
        return new MensajeResponse(RecuperacionService.MENSAJE_SOLICITUD);
    }

    /**
     * Cambia la contraseña y cierra todas las sesiones del usuario. 204 sin iniciar sesión;
     * además borra la cookie de refresco de este navegador (ya no sirve).
     */
    @PostMapping("/api/publico/auth/restablecer-contrasena")
    public ResponseEntity<Void> restablecer(@Valid @RequestBody RestablecerContrasenaRequest req,
                                            HttpServletRequest peticion) {
        recuperacion.restablecer(req, peticion.getRemoteAddr());
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie.borrar().toString())
                .build();
    }
}
