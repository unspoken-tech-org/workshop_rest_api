package com.tproject.workshop.dto.customerdevice;

import com.tproject.workshop.enums.DeviceStatusEnum;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record CustomerDeviceOrderSummaryResponse(
        int id,
        DeviceStatusEnum status,
        Instant entryDate,
        Instant departureDate,
        Instant closedAt,
        String problem,
        String observation,
        String budget,
        BigDecimal budgetFee,
        BigDecimal serviceValue,
        boolean revision,
        boolean urgency,
        Integer originOrderId,
        Integer warrantyDays,
        LocalDate warrantyUntil,
        Boolean inWarranty,
        String technicianName) {}
