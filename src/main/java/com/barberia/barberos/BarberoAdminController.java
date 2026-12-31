package com.barberia.barberos;

import com.barberia.barberos.ServicioDtos.BarberoResumen;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Barberos para el admin (solo rol ADMIN, por la ruta). Crear y editar llega con F2-02. */
@RestController
@RequestMapping("/api/admin/barberos")
public class BarberoAdminController {

    private final BarberoAdminService barberos;

    public BarberoAdminController(BarberoAdminService barberos) {
        this.barberos = barberos;
    }

    @GetMapping
    public List<BarberoResumen> listar() {
        return barberos.listar();
    }
}
