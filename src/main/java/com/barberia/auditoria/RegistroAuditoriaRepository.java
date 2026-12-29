package com.barberia.auditoria;

import org.springframework.data.repository.Repository;

/**
 * Solo inserción: la tabla {@code auditoria} no se modifica ni se borra desde la aplicación
 * (además lo impide el trigger {@code tg_auditoria_solo_insercion}, migración V7).
 */
interface RegistroAuditoriaRepository extends Repository<RegistroAuditoria, Long> {

    RegistroAuditoria save(RegistroAuditoria registro);
}
