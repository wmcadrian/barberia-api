package com.barberia.auditoria;

import com.barberia.ZonaNegocio;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;

/**
 * Fecha de un filtro de auditoría: entre hoy (en Lima) menos 13 meses y mañana, ambos inclusive.
 * Los registros se conservan 12 meses, así que fuera de ese rango no hay nada que buscar; además
 * evita fechas extremas (p. ej. {@code +999999999-12-31}) que desbordarían al pasarlas a instante.
 * Null es válido (sin filtro).
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = FechaDeAuditoria.Validador.class)
@interface FechaDeAuditoria {

    int MESES_ATRAS = 13;

    String message() default "debe estar entre hace 13 meses y mañana";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<FechaDeAuditoria, LocalDate> {

        @Override
        public boolean isValid(LocalDate fecha, ConstraintValidatorContext contexto) {
            if (fecha == null) {
                return true;
            }
            LocalDate hoy = LocalDate.now(ZonaNegocio.ZONA);
            return !fecha.isBefore(hoy.minusMonths(MESES_ATRAS)) && !fecha.isAfter(hoy.plusDays(1));
        }
    }
}
