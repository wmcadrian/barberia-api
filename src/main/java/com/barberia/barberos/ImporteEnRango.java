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

/**
 * Importe que cabe en {@code numeric(8,2)} (null se acepta: usar con @NotNull). En lugar de {@code @Digits}, que
 * da por bueno {@code 1e2147483647}: al contar los dígitos enteros desborda el int.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ImporteEnRango.Validador.class)
@interface ImporteEnRango {

    String message() default "debe tener como máximo 6 dígitos enteros y 2 decimales";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<ImporteEnRango, BigDecimal> {

        private static final BigDecimal TOPE = new BigDecimal("1000000");

        @Override
        public boolean isValid(BigDecimal valor, ConstraintValidatorContext contexto) {
            // Primero el tamaño: quitar ceros a un exponente enorme también podría desbordar.
            return valor == null || (valor.abs().compareTo(TOPE) < 0 && valor.stripTrailingZeros().scale() <= 2);
        }
    }
}
