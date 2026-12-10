package com.tproject.workshop.dto.customerdevice;

import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record CustomerDeviceOrderSummaryResponse(
        int id,
        ServiceOrderStatusEnum status,
        LocalDateTime entryDate,
        LocalDateTime departureDate,
        LocalDateTime closedAt,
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
