package com.barberia;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RestController;

/** Solo para las pruebas de ManejadorErrores: un endpoint con binding de parámetros. */
@RestController
class ErroresDePruebaController {

    record Filtro(@Min(1) Integer pagina) {
    }

    @GetMapping("/api/publico/prueba-errores")
    String filtrar(@Valid @ModelAttribute Filtro filtro) {
        return "ok";
    }
}
