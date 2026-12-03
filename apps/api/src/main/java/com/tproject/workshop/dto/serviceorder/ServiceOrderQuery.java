package com.tproject.workshop.dto.serviceorder;

import com.tproject.workshop.validation.PageBounds;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

/** Filters of the service order list, including the q lookup (parity with /v1/device/filter). */
public record ServiceOrderQuery(
        String q,
        List<String> status,
        Integer technicianId,
        Boolean urgency,
        Boolean revision,
        List<Integer> deviceTypes,
        List<Integer> deviceBrands,
        LocalDate initialEntryDate,
        LocalDate finalEntryDate,
        Integer page,
        Integer size,
        String sort,
        @Schema(
                        description =
                                "Operational alert filter (same thresholds as"
                                        + " GET /v1/service-orders/statistics)",
                        allowableValues = {"READY_AWAITING_PICKUP", "WITHOUT_CONTACT"})
                String alert) {

    public ServiceOrderQuery {
        status = status == null ? List.of() : status;
        deviceTypes = deviceTypes == null ? List.of() : deviceTypes;
        deviceBrands = deviceBrands == null ? List.of() : deviceBrands;
        page = PageBounds.normalizePage(page);
        size = PageBounds.normalizeSize(size);
        q = q == null || q.isBlank() ? null : q.trim();
        alert = alert == null || alert.isBlank() ? null : alert.trim();
    }
}
