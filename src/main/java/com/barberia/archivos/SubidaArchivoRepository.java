package com.barberia.archivos;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

interface SubidaArchivoRepository extends JpaRepository<SubidaArchivo, UUID> {

    /** Valor de Hibernate para {@code FOR UPDATE SKIP LOCKED}. */
    String SALTAR_BLOQUEADOS = "-2";

    /** Con los tres datos: quien no es el dueño recibe lo mismo que si no existiera. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SubidaArchivo s where s.id = :id and s.tipo = :tipo and s.dueno = :dueno")
    Optional<SubidaArchivo> buscarParaActualizar(@Param("id") UUID id, @Param("tipo") TipoArchivo tipo,
                                                 @Param("dueno") UUID dueno);

    /**
     * Las que toca borrar, por orden de id y a partir de {@code despuesDe}: así las que fallan no se repiten en la misma
     * pasada. El bloqueo solo sirve para saltar las que otra transacción esté vinculando en ese momento.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SALTAR_BLOQUEADOS))
    @Query("select s from SubidaArchivo s where s.borrarDesde <= :limite and s.id > :despuesDe order by s.id")
    List<SubidaArchivo> buscarParaBorrar(@Param("limite") Instant limite, @Param("despuesDe") UUID despuesDe, Limit lote);
}
