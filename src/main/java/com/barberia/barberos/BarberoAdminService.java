package com.barberia.barberos;

import com.barberia.barberos.ServicioDtos.BarberoResumen;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lista de barberos para el admin. F2-01 solo necesita elegirlos en un servicio; su gestión es F2-02. */
@Service
public class BarberoAdminService {

    private final BarberoRepository barberos;

    public BarberoAdminService(BarberoRepository barberos) {
        this.barberos = barberos;
    }

    /** Todos, también los inactivos, por nombre. Sin datos de Yape. */
    @Transactional(readOnly = true)
    public List<BarberoResumen> listar() {
        return barberos.todosPorNombre().stream().map(BarberoResumen::de).toList();
    }
}
