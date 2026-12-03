package com.tproject.workshop.service;

import com.tproject.workshop.dto.deviceStatistics.DeviceStatisticsOutputDtoRecord;
import com.tproject.workshop.dto.serviceorder.AccessoriesResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderCreateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSummaryResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderUpdateRequest;
import com.tproject.workshop.enums.DeviceStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

/**
 * {@code /v1/service-orders}: runs the command (its own transaction) and then reads the committed
 * order, like the legacy {@link DeviceService} facade.
 */
@Service
@RequiredArgsConstructor
public class ServiceOrderService {

    private final ServiceOrderCommands commands;
    private final ServiceOrderQueries queries;
    private final DeviceStatisticsService statisticsService;

    public ServiceOrderResponse open(ServiceOrderCreateRequest request) {
        return withWarnings(commands.open(request));
    }

    public ServiceOrderResponse find(int orderId) {
        return queries.findOrderOrThrow(orderId, commands.undoCloseWindow());
    }

    public Page<ServiceOrderSummaryResponse> list(ServiceOrderQuery query) {
        return queries.listOrders(query);
    }

    public ServiceOrderResponse patch(int orderId, ServiceOrderUpdateRequest request) {
        commands.patch(orderId, request);
        return find(orderId);
    }

    public ServiceOrderResponse correctDepartureDate(
            int orderId, java.time.LocalDateTime departureDate) {
        commands.correctDepartureDate(orderId, departureDate);
        return find(orderId);
    }

    public ServiceOrderResponse changeStatus(int orderId, DeviceStatusEnum status) {
        commands.changeStatus(orderId, status, "status");
        return find(orderId);
    }

    public ServiceOrderResponse undoClose(int orderId) {
        commands.undoClose(orderId);
        return find(orderId);
    }

    public ServiceOrderResponse markUrgent(int orderId, boolean urgency) {
        commands.markUrgent(orderId, urgency);
        return find(orderId);
    }

    public ServiceOrderResponse setRevision(int orderId, boolean revision, Integer originOrderId) {
        return withWarnings(commands.setRevision(orderId, revision, originOrderId));
    }

    public DeviceStatisticsOutputDtoRecord statistics() {
        DeviceStatisticsOutputDtoRecord statistics = statisticsService.getDeviceStatistics();
        if (statistics == null) {
            return null;
        }
        return statistics.withOperationalAlerts(queries.operationalAlerts());
    }

    public AccessoriesResponse accessories(String q, Integer typeId) {
        return queries.accessories(q, typeId);
    }

    private ServiceOrderResponse withWarnings(ServiceOrderCommands.WriteResult result) {
        return find(result.orderId()).withWarnings(result.warnings(), result.originWarrantyUntil());
    }
}
