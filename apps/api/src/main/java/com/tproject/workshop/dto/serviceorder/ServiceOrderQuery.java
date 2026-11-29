package com.tproject.workshop.dto.serviceorder;

import com.tproject.workshop.validation.PageBounds;
import java.time.LocalDate;
import java.util.List;

/** Filters shared by the list and the search of service orders (parity with /v1/device/filter). */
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
        String sort) {

    public ServiceOrderQuery {
        status = status == null ? List.of() : status;
        deviceTypes = deviceTypes == null ? List.of() : deviceTypes;
        deviceBrands = deviceBrands == null ? List.of() : deviceBrands;
        page = PageBounds.normalizePage(page);
        size = PageBounds.normalizeSize(size);
        q = q == null || q.isBlank() ? null : q.trim();
    }
}
