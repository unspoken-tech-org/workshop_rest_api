package com.tproject.workshop.service;

import com.tproject.workshop.enums.ContactChannel;
import com.tproject.workshop.enums.ContactDeliveryStatus;
import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.model.CustomerContact;
import com.tproject.workshop.model.CustomerPhone;
import com.tproject.workshop.model.CustomerPhoneId;
import com.tproject.workshop.model.ServiceOrder;
import com.tproject.workshop.model.Technician;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.SkipReason;
import com.tproject.workshop.repository.CustomerContactRepository;
import com.tproject.workshop.repository.CustomerPhoneRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Database side of the automatic notifications: prepares the message (template, phone and
 * technician) and records the attempt as a {@code customer_contact}. The provider call happens
 * between the two, outside any transaction.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutomatedContactService {

    private final ServiceOrderRepository serviceOrderRepository;
    private final CustomerPhoneRepository customerPhoneRepository;
    private final CustomerContactRepository customerContactRepository;
    private final NotificationTemplateService notificationTemplateService;
    private final WhatsAppObservability observability;
    private final Clock clock;

    /** What will be sent and recorded; {@code phoneNumber} is null when the customer has none. */
    public record Draft(
            int orderId,
            Integer technicianId,
            Integer phoneId,
            String phoneNumber,
            String text,
            ServiceOrderStatusEnum deviceStatus) {}

    /**
     * Empty when nothing must be sent: unknown order, disabled template or no rendered text. The
     * technician is optional: orders created without one still notify, recording the contact
     * without an owner ({@code customer_contact.id_technician} is nullable since V25).
     */
    @Transactional(readOnly = true)
    public Optional<Draft> prepare(
            NotificationTemplateKey key, int orderId, Integer phoneId, String customMessage) {
        Optional<ServiceOrder> order = serviceOrderRepository.findById(orderId);
        if (order.isEmpty()) {
            observability.notificationSkipped(key, SkipReason.ORDER_NOT_FOUND);
            log.warn("WhatsApp notification {} skipped: order {} not found", key, orderId);
            return Optional.empty();
        }
        if (!notificationTemplateService.isEnabled(key)) {
            observability.notificationSkipped(key, SkipReason.TEMPLATE_DISABLED);
            log.info(
                    "WhatsApp notification {} skipped for order {}: template disabled",
                    key,
                    orderId);
            return Optional.empty();
        }
        Integer technicianId = technicianOf(order.get()).orElse(null);
        Optional<String> text =
                Optional.ofNullable(customMessage)
                        .map(String::trim)
                        .filter(message -> !message.isEmpty())
                        .or(() -> notificationTemplateService.renderForOrder(key, orderId));
        if (text.isEmpty()) {
            observability.notificationSkipped(key, SkipReason.EMPTY_TEXT);
            return Optional.empty();
        }
        Optional<CustomerPhone> phone = phoneOf(order.get(), phoneId);
        return Optional.of(
                new Draft(
                        orderId,
                        technicianId,
                        phone.map(p -> p.getPhone().getIdCellphone()).orElse(null),
                        phone.map(p -> p.getPhone().getNumber()).orElse(null),
                        text.get(),
                        order.get().getDeviceStatus()));
    }

    /**
     * Records the attempt. A FAILED contact keeps the text (for the manual wa.me fallback) and is
     * ignored as the order's latest contact until it is marked as sent manually.
     */
    @Transactional
    public CustomerContact record(Draft draft, ContactDeliveryStatus status) {
        CustomerContact contact = new CustomerContact();
        contact.setDeviceId(draft.orderId());
        contact.setTechnicianId(draft.technicianId());
        contact.setPhone(draft.phoneNumber());
        contact.setPhoneId(draft.phoneId());
        contact.setType(ContactChannel.MENSAGEM.wireValue());
        contact.setAutomated(true);
        contact.setDeliveryStatus(status);
        contact.setHasMadeContact(status == ContactDeliveryStatus.SENT);
        contact.setConversation(draft.text());
        contact.setDeviceStatus(draft.deviceStatus());
        contact.setLastContact(Timestamp.valueOf(LocalDateTime.now(clock)));
        return customerContactRepository.save(contact);
    }

    /** The order's technician or, without one, the technician of its latest contact. */
    private Optional<Integer> technicianOf(ServiceOrder order) {
        return Optional.ofNullable(order.getTechnician())
                .map(Technician::getId)
                .or(() ->
                        customerContactRepository
                                .findFirstByDeviceIdOrderByLastContactDescIdDesc(order.getId())
                                .map(CustomerContact::getTechnicianId));
    }

    /**
     * The requested phone when it belongs to the order's customer, otherwise the main phone (or the
     * first registered one).
     */
    private Optional<CustomerPhone> phoneOf(ServiceOrder order, Integer phoneId) {
        if (order.getCustomerDevice() == null || order.getCustomerDevice().getCustomer() == null) {
            return Optional.empty();
        }
        int customerId = order.getCustomerDevice().getCustomer().getIdCustomer();
        if (phoneId != null) {
            Optional<CustomerPhone> requested =
                    customerPhoneRepository.findById(new CustomerPhoneId(customerId, phoneId));
            if (requested.isPresent()) {
                return requested;
            }
            log.warn(
                    "Phone {} does not belong to customer {}; using the main phone",
                    phoneId,
                    customerId);
        }
        return customerPhoneRepository
                .findByCustomerIdCustomerAndIsMainTrue(customerId)
                .or(() ->
                        customerPhoneRepository.findByCustomerIdCustomer(customerId).stream()
                                .min(Comparator.comparing(p -> p.getPhone().getIdCellphone())));
    }
}
