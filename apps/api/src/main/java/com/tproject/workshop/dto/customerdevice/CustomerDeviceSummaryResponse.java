package com.tproject.workshop.dto.customerdevice;

import java.time.LocalDate;
import java.util.List;

public record CustomerDeviceSummaryResponse(
        int id,
        String code,
        int customerId,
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
        int orderCount,
        CustomerDeviceOrderSummaryResponse lastOrder,
        LocalDate warrantyUntil,
        Boolean inWarranty,
        boolean disposed,
        boolean hasOpenOrder,
        Integer openOrderId,
        List<Integer> duplicateCandidateIds) {}
