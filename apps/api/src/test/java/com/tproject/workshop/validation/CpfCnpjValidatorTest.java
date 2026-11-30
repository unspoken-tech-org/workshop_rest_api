package com.tproject.workshop.validation;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CpfCnpjValidatorTest {

    private static final String DEFAULT_MESSAGE = "Número de CPF ou CNPJ inválido";

    private Validator validator;

    @BeforeEach
    void setUp() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
            delimiter = '|',
            value = {
                "52998224725|CPF",
                "529.982.247-25|CPF",
                "31781477051|CPF",
                "11222333000181|CNPJ",
                "11.222.333/0001-81|CNPJ",
                "12ABC34501DE35|CNPJ",
                "12.ABC.345/01DE-35|CNPJ",
                "12abc34501de35|CNPJ",
                "12.abc.345/01de-35|CNPJ"
            })
    void shouldAcceptValidDocument_whenValueIsGiven(String document, String expectedType) {
        assertThat(violationsOf(document)).isEmpty();
        assertThat(CpfCnpjValidator.isCpf(document)).isEqualTo("CPF".equals(expectedType));
        assertThat(CpfCnpjValidator.isCnpj(document)).isEqualTo("CNPJ".equals(expectedType));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
            strings = {
                "52998224724", // CPF with the wrong second check digit
                "5299822472", // 10 digits
                "529982247251", // 12 digits
                "11111111111", // every CPF digit equal
                "00000000000",
                "11222333000182", // numeric CNPJ with the wrong check digit
                "12ABC34501DE36", // alphanumeric CNPJ with the wrong check digit
                "12ABC34501DE3A", // letter in a check digit
                "12ABC34501DE3", // 13 positions
                "12ABC34501DE355", // 15 positions
                "00000000000000", // every CNPJ character equal
                "AAAAAAAAAAAAAA",
                "12abc34501de3a" // invalid check digit even after upper casing
            })
    void shouldRejectInvalidDocument_whenCheckDigitsDoNotMatch(String document) {
        assertThat(CpfCnpjValidator.isCpf(document)).isFalse();
        assertThat(CpfCnpjValidator.isCnpj(document)).isFalse();

        Set<ConstraintViolation<DocumentForm>> violations = violationsOf(document);

        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage()).isEqualTo(DEFAULT_MESSAGE);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", ".", "-", "/"})
    void shouldAcceptAbsentValue_whenHandleIsResponsibleForPresence(String document) {
        assertThat(violationsOf(document)).isEmpty();
    }

    private Set<ConstraintViolation<DocumentForm>> violationsOf(String document) {
        return validator.validate(new DocumentForm(document));
    }

    private record DocumentForm(@CpfCnpj String document) {}
}
