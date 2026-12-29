package com.barberia.configuracion;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface HorarioAperturaRepository extends JpaRepository<HorarioApertura, UUID> {

    List<HorarioApertura> findBySedeIdOrderByDiaSemana(UUID sedeId);
}
