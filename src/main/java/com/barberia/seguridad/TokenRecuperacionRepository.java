package com.barberia.seguridad;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TokenRecuperacionRepository extends JpaRepository<TokenRecuperacion, UUID> {

    /** Con bloqueo de fila: dos usos simultáneos del mismo enlace no pueden pasar los dos. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TokenRecuperacion t where t.hash = :hash")
    Optional<TokenRecuperacion> buscarParaActualizar(@Param("hash") String hash);

    /** Invalida los enlaces del usuario que aún no se usaron ni se invalidaron. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update TokenRecuperacion t set t.invalidadoEn = :ahora "
            + "where t.usuarioId = :usuarioId and t.usadoEn is null and t.invalidadoEn is null")
    int invalidarVigentes(@Param("usuarioId") UUID usuarioId, @Param("ahora") Instant ahora);

    /** Borra los enlaces vencidos (usados o no): ya no sirven para nada. */
    @Modifying
    @Query("delete from TokenRecuperacion t where t.venceEn < :ahora")
    int borrarVencidos(@Param("ahora") Instant ahora);
}
