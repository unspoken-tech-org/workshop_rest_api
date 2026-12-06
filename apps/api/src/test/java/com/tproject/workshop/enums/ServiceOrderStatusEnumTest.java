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

class ServiceOrderStatusEnumTest {

    @ParameterizedTest
    @EnumSource(
            value = ServiceOrderStatusEnum.class,
            names = {"PRONTO", "APROVADO", "NAO_APROVADO", "ENTREGUE", "DESCARTADO"})
    void shouldResetUrgencyForTerminalAndCompletedStatuses(ServiceOrderStatusEnum status) {
        assertThat(status.resetsUrgency()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(
            value = ServiceOrderStatusEnum.class,
            names = {"NOVO", "EM_ANDAMENTO", "AGUARDANDO"})
    void shouldPreserveUrgencyForOpenWorkStatuses(ServiceOrderStatusEnum status) {
        assertThat(status.resetsUrgency()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(
            value = ServiceOrderStatusEnum.class,
            names = {"ENTREGUE", "DESCARTADO"})
    void shouldMarkDeliveredAndDiscardedAsClosed(ServiceOrderStatusEnum status) {
        assertThat(status.isClosed()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(
            value = ServiceOrderStatusEnum.class,
            names = {"NOVO", "EM_ANDAMENTO", "AGUARDANDO", "APROVADO", "NAO_APROVADO", "PRONTO"})
    void shouldNotMarkOpenOrReadyStatusesAsClosed(ServiceOrderStatusEnum status) {
        assertThat(status.isClosed()).isFalse();
    }

    @Test
    void shouldParseTrimmedAndCaseInsensitiveStatusNames() {
        assertThat(ServiceOrderStatusEnum.fromString("  em_andamento "))
                .isEqualTo(ServiceOrderStatusEnum.EM_ANDAMENTO);
        assertThat(ServiceOrderStatusEnum.fromString("Pronto"))
                .isEqualTo(ServiceOrderStatusEnum.PRONTO);
    }

    @Test
    void shouldRejectNullBlankOrUnknownStatuses() {
        assertThatThrownBy(() -> ServiceOrderStatusEnum.fromString(null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ServiceOrderStatusEnum.fromString("   "))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ServiceOrderStatusEnum.fromString("INVALIDO"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shouldSerializeAndDeserializeStatusViaJackson() throws Exception {
        ObjectMapper mapper = new ObjectMapper();

        String json =
                mapper.writeValueAsString(
                        new ServiceOrderStatusRequest(ServiceOrderStatusEnum.PRONTO));
        assertThat(mapper.readTree(json).get("status").asText()).isEqualTo("PRONTO");

        ServiceOrderStatusRequest deserialized =
                mapper.readValue(
                        "{\"status\":\"  em_andamento \"}", ServiceOrderStatusRequest.class);
        assertThat(deserialized.status()).isEqualTo(ServiceOrderStatusEnum.EM_ANDAMENTO);

        assertThatThrownBy(() ->
                        mapper.readValue(
                                "{\"status\":\"INVALIDO\"}", ServiceOrderStatusRequest.class))
                .isInstanceOf(ValueInstantiationException.class)
                .hasCauseInstanceOf(BadRequestException.class);
    }
}
