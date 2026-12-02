package com.controlefinanceiro.api.presentation.dto;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.RetentionPolicy.RUNTIME;
import static java.nio.charset.StandardCharsets.UTF_8;

@Target(FIELD)
@Retention(RUNTIME)
@Constraint(validatedBy = LimiteBytesUtf8.Validador.class)
public @interface LimiteBytesUtf8 {
    int max();
    String message() default "O valor deve ter no máximo {max} bytes em UTF-8.";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<LimiteBytesUtf8, String> {
        private int max;

        @Override
        public void initialize(LimiteBytesUtf8 limite) {
            max = limite.max();
        }

        @Override
        public boolean isValid(String valor, ConstraintValidatorContext contexto) {
            return valor == null || (valor.length() <= max && valor.getBytes(UTF_8).length <= max);
        }
    }
}
