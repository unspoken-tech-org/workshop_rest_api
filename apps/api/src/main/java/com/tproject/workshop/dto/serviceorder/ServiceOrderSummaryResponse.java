package com.tproject.workshop.dto.serviceorder;

import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Row of the service order list. */
public record ServiceOrderSummaryResponse(
        int id,
        String code,
        int customerDeviceId,
        String customerDeviceCode,
        int customerId,
        String customerName,
        String type,
        String brand,
        String model,
        String label,
        String serialNumber,
        ServiceOrderStatusEnum status,
        String problem,
        BigDecimal budgetFee,
        BigDecimal serviceValue,
        boolean urgency,
        boolean revision,
        Integer technicianId,
        String technicianName,
        LocalDateTime entryDate,
        LocalDateTime departureDate,
        Integer warrantyDays,
        LocalDate warrantyUntil,
        boolean inWarranty) {}
