package com.barberia.auditoria;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Inserción y consulta: la tabla {@code auditoria} no se modifica ni se borra desde la aplicación
 * (además lo impide el trigger {@code tg_auditoria_solo_insercion}, migraciones V7 y V8). La única
 * forma de borrar es la purga de retención de la base ({@link #purgarAntiguos()}).
 */
interface RegistroAuditoriaRepository extends Repository<RegistroAuditoria, Long>, BusquedaAuditoria {

    RegistroAuditoria save(RegistroAuditoria registro);

    /** Borra los registros de más de 12 meses con la función de la base (V8). Devuelve cuántos borró. */
    @Query(value = "SELECT purgar_auditoria()", nativeQuery = true)
    long purgarAntiguos();
}
