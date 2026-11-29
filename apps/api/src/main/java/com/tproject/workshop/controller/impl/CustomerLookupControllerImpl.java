package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.CustomerLookupController;
import com.tproject.workshop.dto.PageResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceSummaryResponse;
import com.tproject.workshop.dto.customerdevice.CustomerLookupResponse;
import com.tproject.workshop.service.CustomerDeviceService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class CustomerLookupControllerImpl implements CustomerLookupController {

    private final CustomerDeviceService customerDeviceService;

    @Override
    public List<CustomerDeviceSummaryResponse> listCustomerDevices(int customerId) {
        return customerDeviceService.listByCustomer(customerId);
    }

    @Override
    public PageResponse<CustomerLookupResponse> lookup(String query, int page, int size) {
        return customerDeviceService.lookupCustomers(query, page, size);
    }
}
