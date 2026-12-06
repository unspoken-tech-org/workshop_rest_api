package com.tproject.workshop.service;

import com.tproject.workshop.dto.contact.CustomerContactInputDto;
import com.tproject.workshop.dto.contact.CustomerContactOutputDto;
import com.tproject.workshop.dto.technician.TechnicianResponseDto;
import com.tproject.workshop.enums.ContactChannel;
import com.tproject.workshop.enums.ContactDeliveryStatus;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.events.observability.ObservabilityEventCatalog;
import com.tproject.workshop.events.observability.ObservabilityEventContract;
import com.tproject.workshop.events.observability.ObservabilityEventRecorder;
import com.tproject.workshop.exception.BadRequestException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.model.CustomerContact;
import com.tproject.workshop.model.CustomerPhoneId;
import com.tproject.workshop.model.Phone;
import com.tproject.workshop.repository.CustomerContactRepository;
import com.tproject.workshop.repository.CustomerPhoneRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerContactService {

    private final CustomerContactRepository customerContactRepository;
    private final ServiceOrderCommands serviceOrderCommands;
    private final TechnicianService technicianService;
    private final PhoneService phoneService;
    private final CustomerPhoneRepository customerPhoneRepository;
    private final ObservabilityEventRecorder eventRecorder;
    private final Clock clock;

    @Transactional
    public CustomerContactOutputDto save(CustomerContactInputDto contact) {
        TechnicianResponseDto technician = technicianService.findByIdDto(contact.technicianId());
        ServiceOrderStatusEnum status = contact.deviceStatus();
        Optional<ContactChannel> channel = ContactChannel.fromNullable(contact.contactType());
        Phone linkedPhone = resolveLinkedPhone(contact.phoneId(), contact.deviceId());
        String phoneNumber = linkedPhone != null ? linkedPhone.getNumber() : contact.phoneNumber();
        validatePhoneIfNeeded(channel.orElse(null), phoneNumber);
        serviceOrderCommands.ensureOpenForContact(contact.deviceId());

        CustomerContact newContact = new CustomerContact();
        newContact.setAutomated(false);
        newContact.setDeliveryStatus(ContactDeliveryStatus.MANUAL);
        mapContactFields(newContact, contact, phoneNumber, channel.orElse(null), status);
        CustomerContact saved = customerContactRepository.save(newContact);
        updateDeviceStatusIfLatestContact(saved);
        recordContact(
                ObservabilityEventCatalog.CUSTOMER_CONTACT_REGISTERED,
                channel.orElse(null),
                saved,
                status);

        return toDto(saved, technician.name());
    }

    @Transactional
    public CustomerContactOutputDto update(int id, CustomerContactInputDto contact) {
        CustomerContact existingContact =
                customerContactRepository
                        .findById(id)
                        .orElseThrow(() -> NotFoundException.of("Contato", id));

        ServiceOrderStatusEnum previousStatus = existingContact.getDeviceStatus();
        TechnicianResponseDto technician = technicianService.findByIdDto(contact.technicianId());
        ServiceOrderStatusEnum status = contact.deviceStatus();
        Optional<ContactChannel> channel = ContactChannel.fromNullable(contact.contactType());
        Phone linkedPhone = resolveLinkedPhone(contact.phoneId(), contact.deviceId());
        String phoneNumber = linkedPhone != null ? linkedPhone.getNumber() : contact.phoneNumber();
        validatePhoneIfNeeded(channel.orElse(null), phoneNumber);
        serviceOrderCommands.ensureOpenForContact(existingContact.getDeviceId());
        if (existingContact.getDeviceId() != contact.deviceId()) {
            serviceOrderCommands.ensureOpenForContact(contact.deviceId());
        }

        mapContactFields(existingContact, contact, phoneNumber, channel.orElse(null), status);
        CustomerContact saved = customerContactRepository.save(existingContact);
        if (previousStatus != status) {
            updateDeviceStatusIfLatestContact(saved);
        }
        recordContact(
                ObservabilityEventCatalog.CUSTOMER_CONTACT_UPDATED,
                channel.orElse(null),
                saved,
                status);

        return toDto(saved, technician.name());
    }

    /**
     * Fallback manual de um envio automático que falhou: o técnico enviou a mensagem por fora
     * (wa.me). O contato passa a MANUAL, deixa de ser automatizado e vira o último contato da OS.
     */
    @Transactional
    public CustomerContactOutputDto markSentManually(int id) {
        CustomerContact contact =
                customerContactRepository
                        .findById(id)
                        .orElseThrow(() -> NotFoundException.of("Contato", id));
        if (contact.getDeliveryStatus() != ContactDeliveryStatus.FAILED) {
            throw new BadRequestException(
                    "Apenas contatos com envio automático falho podem ser marcados como enviados manualmente");
        }
        serviceOrderCommands.ensureOpenForContact(contact.getDeviceId());
        String technicianName = technicianNameOf(contact.getTechnicianId());

        contact.setDeliveryStatus(ContactDeliveryStatus.MANUAL);
        contact.setAutomated(false);
        contact.setHasMadeContact(true);
        contact.setLastContact(Timestamp.valueOf(LocalDateTime.now(clock)));
        CustomerContact saved = customerContactRepository.save(contact);
        recordContact(
                ObservabilityEventCatalog.CUSTOMER_CONTACT_UPDATED,
                ContactChannel.fromNullable(saved.getType()).orElse(null),
                saved,
                saved.getDeviceStatus());

        return toDto(saved, technicianName);
    }

    /** Automated contacts of orders without a technician have no owner to show. */
    private String technicianNameOf(Integer technicianId) {
        return technicianId != null ? technicianService.findByIdDto(technicianId).name() : null;
    }

    /**
     * O status informado no contato representa o aparelho no momento daquele contato. Só o contato
     * mais recente (por data, com desempate pelo id) pode refletir no status atual do aparelho;
     * corrigir ou registrar um contato antigo não reverte, por exemplo, um aparelho ENTREGUE.
     */
    private void updateDeviceStatusIfLatestContact(CustomerContact contact) {
        boolean isLatestContact =
                customerContactRepository
                        .findFirstByDeviceIdAndDeliveryStatusNotOrderByLastContactDescIdDesc(
                                contact.getDeviceId(), ContactDeliveryStatus.FAILED)
                        .map(latest -> latest.getId().equals(contact.getId()))
                        .orElse(false);

        if (isLatestContact) {
            serviceOrderCommands.applyContactStatus(
                    contact.getDeviceId(), contact.getDeviceStatus());
        }
    }

    private void recordContact(
            ObservabilityEventContract contract,
            ContactChannel channel,
            CustomerContact contact,
            ServiceOrderStatusEnum status) {
        String contactType = channel != null ? channel.observabilityValue() : "other";
        eventRecorder.record(
                contract,
                Map.of(
                        "contact.type", contactType,
                        "contact.made", String.valueOf(contact.isHasMadeContact()),
                        "status.new", status.name().toLowerCase(Locale.ROOT)));
    }

    private void validatePhoneIfNeeded(ContactChannel channel, String phoneNumber) {
        if (channel != null && channel.requiresPhone()) {
            if (phoneNumber == null || phoneNumber.isEmpty()) {
                throw new BadRequestException(
                        "O número de telefone deve ser fornecido para os tipos de contato: ligacao, mensagem");
            }
            phoneService.findByNumber(phoneNumber);
        }
    }

    private void mapContactFields(
            CustomerContact contact,
            CustomerContactInputDto dto,
            String phoneNumber,
            ContactChannel channel,
            ServiceOrderStatusEnum status) {
        contact.setDeviceId(dto.deviceId());
        contact.setTechnicianId(dto.technicianId());
        contact.setHasMadeContact(dto.contactStatus());
        contact.setConversation(dto.message());
        contact.setType(channel != null ? channel.wireValue() : null);
        contact.setPhone(phoneNumber);
        contact.setPhoneId(dto.phoneId());
        contact.setLastContact(parseContactDate(dto.contactDate()));
        contact.setDeviceStatus(status);
    }

    /**
     * The link is optional and, when informed, replaces the free-text number: the registered phone
     * is the source of truth for what was used and for the label shown on the service order.
     */
    /**
     * Unknown phone is 404; the linked phone must belong to the customer of the order (400
     * otherwise).
     */
    private Phone resolveLinkedPhone(Integer phoneId, int orderId) {
        if (phoneId == null) {
            return null;
        }
        Phone phone = phoneService.findById(phoneId);
        boolean belongsToCustomer =
                serviceOrderCommands
                        .customerIdOf(orderId)
                        .flatMap(customerId ->
                                customerPhoneRepository.findById(
                                        new CustomerPhoneId(customerId, phoneId)))
                        .isPresent();
        if (!belongsToCustomer) {
            throw new BadRequestException("O telefone informado não pertence ao cliente da OS");
        }
        return phone;
    }

    private Timestamp parseContactDate(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) {
            throw new BadRequestException(
                    "Formato de data inválido: '%s'. Use o padrão ISO 8601 (ex: 2025-08-31T19:55:13)",
                    rawDate);
        }
        try {
            return Timestamp.valueOf(LocalDateTime.parse(rawDate));
        } catch (DateTimeParseException ignored) {
            try {
                LocalDateTime localDateTime =
                        OffsetDateTime.parse(rawDate)
                                .atZoneSameInstant(clock.getZone())
                                .toLocalDateTime();
                return Timestamp.valueOf(localDateTime);
            } catch (DateTimeParseException e) {
                throw new BadRequestException(
                        String.format(
                                "Formato de data inválido: '%s'. Use o padrão ISO 8601 (ex: 2025-08-31T19:55:13)",
                                rawDate));
            }
        }
    }

    private CustomerContactOutputDto toDto(CustomerContact model, String technicianName) {
        return new CustomerContactOutputDto(
                model.getId(),
                model.getDeviceId(),
                model.getTechnicianId(),
                technicianName,
                model.getPhone(),
                model.getType(),
                model.isHasMadeContact(),
                model.getLastContact() != null ? model.getLastContact().toLocalDateTime() : null,
                model.getConversation(),
                model.getDeviceStatus());
    }
}
