package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderStatusRequest;
import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ServiceOrderServiceTest {

    private static final int ORDER_ID = 10;

    @Mock private ServiceOrderCommands commands;
    @Mock private ServiceOrderQueries queries;
    @Mock private ServiceOrderStatisticsService statisticsService;
    @Mock private ServiceOrderNotificationService notificationService;

    @InjectMocks private ServiceOrderService service;

    private ServiceOrderResponse stubFind() {
        ServiceOrderResponse response = mock(ServiceOrderResponse.class);
        when(commands.undoCloseWindow()).thenReturn(Duration.ZERO);
        when(queries.findOrderOrThrow(ORDER_ID, Duration.ZERO)).thenReturn(response);
        return response;
    }

    @Test
    void shouldScheduleReadyNotification_whenStatusBecomesProntoWithNotify() {
        ServiceOrderResponse response = stubFind();
        when(commands.changeStatus(ORDER_ID, ServiceOrderStatusEnum.PRONTO, "status"))
                .thenReturn(true);

        ServiceOrderResponse result =
                service.changeStatus(
                        ORDER_ID,
                        new ServiceOrderStatusRequest(
                                ServiceOrderStatusEnum.PRONTO, true, 5, "Oi"));

        assertThat(result).isSameAs(response);
        var inOrder = org.mockito.Mockito.inOrder(commands, notificationService, queries);
        inOrder.verify(commands).changeStatus(ORDER_ID, ServiceOrderStatusEnum.PRONTO, "status");
        // WORKS-20: the contact is recorded before the order is read back.
        inOrder.verify(notificationService)
                .notifyCustomer(
                        new ServiceOrderNotificationService.Notification(
                                NotificationTemplateKey.SERVICE_ORDER_READY, ORDER_ID, 5, "Oi"));
    }

    @Test
    void shouldNotNotify_whenNotifyCustomerIsAbsent() {
        stubFind();

        service.changeStatus(
                ORDER_ID, new ServiceOrderStatusRequest(ServiceOrderStatusEnum.PRONTO));

        verify(notificationService, never()).notifyCustomer(any());
    }

    @Test
    void shouldNotNotify_whenStatusIsNotPronto() {
        stubFind();

        service.changeStatus(
                ORDER_ID,
                new ServiceOrderStatusRequest(
                        ServiceOrderStatusEnum.EM_ANDAMENTO, true, null, null));

        verify(notificationService, never()).notifyCustomer(any());
    }

    @Test
    void shouldStillAnswer_whenNotificationFails() {
        ServiceOrderResponse response = stubFind();
        when(commands.changeStatus(ORDER_ID, ServiceOrderStatusEnum.PRONTO, "status"))
                .thenReturn(true);
        doThrow(new IllegalStateException("boom")).when(notificationService).notifyCustomer(any());

        assertThat(
                        service.changeStatus(
                                ORDER_ID,
                                new ServiceOrderStatusRequest(
                                        ServiceOrderStatusEnum.PRONTO, true, null, null)))
                .isSameAs(response);
    }

    @Test
    void shouldNotNotifyAgain_whenOrderIsAlreadyPronto() {
        stubFind();
        when(commands.changeStatus(ORDER_ID, ServiceOrderStatusEnum.PRONTO, "status"))
                .thenReturn(false);

        service.changeStatus(
                ORDER_ID,
                new ServiceOrderStatusRequest(ServiceOrderStatusEnum.PRONTO, true, 5, "Oi"));

        verify(notificationService, never()).notifyCustomer(any());
        verify(notificationService, never()).notifyCustomerAsync(any());
    }
}
