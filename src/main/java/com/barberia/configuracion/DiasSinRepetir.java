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
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** La lista de días del horario no puede repetir un día de la semana (un solo tramo por día). */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = DiasSinRepetir.Validador.class)
@interface DiasSinRepetir {

    String message() default "no puede repetir un día de la semana";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<DiasSinRepetir, List<DiaHorario>> {

        @Override
        public boolean isValid(List<DiaHorario> dias, ConstraintValidatorContext contexto) {
            if (dias == null) {
                return true;
            }
            var vistos = new HashSet<Integer>();
            return dias.stream()
                    .filter(Objects::nonNull)
                    .map(DiaHorario::diaSemana)
                    .filter(Objects::nonNull)
                    .allMatch(vistos::add);
        }
    }
}
