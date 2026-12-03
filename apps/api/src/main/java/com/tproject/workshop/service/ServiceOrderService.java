package com.tproject.workshop.service;

import com.tproject.workshop.dto.deviceStatistics.DeviceStatisticsOutputDtoRecord;
import com.tproject.workshop.dto.serviceorder.AccessoriesResponse;
import com.tproject.workshop.dto.serviceorder.OperationalAlertsResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderCreateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderStatusRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSummaryResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderUpdateRequest;
import com.tproject.workshop.enums.DeviceStatusEnum;
import com.tproject.workshop.enums.NotificationTemplateKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

/**
 * {@code /v1/service-orders}: runs the command (its own transaction) and then reads the committed
 * order, like the legacy {@link DeviceService} facade.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ServiceOrderService {

    private final ServiceOrderCommands commands;
    private final ServiceOrderQueries queries;
    private final DeviceStatisticsService statisticsService;
    private final ServiceOrderNotificationService notificationService;

    public ServiceOrderResponse open(ServiceOrderCreateRequest request) {
        ServiceOrderCommands.WriteResult result = commands.open(request);
        if (request.shouldNotifyCustomer()) {
            dispatch(
                    new ServiceOrderNotificationService.Notification(
                            NotificationTemplateKey.SERVICE_ORDER_CREATED,
                            result.orderId(),
                            request.notifyPhoneId(),
                            null));
        }
        return withWarnings(result);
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
        return changeStatus(orderId, new ServiceOrderStatusRequest(status));
    }

    /**
     * Status change; reaching PRONTO may notify the customer after the commit (8.5). The READY
     * notification runs synchronously (bounded by the provider timeouts) so the automated contact
     * is already recorded when the order is read back: the front reloads the Contacts tab from this
     * response and an async send used to land after it (WORKS-20).
     */
    public ServiceOrderResponse changeStatus(int orderId, ServiceOrderStatusRequest request) {
        boolean changed = commands.changeStatus(orderId, request.status(), "status");
        if (changed
                && request.status() == DeviceStatusEnum.PRONTO
                && request.shouldNotifyCustomer()) {
            notifyNow(
                    new ServiceOrderNotificationService.Notification(
                            NotificationTemplateKey.SERVICE_ORDER_READY,
                            orderId,
                            request.notifyPhoneId(),
                            request.customMessage()));
        }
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
        return statistics.withOperationalAlerts(loadOperationalAlerts());
    }

    /**
     * A failure in the operational alerts must not drop the whole Home: the counters are optional,
     * the remaining statistics are still returned.
     */
    private OperationalAlertsResponse loadOperationalAlerts() {
        try {
            return queries.operationalAlerts();
        } catch (RuntimeException e) {
            log.warn("Operational alerts could not be loaded; returning the Home without them", e);
            return null;
        }
    }

    public AccessoriesResponse accessories(String q, Integer typeId) {
        return queries.accessories(q, typeId);
    }

    /**
     * The command already committed: a rejected async task (or any other failure here) is logged
     * and must never fail the request.
     */
    private void dispatch(ServiceOrderNotificationService.Notification notification) {
        try {
            notificationService.notifyCustomerAsync(notification);
        } catch (RuntimeException e) {
            log.error(
                    "WhatsApp notification {} for order {} could not be scheduled",
                    notification.key(),
                    notification.orderId(),
                    e);
        }
    }

    /** Synchronous variant of {@link #dispatch}; never fails the already committed request. */
    private void notifyNow(ServiceOrderNotificationService.Notification notification) {
        try {
            notificationService.notifyCustomer(notification);
        } catch (RuntimeException e) {
            log.error(
                    "WhatsApp notification {} for order {} could not be processed",
                    notification.key(),
                    notification.orderId(),
                    e);
        }
    }

    private ServiceOrderResponse withWarnings(ServiceOrderCommands.WriteResult result) {
        return find(result.orderId()).withWarnings(result.warnings(), result.originWarrantyUntil());
    }
}
