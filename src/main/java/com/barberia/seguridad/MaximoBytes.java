package com.barberia.seguridad;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

/**
 * El texto no puede ocupar más de {@code value} bytes en UTF-8. BCrypt solo admite 72 bytes,
 * y una contraseña de 72 caracteres con tildes o ñ los supera.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = MaximoBytes.Validador.class)
public @interface MaximoBytes {

    int value();

    String message() default "es demasiado larga: máximo {value} bytes (las letras con tilde y la ñ cuentan doble)";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<MaximoBytes, CharSequence> {

        private int maximo;

        @Override
        public void initialize(MaximoBytes anotacion) {
            this.maximo = anotacion.value();
        }

        @Override
        public boolean isValid(CharSequence valor, ConstraintValidatorContext contexto) {
            return valor == null || valor.toString().getBytes(StandardCharsets.UTF_8).length <= maximo;
        }
    }
}
