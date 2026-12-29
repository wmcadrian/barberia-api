package com.barberia.auditoria;

/**
 * Marca los valores que se pueden guardar en la auditoría ({@code valor_anterior} y {@code valor_nuevo}).
 *
 * Solo deben implementarla records hechos para la auditoría, con únicamente los campos que hace falta
 * conservar del cambio. Nunca entidades JPA ni DTOs de la API, y nunca datos personales de clientes
 * (correo, teléfono, fecha de nacimiento...; Ley 29733): la auditoría se guarda 12 meses y no se corrige.
 * {@code AuditoriaArquitecturaTest} lo comprueba.
 */
public interface ValorAuditable {
}
