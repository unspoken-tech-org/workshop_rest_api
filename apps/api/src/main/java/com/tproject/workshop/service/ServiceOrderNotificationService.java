package com.tproject.workshop.service;

import com.tproject.workshop.enums.ContactDeliveryStatus;
import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.notification.whatsapp.WhatsAppNotificationProvider;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.DeliveryOrigin;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.FailureClass;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Automatic WhatsApp notifications of service orders (8.5). Runs after the order command has
 * committed, on the async executor, and never throws: a provider failure becomes a FAILED contact.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ServiceOrderNotificationService {

    private final AutomatedContactService automatedContactService;
    private final WhatsAppNotificationProvider provider;
    private final WhatsAppObservability observability;

    /** One notification request; {@code customMessage} replaces the template text when set. */
    public record Notification(
            NotificationTemplateKey key, int orderId, Integer phoneId, String customMessage) {}

    @Async
    public void notifyCustomerAsync(Notification notification) {
        notifyCustomer(notification);
    }

    /** Synchronous body of {@link #notifyCustomerAsync}; returns the recorded status, if any. */
    public Optional<ContactDeliveryStatus> notifyCustomer(Notification notification) {
        DeliveryOrigin origin = DeliveryOrigin.of(notification.customMessage());
        try {
            return automatedContactService
                    .prepare(
                            notification.key(),
                            notification.orderId(),
                            notification.phoneId(),
                            notification.customMessage())
                    .map(draft -> {
                        ContactDeliveryStatus status = deliver(notification, draft, origin);
                        automatedContactService.record(draft, status);
                        return status;
                    });
        } catch (RuntimeException e) {
            // No message text or exception message: this logger is shipped to Loki.
            log.warn(
                    "WhatsApp notification {} for order {} could not be processed ({})",
                    notification.key(),
                    notification.orderId(),
                    e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private ContactDeliveryStatus deliver(
            Notification notification, AutomatedContactService.Draft draft, DeliveryOrigin origin) {
        if (draft.phoneNumber() == null) {
            observability.notificationFailed(
                    notification.key(), origin, provider.name(), FailureClass.MISSING_PHONE);
            log.warn(
                    "WhatsApp notification {} for order {} not sent: customer has no phone",
                    notification.key(),
                    notification.orderId());
            return ContactDeliveryStatus.FAILED;
        }
        try {
            provider.send(draft.phoneNumber(), draft.text());
            observability.notificationSent(notification.key(), origin, provider.name());
            return ContactDeliveryStatus.SENT;
        } catch (RuntimeException e) {
            // The delivery exception message can carry the phone number: never log it.
            observability.notificationFailed(
                    notification.key(), origin, provider.name(), FailureClass.of(e));
            log.warn(
                    "WhatsApp notification {} for order {} failed on provider {} ({})",
                    notification.key(),
                    notification.orderId(),
                    provider.name(),
                    e.getClass().getSimpleName());
            return ContactDeliveryStatus.FAILED;
        }
    }
}
