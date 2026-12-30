package com.barberia.auditoria;

import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

/**
 * Implementación con Criteria: solo se añaden las condiciones de los filtros presentes (un
 * {@code :param IS NULL} con un parámetro nulo no tiene tipo en PostgreSQL). Los valores van
 * siempre como parámetros, nunca concatenados.
 */
class BusquedaAuditoriaImpl implements BusquedaAuditoria {

    private final EntityManager em;

    BusquedaAuditoriaImpl(EntityManager em) {
        this.em = em;
    }

    @Override
    public Page<RegistroAuditoria> buscar(String entidad, String entidadId, UUID usuarioId, AccionAuditoria accion,
                                          Instant desde, Instant hasta, Pageable pagina) {
        CriteriaBuilder cb = em.getCriteriaBuilder();

        CriteriaQuery<RegistroAuditoria> consulta = cb.createQuery(RegistroAuditoria.class);
        Root<RegistroAuditoria> r = consulta.from(RegistroAuditoria.class);
        consulta.select(r)
                .where(condiciones(cb, r, entidad, entidadId, usuarioId, accion, desde, hasta))
                .orderBy(cb.desc(r.get("creadoEn")), cb.desc(r.get("id")));
        List<RegistroAuditoria> contenido = em.createQuery(consulta)
                .setFirstResult(Math.toIntExact(pagina.getOffset()))
                .setMaxResults(pagina.getPageSize())
                .getResultList();

        CriteriaQuery<Long> conteo = cb.createQuery(Long.class);
        Root<RegistroAuditoria> c = conteo.from(RegistroAuditoria.class);
        conteo.select(cb.count(c)).where(condiciones(cb, c, entidad, entidadId, usuarioId, accion, desde, hasta));
        long total = em.createQuery(conteo).getSingleResult();

        return new PageImpl<>(contenido, pagina, total);
    }

    private static Predicate[] condiciones(CriteriaBuilder cb, Root<RegistroAuditoria> r, String entidad,
                                           String entidadId, UUID usuarioId, AccionAuditoria accion,
                                           Instant desde, Instant hasta) {
        List<Predicate> lista = new ArrayList<>();
        if (entidad != null) {
            lista.add(cb.equal(r.get("entidad"), entidad));
        }
        if (entidadId != null) {
            lista.add(cb.equal(r.get("entidadId"), entidadId));
        }
        if (usuarioId != null) {
            lista.add(cb.equal(r.get("usuarioId"), usuarioId));
        }
        if (accion != null) {
            lista.add(cb.equal(r.get("accion"), accion));
        }
        if (desde != null) {
            lista.add(cb.greaterThanOrEqualTo(r.<Instant>get("creadoEn"), desde));
        }
        if (hasta != null) {
            lista.add(cb.lessThan(r.<Instant>get("creadoEn"), hasta));
        }
        return lista.toArray(Predicate[]::new);
    }
}
