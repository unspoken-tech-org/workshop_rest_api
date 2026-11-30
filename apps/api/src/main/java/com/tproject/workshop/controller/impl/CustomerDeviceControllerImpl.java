package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.CustomerDeviceController;
import com.tproject.workshop.dto.PageResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceCreateRequest;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceDetailResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceMergeRequest;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceUpdateRequest;
import com.tproject.workshop.dto.customerdevice.DuplicateCandidateGroupResponse;
import com.tproject.workshop.service.CustomerDeviceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class CustomerDeviceControllerImpl implements CustomerDeviceController {

    private final CustomerDeviceService customerDeviceService;

    @Override
    public PageResponse<DuplicateCandidateGroupResponse> findDuplicateCandidates(
            int page, int size) {
        return customerDeviceService.findDuplicateCandidates(page, size);
    }

    @Override
    public CustomerDeviceDetailResponse findById(int id) {
        return customerDeviceService.findById(id);
    }

    @Override
    public CustomerDeviceDetailResponse create(CustomerDeviceCreateRequest request) {
        return customerDeviceService.create(request);
    }

    @Override
    public CustomerDeviceDetailResponse update(int id, CustomerDeviceUpdateRequest request) {
        return customerDeviceService.update(id, request);
    }

    @Override
    public CustomerDeviceDetailResponse merge(int id, CustomerDeviceMergeRequest request) {
        return customerDeviceService.merge(id, request);
    }
}
