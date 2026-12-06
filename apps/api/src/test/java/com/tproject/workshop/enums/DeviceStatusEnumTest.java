package com.tproject.workshop.enums;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import com.tproject.workshop.dto.serviceorder.ServiceOrderStatusRequest;
import com.tproject.workshop.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class DeviceStatusEnumTest {

    @ParameterizedTest
    @EnumSource(
            value = DeviceStatusEnum.class,
            names = {"PRONTO", "APROVADO", "NAO_APROVADO", "ENTREGUE", "DESCARTADO"})
    void shouldResetUrgencyForTerminalAndCompletedStatuses(DeviceStatusEnum status) {
        assertThat(status.resetsUrgency()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(
            value = DeviceStatusEnum.class,
            names = {"NOVO", "EM_ANDAMENTO", "AGUARDANDO"})
    void shouldPreserveUrgencyForOpenWorkStatuses(DeviceStatusEnum status) {
        assertThat(status.resetsUrgency()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(
            value = DeviceStatusEnum.class,
            names = {"ENTREGUE", "DESCARTADO"})
    void shouldMarkDeliveredAndDiscardedAsClosed(DeviceStatusEnum status) {
        assertThat(status.isClosed()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(
            value = DeviceStatusEnum.class,
            names = {"NOVO", "EM_ANDAMENTO", "AGUARDANDO", "APROVADO", "NAO_APROVADO", "PRONTO"})
    void shouldNotMarkOpenOrReadyStatusesAsClosed(DeviceStatusEnum status) {
        assertThat(status.isClosed()).isFalse();
    }

    @Test
    void shouldParseTrimmedAndCaseInsensitiveStatusNames() {
        assertThat(DeviceStatusEnum.fromString("  em_andamento "))
                .isEqualTo(DeviceStatusEnum.EM_ANDAMENTO);
        assertThat(DeviceStatusEnum.fromString("Pronto")).isEqualTo(DeviceStatusEnum.PRONTO);
    }

    @Test
    void shouldRejectNullBlankOrUnknownStatuses() {
        assertThatThrownBy(() -> DeviceStatusEnum.fromString(null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> DeviceStatusEnum.fromString("   "))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> DeviceStatusEnum.fromString("INVALIDO"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shouldSerializeAndDeserializeStatusViaJackson() throws Exception {
        ObjectMapper mapper = new ObjectMapper();

        String json =
                mapper.writeValueAsString(new ServiceOrderStatusRequest(DeviceStatusEnum.PRONTO));
        assertThat(mapper.readTree(json).get("status").asText()).isEqualTo("PRONTO");

        ServiceOrderStatusRequest deserialized =
                mapper.readValue(
                        "{\"status\":\"  em_andamento \"}", ServiceOrderStatusRequest.class);
        assertThat(deserialized.status()).isEqualTo(DeviceStatusEnum.EM_ANDAMENTO);

        assertThatThrownBy(() ->
                        mapper.readValue(
                                "{\"status\":\"INVALIDO\"}", ServiceOrderStatusRequest.class))
                .isInstanceOf(ValueInstantiationException.class)
                .hasCauseInstanceOf(BadRequestException.class);
    }
}
