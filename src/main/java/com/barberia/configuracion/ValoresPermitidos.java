package com.barberia.configuracion;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Arrays;

/** El número debe ser uno de {@code valores} (null se acepta: usar con @NotNull). */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ValoresPermitidos.Validador.class)
@interface ValoresPermitidos {

    int[] valores();

    String message();

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<ValoresPermitidos, Integer> {

        private int[] valores;

        @Override
        public void initialize(ValoresPermitidos anotacion) {
            this.valores = anotacion.valores();
        }

        @Override
        public boolean isValid(Integer valor, ConstraintValidatorContext contexto) {
            return valor == null || Arrays.stream(valores).anyMatch(v -> v == valor);
        }
    }
}
