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

public interface TokenRefrescoRepository extends JpaRepository<TokenRefresco, UUID> {

    /** Con bloqueo de fila: dos renovaciones simultáneas con el mismo token no pueden pasar las dos. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TokenRefresco t where t.hash = :hash")
    Optional<TokenRefresco> buscarParaActualizar(@Param("hash") String hash);

    Optional<TokenRefresco> findByHash(String hash);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update TokenRefresco t set t.revocadoEn = :ahora where t.usuarioId = :usuarioId and t.revocadoEn is null")
    int revocarDelUsuario(@Param("usuarioId") UUID usuarioId, @Param("ahora") Instant ahora);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update TokenRefresco t set t.revocadoEn = :ahora where t.familia = :familia and t.revocadoEn is null")
    int revocarFamilia(@Param("familia") UUID familia, @Param("ahora") Instant ahora);

    /**
     * Borra los vencidos y los revocados antes de {@code revocadosAntesDe}. Los usados por
     * rotación se conservan hasta que vencen, para seguir detectando su reutilización.
     */
    @Modifying
    @Query("delete from TokenRefresco t where t.venceEn < :ahora "
            + "or (t.revocadoEn is not null and t.revocadoEn < :revocadosAntesDe)")
    int borrarCaducados(@Param("ahora") Instant ahora, @Param("revocadosAntesDe") Instant revocadosAntesDe);
}
