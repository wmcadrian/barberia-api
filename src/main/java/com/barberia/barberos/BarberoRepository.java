package com.barberia.barberos;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface BarberoRepository extends JpaRepository<Barbero, UUID> {

    @Query("select b from Barbero b order by lower(b.nombre), b.id")
    List<Barbero> todosPorNombre();
}
