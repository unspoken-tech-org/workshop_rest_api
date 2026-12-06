package com.tproject.workshop.dto.serviceorder;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record ServiceOrderStatisticsResponse(
        @Schema(
                        description = "Count of devices with status NOVO",
                        example = "{\"total\":5,\"last_month\":2}")
                @JsonProperty("NOVO")
                StatisticsCountResponse novo,
        @Schema(
                        description = "Count of devices in progress (EM_ANDAMENTO)",
                        example = "{\"total\":12,\"last_month\":4}")
                @JsonProperty("EM_ANDAMENTO")
                StatisticsCountResponse emAndamento,
        @Schema(
                        description = "Count of devices waiting for action (AGUARDANDO)",
                        example = "{\"total\":7,\"last_month\":3}")
                @JsonProperty("AGUARDANDO")
                StatisticsCountResponse aguardando,
        @Schema(
                        description = "Count of devices already delivered (ENTREGUE)",
                        example = "{\"total\":18,\"last_month\":6}")
                @JsonProperty("ENTREGUE")
                StatisticsCountResponse entregue,
        @Schema(
                        description = "Count of devices ready for pickup (PRONTO)",
                        example = "{\"total\":9,\"last_month\":2}")
                @JsonProperty("PRONTO")
                StatisticsCountResponse pronto,
        @Schema(
                        description = "Count of discarded devices (DESCARTADO)",
                        example = "{\"total\":1,\"last_month\":0}")
                @JsonProperty("DESCARTADO")
                StatisticsCountResponse descartado,
        @Schema(
                        description = "Count of devices under revision (REVISAO)",
                        example = "{\"total\":3,\"last_month\":1}")
                @JsonProperty("REVISAO")
                StatisticsCountResponse revisao,
        @Schema(
                        description = "Count of devices flagged as urgent (URGENTE)",
                        example = "{\"total\":2,\"last_month\":1}")
                @JsonProperty("URGENTE")
                StatisticsCountResponse urgente,
        @Schema(
                        description = "Count of approved devices (APROVADO)",
                        example = "{\"total\":15,\"last_month\":5}")
                @JsonProperty("APROVADO")
                StatisticsCountResponse aprovado,
        @Schema(
                        description = "Count of devices not approved (NAO_APROVADO)",
                        example = "{\"total\":4,\"last_month\":1}")
                @JsonProperty("NAO_APROVADO")
                StatisticsCountResponse naoAprovado,
        @Schema(
                        description = "Recent devices viewed by operators with their summary",
                        example =
                                "[{\"deviceId\":101,\"customerName\":\"John Doe\",\"status\":\"EM_ANDAMENTO\"}]")
                @JsonProperty("last_viewed_devices")
                List<ServiceOrderTableDto> lastViewedDevices,
        @Schema(
                        description =
                                "Operational alerts and repair cycle; only on"
                                        + " GET /v1/service-orders/statistics")
                @JsonProperty("operationalAlerts")
                @JsonInclude(JsonInclude.Include.NON_NULL)
                OperationalAlertsResponse operationalAlerts) {

    /** Same statistics with the operational alerts; used only by the service order dashboard. */
    public ServiceOrderStatisticsResponse withOperationalAlerts(OperationalAlertsResponse alerts) {
        return new ServiceOrderStatisticsResponse(
                novo,
                emAndamento,
                aguardando,
                entregue,
                pronto,
                descartado,
                revisao,
                urgente,
                aprovado,
                naoAprovado,
                lastViewedDevices,
                alerts);
    }
}
