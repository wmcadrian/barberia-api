package com.barberia.auditoria;

import com.barberia.auditoria.AuditoriaDtos.FiltroAuditoria;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** En el filtro de auditoría, {@code hasta} no puede ser anterior a {@code desde}. El error se marca en {@code hasta}. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = HastaNoAntesDeDesde.Validador.class)
@interface HastaNoAntesDeDesde {

    String message() default "no puede ser anterior a la fecha desde";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<HastaNoAntesDeDesde, FiltroAuditoria> {

        @Override
        public boolean isValid(FiltroAuditoria filtro, ConstraintValidatorContext contexto) {
            if (filtro == null || filtro.desde() == null || filtro.hasta() == null
                    || !filtro.hasta().isBefore(filtro.desde())) {
                return true;
            }
            contexto.disableDefaultConstraintViolation();
            contexto.buildConstraintViolationWithTemplate(contexto.getDefaultConstraintMessageTemplate())
                    .addPropertyNode("hasta")
                    .addConstraintViolation();
            return false;
        }
    }
}
