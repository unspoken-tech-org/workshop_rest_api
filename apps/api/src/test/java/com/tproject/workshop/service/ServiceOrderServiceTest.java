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
import com.tproject.workshop.enums.DeviceStatusEnum;
import com.tproject.workshop.enums.NotificationTemplateKey;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskRejectedException;

@ExtendWith(MockitoExtension.class)
class ServiceOrderServiceTest {

    private static final int ORDER_ID = 10;

    @Mock private ServiceOrderCommands commands;
    @Mock private ServiceOrderQueries queries;
    @Mock private DeviceStatisticsService statisticsService;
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

        ServiceOrderResponse result =
                service.changeStatus(
                        ORDER_ID,
                        new ServiceOrderStatusRequest(DeviceStatusEnum.PRONTO, true, 5, "Oi"));

        assertThat(result).isSameAs(response);
        verify(commands).changeStatus(ORDER_ID, DeviceStatusEnum.PRONTO, "status");
        verify(notificationService)
                .notifyCustomerAsync(
                        new ServiceOrderNotificationService.Notification(
                                NotificationTemplateKey.SERVICE_ORDER_READY, ORDER_ID, 5, "Oi"));
    }

    @Test
    void shouldNotNotify_whenNotifyCustomerIsAbsent() {
        stubFind();

        service.changeStatus(ORDER_ID, new ServiceOrderStatusRequest(DeviceStatusEnum.PRONTO));

        verify(notificationService, never()).notifyCustomerAsync(any());
    }

    @Test
    void shouldNotNotify_whenStatusIsNotPronto() {
        stubFind();

        service.changeStatus(
                ORDER_ID,
                new ServiceOrderStatusRequest(DeviceStatusEnum.EM_ANDAMENTO, true, null, null));

        verify(notificationService, never()).notifyCustomerAsync(any());
    }

    @Test
    void shouldStillAnswer_whenNotificationCannotBeScheduled() {
        ServiceOrderResponse response = stubFind();
        doThrow(new TaskRejectedException("full"))
                .when(notificationService)
                .notifyCustomerAsync(any());

        assertThat(
                        service.changeStatus(
                                ORDER_ID,
                                new ServiceOrderStatusRequest(
                                        DeviceStatusEnum.PRONTO, true, null, null)))
                .isSameAs(response);
    }
}
