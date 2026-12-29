package com.barberia.clientes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lo que otros módulos pueden pedir sobre los clientes. */
@Service
public class ClienteService {

    private final ClienteRepository clientes;

    public ClienteService(ClienteRepository clientes) {
        this.clientes = clientes;
    }

    /**
     * Crea la ficha propia de una cuenta recién registrada. Aunque exista una ficha de invitado
     * con el mismo correo, no se une ni se copia nada de ella: el correo aún no está verificado.
     */
    @Transactional
    public void crearFichaDeCuenta(UUID usuarioId, String email, String nombre, String telefono,
                                   LocalDate fechaNacimiento, boolean aceptaMarketing) {
        clientes.saveAndFlush(new Cliente(usuarioId, email, nombre, telefono, fechaNacimiento, Instant.now(),
                aceptaMarketing));
    }

    /** Nombre de la ficha de cliente vinculada a esa cuenta, si la tiene. */
    @Transactional(readOnly = true)
    public Optional<String> nombreDeCuenta(UUID usuarioId) {
        return clientes.findByUsuarioId(usuarioId).map(Cliente::getNombre);
    }
}
