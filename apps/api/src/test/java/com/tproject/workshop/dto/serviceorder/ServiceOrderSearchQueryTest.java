package com.tproject.workshop.dto.serviceorder;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ServiceOrderSearchQueryTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void shouldLookUpNothing_whenTermIsBlank(String q) {
        assertThat(ServiceOrderSearchQuery.parse(q)).isEqualTo(ServiceOrderSearchQuery.NONE);
    }

    @ParameterizedTest
    @CsvSource({"AP-12,12", "ap12,12", "ap 12,12", "' AP-0012 ',12"})
    void shouldFindDevice_whenTermIsDeviceCode(String q, int id) {
        assertThat(ServiceOrderSearchQuery.parse(q))
                .isEqualTo(new ServiceOrderSearchQuery(null, id, null, null, null, null));
    }

    @ParameterizedTest
    @CsvSource({
        "OS-1423,1423",
        "os1423,1423",
        "os 1423,1423",
        "#1423,1423",
        "1423,1423",
        "0001,1",
        "9999999,9999999"
    })
    void shouldFindOrder_whenTermIsOrderCodeOrUpToSevenDigits(String q, int id) {
        assertThat(ServiceOrderSearchQuery.parse(q))
                .isEqualTo(new ServiceOrderSearchQuery(id, null, null, null, null, null));
    }

    @ParameterizedTest
    @CsvSource({"87654321,87654321", "98765-4321,987654321", "9 8765 4321,987654321"})
    void shouldFindPhoneEnding_whenTermHasEightOrNineDigits(String q, String suffix) {
        assertThat(ServiceOrderSearchQuery.parse(q))
                .isEqualTo(new ServiceOrderSearchQuery(null, null, suffix, null, null, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1133334444", "(11) 3333-4444"})
    void shouldFindWholePhone_whenTermHasTenDigits(String q) {
        assertThat(ServiceOrderSearchQuery.parse(q))
                .isEqualTo(new ServiceOrderSearchQuery(null, null, null, "1133334444", null, null));
    }

    @ParameterizedTest
    @CsvSource({
        "11987654321,11987654321",
        "'(11) 98765-4321',11987654321",
        "317.814.770-51,31781477051"
    })
    void shouldFindWholePhoneOrCpf_whenTermHasElevenDigits(String q, String digits) {
        assertThat(ServiceOrderSearchQuery.parse(q))
                .isEqualTo(new ServiceOrderSearchQuery(null, null, null, digits, digits, null));
    }

    @ParameterizedTest
    @CsvSource({
        "11.222.333/0001-81,11222333000181",
        "12.abc.345/01de-35,12ABC34501DE35",
        "12ABC34501DE35,12ABC34501DE35"
    })
    void shouldFindCnpj_whenTermIsValidCnpj(String q, String document) {
        assertThat(ServiceOrderSearchQuery.parse(q))
                .isEqualTo(new ServiceOrderSearchQuery(null, null, null, null, document, null));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Rita",
                "samsung celular",
                "SN-LOTEF-001",
                "g24",
                "rita 0003",
                "AP-",
                "551198765432",
                "11.222.333/0001-80"
            })
    void shouldSearchFreeText_whenTermIsNothingElse(String q) {
        assertThat(ServiceOrderSearchQuery.parse(q))
                .isEqualTo(new ServiceOrderSearchQuery(null, null, null, null, null, q));
    }
}
