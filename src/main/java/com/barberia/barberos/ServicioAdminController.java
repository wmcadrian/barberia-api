package com.barberia.barberos;

import com.barberia.barberos.ServicioDtos.ServicioRequest;
import com.barberia.barberos.ServicioDtos.ServicioResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** F2-01: el admin gestiona los servicios (solo rol ADMIN, por la ruta). No se borran: se desactivan. */
@RestController
@RequestMapping("/api/admin/servicios")
public class ServicioAdminController {

    private final ServicioAdminService servicios;

    public ServicioAdminController(ServicioAdminService servicios) {
        this.servicios = servicios;
    }

    @GetMapping
    public List<ServicioResponse> listar() {
        return servicios.listar();
    }

    @GetMapping("/{id}")
    public ServicioResponse ver(@PathVariable UUID id) {
        return servicios.ver(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ServicioResponse crear(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ServicioRequest req) {
        return servicios.crear(usuario(jwt), req);
    }

    @PutMapping("/{id}")
    public ServicioResponse cambiar(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                    @Valid @RequestBody ServicioRequest req) {
        return servicios.cambiar(usuario(jwt), id, req);
    }

    @PostMapping("/{id}/activar")
    public ServicioResponse activar(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return servicios.activar(usuario(jwt), id);
    }

    @PostMapping("/{id}/desactivar")
    public ServicioResponse desactivar(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return servicios.desactivar(usuario(jwt), id);
    }

    private static UUID usuario(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
