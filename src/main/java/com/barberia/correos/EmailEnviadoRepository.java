package com.barberia.correos;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

interface EmailEnviadoRepository extends JpaRepository<EmailEnviado, UUID> {

    /** Valor de Hibernate para {@code FOR UPDATE SKIP LOCKED}. */
    String SALTAR_BLOQUEADOS = "-2";

    /**
     * Pudo gastar cupo de Brevo. No, si nunca se intentó o si el único intento fue un rechazo definitivo. Con más
     * intentos hay duda (uno sin respuesta pudo salir) y sí cuenta.
     */
    String GASTA_CUPO = "(e.estado <> com.barberia.correos.EstadoCorreo.FALLIDO or e.intentos > 1 "
            + "or (e.intentos = 1 and (e.error is null or e.error not like '" + EnvioPendientes.RECHAZADO + "%')))";

    /** Los que toca enviar ya. Salta los que otro trabajador está tomando en este momento. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SALTAR_BLOQUEADOS))
    @Query("select e from EmailEnviado e where e.estado = com.barberia.correos.EstadoCorreo.PENDIENTE "
            + "and e.proximoIntentoEn <= :ahora and e.venceEn > :ahora and e.intentos < :maxIntentos "
            + "order by e.proximoIntentoEn, e.creadoEn")
    List<EmailEnviado> buscarParaEnviar(@Param("ahora") Instant ahora, @Param("maxIntentos") int maxIntentos, Limit limite);

    /** Los que ya no se enviarán: vencidos, o interrumpidos (caída de la API) en su último intento. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SALTAR_BLOQUEADOS))
    @Query("select e from EmailEnviado e where e.estado = com.barberia.correos.EstadoCorreo.PENDIENTE "
            + "and (e.venceEn <= :ahora or (e.intentos >= :maxIntentos and e.proximoIntentoEn <= :ahora))")
    List<EmailEnviado> buscarSinSalida(@Param("ahora") Instant ahora, @Param("maxIntentos") int maxIntentos, Limit limite);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from EmailEnviado e where e.id = :id")
    Optional<EmailEnviado> buscarParaActualizar(@Param("id") UUID id);

    /**
     * Sin clearAutomatically: desconectaría también las entidades de quien llama, y sus cambios posteriores no se
     * guardarían.
     */
    @Modifying(flushAutomatically = true)
    @Query("update EmailEnviado e set e.estado = com.barberia.correos.EstadoCorreo.FALLIDO, e.contenido = null, "
            + "e.error = :motivo where e.estado = com.barberia.correos.EstadoCorreo.PENDIENTE "
            + "and e.tipo = :tipo and lower(e.destinatario) = lower(:destinatario)")
    int descartarPendientes(@Param("tipo") TipoCorreo tipo, @Param("destinatario") String destinatario,
                            @Param("motivo") String motivo);

    /** Ver {@link EnvioCorreos#contarDesde(TipoCorreo, Instant)}. */
    @Query("select count(e) from EmailEnviado e where e.tipo = :tipo and e.creadoEn > :desde "
            + "and " + GASTA_CUPO)
    long contar(@Param("tipo") TipoCorreo tipo, @Param("desde") Instant desde);

    @Query("select count(e) from EmailEnviado e where e.tipo = :tipo and e.creadoEn > :desde "
            + "and " + GASTA_CUPO
            + " and lower(e.destinatario) = lower(:destinatario)")
    long contar(@Param("tipo") TipoCorreo tipo, @Param("destinatario") String destinatario, @Param("desde") Instant desde);

    @Modifying
    @Query("delete from EmailEnviado e where e.creadoEn < :limite")
    int borrarAnterioresA(@Param("limite") Instant limite);
}
