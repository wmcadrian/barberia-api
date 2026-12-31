package com.barberia.barberos;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.math.BigDecimal;

/** Minutos que puede durar un servicio: de 5 a 240, en múltiplos de 5 (null se acepta: usar con @NotNull). */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = DuracionServicio.Validador.class)
@interface DuracionServicio {

    int MINIMO = 5;
    int MAXIMO = 240;
    int PASO = 5;

    String message() default "debe ser de " + MINIMO + " a " + MAXIMO + " minutos, de " + PASO + " en " + PASO;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<DuracionServicio, BigDecimal> {

        @Override
        public boolean isValid(BigDecimal valor, ConstraintValidatorContext contexto) {
            return valor == null || (valor.compareTo(BigDecimal.valueOf(MINIMO)) >= 0
                    && valor.compareTo(BigDecimal.valueOf(MAXIMO)) <= 0
                    && valor.remainder(BigDecimal.valueOf(PASO)).signum() == 0);
        }
    }
}
