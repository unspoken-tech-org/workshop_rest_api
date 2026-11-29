package com.tproject.workshop.dto.customerdevice;

import com.tproject.workshop.enums.CustomerLookupMatchEnum;

public record CustomerLookupResponse(
        int customerId,
        String name,
        String cpf,
        String primaryPhone,
        CustomerLookupMatchEnum matchedBy,
        Integer matchedCustomerDeviceId,
        Integer matchedServiceOrderId) {}
