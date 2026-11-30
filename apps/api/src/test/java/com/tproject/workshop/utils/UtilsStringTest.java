package com.tproject.workshop.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UtilsStringTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
            delimiter = '|',
            value = {
                "317.814.770-51|31781477051",
                "12.ABC.345/01DE-35|12ABC34501DE35",
                "12abc34501de35|12ABC34501DE35",
                "  12 abc 345 01de 35  |12ABC34501DE35",
                "11222333000181|11222333000181"
            })
    void shouldNormalizeDocument_whenValueHasMaskOrLowercase(String value, String expected) {
        assertThat(UtilsString.normalizeDocument(value)).isEqualTo(expected);
    }

    @Test
    void shouldReturnNull_whenNormalizingNull() {
        assertThat(UtilsString.normalizeDocument(null)).isNull();
    }

    @Test
    void shouldReturnEmpty_whenNormalizingBlankValue() {
        assertThat(UtilsString.normalizeDocument("")).isEmpty();
        assertThat(UtilsString.normalizeDocument(" .-/ ")).isEmpty();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
            delimiter = '|',
            value = {
                "31781477051|317.814.770-51",
                "317.814.770-51|317.814.770-51",
                "11222333000181|11.222.333/0001-81",
                "12ABC34501DE35|12.ABC.345/01DE-35",
                "12abc34501de35|12.ABC.345/01DE-35"
            })
    void shouldFormatDocument_whenValueMatchesCpfOrCnpj(String value, String expected) {
        assertThat(UtilsString.formatDocument(value)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"123", "123456789012345", "12ABC34501DE3", "texto qualquer"})
    void shouldReturnTheOriginalValue_whenDocumentDoesNotMatchCpfOrCnpj(String value) {
        assertThat(UtilsString.formatDocument(value)).isEqualTo(value);
    }

    @Test
    void shouldReturnEmpty_whenValueIsNull() {
        assertThat(UtilsString.emptyIfNull(null)).isEmpty();
        assertThat(UtilsString.emptyIfNull("masculino")).isEqualTo("masculino");
    }
}
