package com.tproject.workshop.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validates a CPF or a CNPJ in the same field, including the alphanumeric CNPJ (Receita Federal, IN
 * RFB 2.229/2024). The value is normalized to {@code [0-9A-Z]} before validation; {@code null} and
 * blank values pass so {@code @NotBlank} stays responsible for presence.
 */
@Documented
@Constraint(validatedBy = CpfCnpjValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface CpfCnpj {

    String message() default "Número de CPF ou CNPJ inválido";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
