package com.barberia.seguridad;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Solo para las pruebas de F1-04: un endpoint por prefijo protegido. */
@RestController
class RutasDePruebaController {

    @GetMapping("/api/admin/prueba")
    String admin() {
        return "ok";
    }

    @GetMapping("/api/barbero/prueba")
    String barbero() {
        return "ok";
    }

    @GetMapping("/api/cliente/prueba")
    String cliente() {
        return "ok";
    }
}
