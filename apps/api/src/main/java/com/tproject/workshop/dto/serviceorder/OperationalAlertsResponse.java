package com.tproject.workshop.dto.serviceorder;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Operational alerts of the workshop, additive to {@code GET /v1/service-orders/statistics}. The
 * same thresholds drive the {@code alert} filter of the service order list.
 */
public record OperationalAlertsResponse(
        @Schema(
                        description =
                                "Orders ready for pickup without a departure date for longer than readyDays")
                long readyAwaitingPickupCount,
        @Schema(description = "Waiting or not approved orders without a registered contact")
                long withoutContactCount,
        @Schema(description = "AGUARDANDO share of withoutContactCount")
                long withoutContactWaitingCount,
        @Schema(description = "NAO_APROVADO share of withoutContactCount")
                long withoutContactNotApprovedCount,
        @Schema(
                        description =
                                "Mean repair cycle in days over the last 90 days; null without sample")
                Double averageRepairDays,
        @Schema(description = "Mean repair cycle in days grouped by device type")
                List<AverageRepairDaysByDeviceType> averageRepairDaysByDeviceType,
        @Schema(description = "Thresholds applied to the alerts and to the list filter")
                Thresholds thresholds) {

    /** Mean repair cycle (entry to first PRONTO, discounting AGUARDANDO) of one device type. */
    public record AverageRepairDaysByDeviceType(
            int deviceTypeId, String deviceTypeName, double averageDays, int sampleCount) {}

    /** Alert thresholds in days. Discard notice is reserved for the discard flow. */
    public record Thresholds(int readyDays, int noContactDays, int discardNoticeDays) {}
}
