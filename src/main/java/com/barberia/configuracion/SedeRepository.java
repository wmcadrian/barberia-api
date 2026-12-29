package com.barberia.configuracion;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface SedeRepository extends JpaRepository<Sede, UUID> {

    /** La sede única (índice ux_sede_unica). */
    @Query("select s from Sede s")
    Optional<Sede> unica();

    /**
     * Con bloqueo de fila: los cambios de configuración (reglas, horario, feriados) se hacen de
     * uno en uno, y cada registro de auditoría ve el valor anterior real.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Sede s")
    Optional<Sede> unicaParaActualizar();
}
