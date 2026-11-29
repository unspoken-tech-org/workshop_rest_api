package com.tproject.workshop.service;

import com.tproject.workshop.dto.PageResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceCreateRequest;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceDetailResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceMergeRequest;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceSummaryResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceUpdateRequest;
import com.tproject.workshop.dto.customerdevice.CustomerLookupResponse;
import com.tproject.workshop.dto.customerdevice.DuplicateCandidateGroupResponse;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Facade for physical customer devices and unified counter lookup. Runs JPA commands in their own
 * transaction and reads the fresh projection via JDBC.
 */
@Service
@RequiredArgsConstructor
public class CustomerDeviceService {

    private final CustomerDeviceCommands commands;
    private final CustomerDeviceQueries queries;

    public List<CustomerDeviceSummaryResponse> listByCustomer(int customerId) {
        return queries.listByCustomer(customerId);
    }

    public CustomerDeviceDetailResponse findById(int id) {
        return queries.findById(id);
    }

    public CustomerDeviceDetailResponse create(CustomerDeviceCreateRequest request) {
        int id = commands.create(request);
        return queries.findById(id);
    }

    public CustomerDeviceDetailResponse update(int id, CustomerDeviceUpdateRequest request) {
        commands.update(id, request);
        return queries.findById(id);
    }

    public CustomerDeviceDetailResponse merge(int targetId, CustomerDeviceMergeRequest request) {
        commands.merge(targetId, request);
        return queries.findById(targetId);
    }

    public PageResponse<DuplicateCandidateGroupResponse> findDuplicateCandidates(
            int page, int size) {
        return queries.findDuplicateCandidates(page, size);
    }

    public PageResponse<CustomerLookupResponse> lookupCustomers(String query, int page, int size) {
        return queries.lookupCustomers(query, page, size);
    }
}
