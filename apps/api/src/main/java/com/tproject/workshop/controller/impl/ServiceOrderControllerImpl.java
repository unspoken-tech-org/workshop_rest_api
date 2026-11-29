package com.tproject.workshop.controller.impl;

import com.tproject.workshop.controller.ServiceOrderController;
import com.tproject.workshop.dto.PageResponse;
import com.tproject.workshop.dto.deviceStatistics.DeviceStatisticsOutputDtoRecord;
import com.tproject.workshop.dto.serviceorder.ServiceOrderCreateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderDepartureDateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderRevisionRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderStatusRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSummaryResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderUpdateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderUrgencyRequest;
import com.tproject.workshop.events.DeviceViewedEvent;
import com.tproject.workshop.service.ServiceOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ServiceOrderControllerImpl implements ServiceOrderController {

    private final ServiceOrderService service;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public ServiceOrderResponse open(ServiceOrderCreateRequest request) {
        return service.open(request);
    }

    @Override
    public PageResponse<ServiceOrderSummaryResponse> list(ServiceOrderQuery query) {
        return PageResponse.from(service.list(query));
    }

    @Override
    public PageResponse<ServiceOrderSummaryResponse> search(ServiceOrderQuery query) {
        return PageResponse.from(service.search(query));
    }

    @Override
    public DeviceStatisticsOutputDtoRecord statistics() {
        return service.statistics();
    }

    @Override
    public ServiceOrderResponse find(int id) {
        ServiceOrderResponse order = service.find(id);
        eventPublisher.publishEvent(new DeviceViewedEvent(this, id));
        return order;
    }

    @Override
    public ServiceOrderResponse patch(int id, ServiceOrderUpdateRequest request) {
        return service.patch(id, request);
    }

    @Override
    public ServiceOrderResponse correctDepartureDate(
            int id, ServiceOrderDepartureDateRequest request) {
        return service.correctDepartureDate(id, request.departureDate());
    }

    @Override
    public ServiceOrderResponse changeStatus(int id, ServiceOrderStatusRequest request) {
        return service.changeStatus(id, request.status());
    }

    @Override
    public ServiceOrderResponse undoClose(int id) {
        return service.undoClose(id);
    }

    @Override
    public ServiceOrderResponse setUrgency(int id, ServiceOrderUrgencyRequest request) {
        return service.markUrgent(id, request.urgency());
    }

    @Override
    public ServiceOrderResponse setRevision(int id, ServiceOrderRevisionRequest request) {
        return service.setRevision(id, request.revision(), request.originOrderId());
    }
}
