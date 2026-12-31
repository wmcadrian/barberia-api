package com.barberia.barberos;

import com.barberia.barberos.ServicioDtos.ServicioPublicoResponse;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** F2-01: servicios que se pueden reservar en línea. */
@Service
public class ServicioService {

    private final ServicioRepository servicios;

    public ServicioService(ServicioRepository servicios) {
        this.servicios = servicios;
    }

    /** Los que se ofrecen al reservar (ver {@link Servicio#motivoNoSeOfrece()}), por nombre. */
    @Transactional(readOnly = true)
    public List<ServicioPublicoResponse> ofrecidos() {
        return servicios.activosConBarberos().stream()
                .filter(s -> s.motivoNoSeOfrece().isEmpty())
                .map(ServicioPublicoResponse::de)
                .toList();
    }
}
