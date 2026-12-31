package com.barberia.barberos;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface ServicioRepository extends JpaRepository<Servicio, UUID> {

    /** Todos, con sus barberos (una sola consulta), por nombre. */
    @Query("select s from Servicio s left join fetch s.barberos order by lower(s.nombre)")
    List<Servicio> todosConBarberos();

    /** Los activos que realiza al menos un barbero, con sus barberos, por nombre. */
    @Query("select s from Servicio s join fetch s.barberos where s.activo = true order by lower(s.nombre)")
    List<Servicio> activosConBarberos();

    /**
     * Con bloqueo de fila: los cambios de un mismo servicio van de uno en uno, y cada registro de
     * auditoría ve el valor anterior real.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Servicio s where s.id = :id")
    Optional<Servicio> paraActualizar(UUID id);

    /** Misma comparación que el índice ux_servicio_nombre ({@code nombre} ya sin espacios sobrantes). */
    @Query("select s from Servicio s where lower(s.nombre) = lower(:nombre)")
    Optional<Servicio> porNombre(String nombre);
}
