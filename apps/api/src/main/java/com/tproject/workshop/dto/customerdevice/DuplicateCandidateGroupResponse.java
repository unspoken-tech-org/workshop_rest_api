package com.tproject.workshop.dto.customerdevice;

import java.util.List;

public record DuplicateCandidateGroupResponse(
        int customerId,
        String customerName,
        String typeName,
        String brandName,
        String modelName,
        List<CustomerDeviceColorResponse> colors,
        List<CustomerDeviceSummaryResponse> devices) {}
