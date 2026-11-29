package com.tproject.workshop.dto.customerdevice;

import java.time.LocalDate;
import java.util.List;

public record CustomerDeviceDetailResponse(
        int id,
        String code,
        int customerId,
        String customerName,
        int typeId,
        String typeName,
        int brandId,
        String brandName,
        int modelId,
        String modelName,
        List<CustomerDeviceColorResponse> colors,
        String label,
        String serialNumber,
        String physicalNotes,
        LocalDate warrantyUntil,
        Boolean inWarranty,
        boolean disposed,
        boolean hasOpenOrder,
        Integer openOrderId,
        List<Integer> duplicateCandidateIds,
        List<CustomerDeviceOrderSummaryResponse> orders) {}
