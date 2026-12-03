package com.tproject.workshop.service;

import com.tproject.workshop.enums.ContactDeliveryStatus;
import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.notification.whatsapp.WhatsAppNotificationProvider;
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

    /** One notification request; {@code customMessage} replaces the template text when set. */
    public record Notification(
            NotificationTemplateKey key, int orderId, Integer phoneId, String customMessage) {}

    @Async
    public void notifyCustomerAsync(Notification notification) {
        notifyCustomer(notification);
    }

    /** Synchronous body of {@link #notifyCustomerAsync}; returns the recorded status, if any. */
    public Optional<ContactDeliveryStatus> notifyCustomer(Notification notification) {
        try {
            return automatedContactService
                    .prepare(
                            notification.key(),
                            notification.orderId(),
                            notification.phoneId(),
                            notification.customMessage())
                    .map(draft -> {
                        ContactDeliveryStatus status = deliver(notification, draft);
                        automatedContactService.record(draft, status);
                        return status;
                    });
        } catch (RuntimeException e) {
            log.error(
                    "WhatsApp notification {} for order {} could not be processed",
                    notification.key(),
                    notification.orderId(),
                    e);
            return Optional.empty();
        }
    }

    private ContactDeliveryStatus deliver(
            Notification notification, AutomatedContactService.Draft draft) {
        if (draft.phoneNumber() == null) {
            log.warn(
                    "WhatsApp notification {} for order {} not sent: customer has no phone",
                    notification.key(),
                    notification.orderId());
            return ContactDeliveryStatus.FAILED;
        }
        try {
            provider.send(draft.phoneNumber(), draft.text());
            return ContactDeliveryStatus.SENT;
        } catch (RuntimeException e) {
            log.error(
                    "WhatsApp notification {} for order {} failed on provider {}: {}",
                    notification.key(),
                    notification.orderId(),
                    provider.name(),
                    e.getMessage(),
                    e);
            return ContactDeliveryStatus.FAILED;
        }
    }
}
