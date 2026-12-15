package com.tproject.workshop.enums;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ServiceOrderAlertEnumTest {

    @Test
    void shouldKeepAlert_whenItIsKnown() {
        assertThat(ServiceOrderAlertEnum.normalize("READY_AWAITING_PICKUP"))
                .isEqualTo("READY_AWAITING_PICKUP");
        assertThat(ServiceOrderAlertEnum.normalize("WITHOUT_CONTACT")).isEqualTo("WITHOUT_CONTACT");
        assertThat(ServiceOrderAlertEnum.normalize("NEEDS_ATTENTION")).isEqualTo("NEEDS_ATTENTION");
    }

    @ParameterizedTest
    @CsvSource({
        "ready_awaiting_pickup,READY_AWAITING_PICKUP",
        "Without_Contact,WITHOUT_CONTACT",
        "needs_attention,NEEDS_ATTENTION",
        "'  READY_AWAITING_PICKUP  ',READY_AWAITING_PICKUP"
    })
    void shouldNormalizeAlert_whenItIsKnownIgnoringCaseAndSpaces(String alert, String expected) {
        assertThat(ServiceOrderAlertEnum.normalize(alert)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void shouldClearAlert_whenItIsBlank(String alert) {
        assertThat(ServiceOrderAlertEnum.normalize(alert)).isNull();
    }

    @Test
    void shouldRejectAlert_whenItIsUnknown() {
        assertThatThrownBy(() -> ServiceOrderAlertEnum.normalize("DISCARD_NOTICE"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("READY_AWAITING_PICKUP")
                .hasMessageContaining("WITHOUT_CONTACT")
                .hasMessageContaining("NEEDS_ATTENTION");
    }
}
