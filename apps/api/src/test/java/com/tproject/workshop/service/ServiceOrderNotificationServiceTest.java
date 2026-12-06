package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tproject.workshop.enums.ContactDeliveryStatus;
import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.notification.whatsapp.WhatsAppDeliveryException;
import com.tproject.workshop.notification.whatsapp.WhatsAppNotificationProvider;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.DeliveryOrigin;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.FailureClass;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ServiceOrderNotificationServiceTest {

    private static final ServiceOrderNotificationService.Notification READY =
            new ServiceOrderNotificationService.Notification(
                    NotificationTemplateKey.SERVICE_ORDER_READY, 10, null, null);

    @Mock private AutomatedContactService automatedContactService;
    @Mock private WhatsAppNotificationProvider provider;
    @Mock private WhatsAppObservability observability;

    @InjectMocks private ServiceOrderNotificationService service;

    private static AutomatedContactService.Draft draft(String phone) {
        return new AutomatedContactService.Draft(
                10, 2, 5, phone, "Seu aparelho está pronto", ServiceOrderStatusEnum.PRONTO);
    }

    @Test
    void shouldRecordSentContact_whenProviderDelivers() {
        AutomatedContactService.Draft draft = draft("11987654321");
        when(automatedContactService.prepare(
                        NotificationTemplateKey.SERVICE_ORDER_READY, 10, null, null))
                .thenReturn(Optional.of(draft));
        when(provider.name()).thenReturn("waha");

        Optional<ContactDeliveryStatus> status = service.notifyCustomer(READY);

        assertThat(status).contains(ContactDeliveryStatus.SENT);
        verify(provider).send("11987654321", "Seu aparelho está pronto");
        verify(automatedContactService).record(draft, ContactDeliveryStatus.SENT);
        verify(observability)
                .notificationSent(
                        NotificationTemplateKey.SERVICE_ORDER_READY,
                        DeliveryOrigin.TEMPLATE,
                        "waha");
    }

    @Test
    void shouldRecordFailedContact_whenProviderFails() {
        AutomatedContactService.Draft draft = draft("11987654321");
        when(automatedContactService.prepare(any(), any(Integer.class), any(), any()))
                .thenReturn(Optional.of(draft));
        when(provider.name()).thenReturn("waha");
        doThrow(new WhatsAppDeliveryException("offline"))
                .when(provider)
                .send(anyString(), anyString());

        Optional<ContactDeliveryStatus> status = service.notifyCustomer(READY);

        assertThat(status).contains(ContactDeliveryStatus.FAILED);
        verify(automatedContactService).record(draft, ContactDeliveryStatus.FAILED);
        verify(observability)
                .notificationFailed(
                        NotificationTemplateKey.SERVICE_ORDER_READY,
                        DeliveryOrigin.TEMPLATE,
                        "waha",
                        FailureClass.DELIVERY_REJECTED);
    }

    @Test
    void shouldRecordFailedContactWithoutCallingProvider_whenCustomerHasNoPhone() {
        AutomatedContactService.Draft draft = draft(null);
        when(automatedContactService.prepare(any(), any(Integer.class), any(), any()))
                .thenReturn(Optional.of(draft));
        when(provider.name()).thenReturn("waha");

        assertThat(service.notifyCustomer(READY)).contains(ContactDeliveryStatus.FAILED);
        verify(provider, never()).send(any(), any());
        verify(automatedContactService).record(draft, ContactDeliveryStatus.FAILED);
        verify(observability)
                .notificationFailed(
                        NotificationTemplateKey.SERVICE_ORDER_READY,
                        DeliveryOrigin.TEMPLATE,
                        "waha",
                        FailureClass.MISSING_PHONE);
    }

    @Test
    void shouldMapUnexpectedFailureToUnexpectedClass_whenProviderThrowsSomethingElse() {
        AutomatedContactService.Draft draft = draft("11987654321");
        when(automatedContactService.prepare(any(), any(Integer.class), any(), any()))
                .thenReturn(Optional.of(draft));
        when(provider.name()).thenReturn("waha");
        doThrow(new IllegalStateException("boom")).when(provider).send(any(), any());

        assertThat(service.notifyCustomer(READY)).contains(ContactDeliveryStatus.FAILED);
        verify(observability)
                .notificationFailed(
                        NotificationTemplateKey.SERVICE_ORDER_READY,
                        DeliveryOrigin.TEMPLATE,
                        "waha",
                        FailureClass.UNEXPECTED);
    }

    @Test
    void shouldReportCustomOrigin_whenTheCallerSuppliesAMessage() {
        ServiceOrderNotificationService.Notification custom =
                new ServiceOrderNotificationService.Notification(
                        NotificationTemplateKey.SERVICE_ORDER_READY, 10, null, "Retire hoje");
        AutomatedContactService.Draft draft =
                new AutomatedContactService.Draft(
                        10, 2, 5, "11987654321", "Retire hoje", ServiceOrderStatusEnum.PRONTO);
        when(automatedContactService.prepare(
                        NotificationTemplateKey.SERVICE_ORDER_READY, 10, null, "Retire hoje"))
                .thenReturn(Optional.of(draft));
        when(provider.name()).thenReturn("waha");

        service.notifyCustomer(custom);

        verify(observability)
                .notificationSent(
                        NotificationTemplateKey.SERVICE_ORDER_READY, DeliveryOrigin.CUSTOM, "waha");
    }

    @Test
    void shouldDoNothing_whenThereIsNothingToSend() {
        when(automatedContactService.prepare(any(), any(Integer.class), any(), any()))
                .thenReturn(Optional.empty());

        assertThat(service.notifyCustomer(READY)).isEmpty();
        verify(provider, never()).send(any(), any());
        verify(automatedContactService, never()).record(any(), any());
        verify(observability, never()).notificationSent(any(), any(), any());
        verify(observability, never()).notificationFailed(any(), any(), any(), any());
    }

    @Test
    void shouldSwallowUnexpectedErrors_whenRecordingFails() {
        AutomatedContactService.Draft draft = draft("11987654321");
        when(automatedContactService.prepare(any(), any(Integer.class), any(), any()))
                .thenReturn(Optional.of(draft));
        when(automatedContactService.record(draft, ContactDeliveryStatus.SENT))
                .thenThrow(new IllegalStateException("db down"));
        when(provider.name()).thenReturn("waha");

        assertThat(service.notifyCustomer(READY)).isEmpty();
        verify(observability)
                .notificationSent(
                        NotificationTemplateKey.SERVICE_ORDER_READY,
                        DeliveryOrigin.TEMPLATE,
                        "waha");
    }
}
