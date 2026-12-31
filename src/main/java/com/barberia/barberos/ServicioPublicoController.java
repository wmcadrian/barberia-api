package com.barberia.barberos;

import com.barberia.barberos.ServicioDtos.ServicioPublicoResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** F2-01: servicios para elegir al reservar, sin sesión (los invitados también reservan). */
@RestController
public class ServicioPublicoController {

    private final ServicioService servicios;

    public ServicioPublicoController(ServicioService servicios) {
        this.servicios = servicios;
    }

    @GetMapping("/api/publico/servicios")
    public List<ServicioPublicoResponse> ofrecidos() {
        return servicios.ofrecidos();
    }
}
