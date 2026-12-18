package com.tproject.workshop.enums;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.errorhandling.ErrorCode;
import com.tproject.workshop.exception.ValidationException;
import org.junit.jupiter.api.Test;

class DeviceVoltageTest {

    @Test
    void shouldParseEnumValuesAndNull() {
        assertThat(DeviceVoltage.parseOptional(null)).isNull();
        assertThat(DeviceVoltage.parseOptional("V127")).isEqualTo(DeviceVoltage.V127);
        assertThat(DeviceVoltage.parseOptional("V220")).isEqualTo(DeviceVoltage.V220);
        assertThat(DeviceVoltage.parseOptional("BIVOLT")).isEqualTo(DeviceVoltage.BIVOLT);
        assertThat(DeviceVoltage.parseOptional("BATTERY_DC")).isEqualTo(DeviceVoltage.BATTERY_DC);
    }

    @Test
    void shouldRejectUnknownValueAsValidationError() {
        assertThatThrownBy(() -> DeviceVoltage.parseOptional("110V"))
                .isInstanceOf(ValidationException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }
}
