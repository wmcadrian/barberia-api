package com.barberia.configuracion;

import com.barberia.configuracion.ConfiguracionDtos.DiaHorario;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * En un día del horario, {@code cierra} debe ser posterior a {@code abre}. El error se marca en el
 * campo {@code cierra}. Si alguna hora falta o tiene mal formato, lo reportan sus propias validaciones.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = CierraDespuesDeAbre.Validador.class)
@interface CierraDespuesDeAbre {

    String message() default "debe ser posterior a la hora de apertura";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<CierraDespuesDeAbre, DiaHorario> {

        @Override
        public boolean isValid(DiaHorario dia, ConstraintValidatorContext contexto) {
            if (dia == null) {
                return true;
            }
            var abre = ConfiguracionDtos.hora(dia.abre());
            var cierra = ConfiguracionDtos.hora(dia.cierra());
            if (abre == null || cierra == null || cierra.isAfter(abre)) {
                return true;
            }
            contexto.disableDefaultConstraintViolation();
            contexto.buildConstraintViolationWithTemplate(contexto.getDefaultConstraintMessageTemplate())
                    .addPropertyNode("cierra")
                    .addConstraintViolation();
            return false;
        }
    }
}
