package com.barberia.configuracion;

import com.barberia.configuracion.ConfiguracionDtos.ConfiguracionPublicaResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * F1-06: lo que el frontend de reservas necesita saber del negocio, sin sesión (los invitados
 * también reservan): reglas públicas, horario semanal y feriados dentro del rango reservable.
 */
@RestController
public class ConfiguracionPublicaController {

    private final ConfiguracionService configuracion;

    public ConfiguracionPublicaController(ConfiguracionService configuracion) {
        this.configuracion = configuracion;
    }

    @GetMapping("/api/publico/configuracion")
    public ConfiguracionPublicaResponse configuracion() {
        return configuracion.publica();
    }
}
