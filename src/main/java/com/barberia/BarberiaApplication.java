package com.barberia;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Punto de entrada del backend.
 *
 * Monolito modular: cada paquete de primer nivel bajo com.barberia es un módulo
 * (citas, pagos, barberos, clientes, correos, archivos, configuracion, auditoria, seguridad).
 * Un módulo solo expone lo que está en su raíz; los subpaquetes "internal" no se
 * usan desde otros módulos.
 */
@SpringBootApplication
@EnableScheduling
public class BarberiaApplication {

    public static void main(String[] args) {
        SpringApplication.run(BarberiaApplication.class, args);
    }
}
