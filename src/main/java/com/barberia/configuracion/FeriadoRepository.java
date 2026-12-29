package com.barberia.configuracion;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface FeriadoRepository extends JpaRepository<Feriado, UUID> {

    List<Feriado> findBySedeIdAndFechaGreaterThanEqualOrderByFecha(UUID sedeId, LocalDate desde);

    List<Feriado> findBySedeIdAndFechaBetweenOrderByFecha(UUID sedeId, LocalDate desde, LocalDate hasta);

    boolean existsBySedeIdAndFecha(UUID sedeId, LocalDate fecha);
}
