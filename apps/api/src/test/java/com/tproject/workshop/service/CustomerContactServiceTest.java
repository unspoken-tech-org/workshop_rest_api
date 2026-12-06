package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.tproject.workshop.dto.contact.CustomerContactInputDto;
import com.tproject.workshop.dto.contact.CustomerContactOutputDto;
import com.tproject.workshop.dto.technician.TechnicianResponseDto;
import com.tproject.workshop.enums.ContactDeliveryStatus;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.events.observability.ObservabilityEventRecorder;
import com.tproject.workshop.exception.BadRequestException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.exception.ServiceOrderConflictException;
import com.tproject.workshop.integration.support.TestClock;
import com.tproject.workshop.model.CustomerContact;
import com.tproject.workshop.model.CustomerPhone;
import com.tproject.workshop.model.CustomerPhoneId;
import com.tproject.workshop.model.Phone;
import com.tproject.workshop.repository.CustomerContactRepository;
import com.tproject.workshop.repository.CustomerPhoneRepository;
import com.tproject.workshop.support.fixtures.CustomerContactTestBuilder;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CustomerContactServiceTest {

    private static final int DEVICE_ID = 1;

    @Mock private CustomerContactRepository customerContactRepository;
    @Mock private ServiceOrderCommands serviceOrderCommands;
    @Mock private TechnicianService technicianService;
    @Mock private PhoneService phoneService;
    @Mock private CustomerPhoneRepository customerPhoneRepository;
    @Mock private ObservabilityEventRecorder eventRecorder;
    @Spy private Clock clock = TestClock.FIXED;

    @InjectMocks private CustomerContactService customerContactService;

    private void stubTechnician() {
        when(technicianService.findByIdDto(anyInt()))
                .thenReturn(new TechnicianResponseDto(2, "Tecnico", "T002"));
    }

    private static final int CUSTOMER_ID = 3;

    private void stubPhoneOwnership(int phoneId) {
        when(serviceOrderCommands.customerIdOf(DEVICE_ID)).thenReturn(Optional.of(CUSTOMER_ID));
        when(customerPhoneRepository.findById(new CustomerPhoneId(CUSTOMER_ID, phoneId)))
                .thenReturn(Optional.of(new CustomerPhone()));
    }

    private void stubSaveAndTechnician() {
        stubTechnician();
        stubSave();
    }

    private void stubSave() {
        when(customerContactRepository.save(any(CustomerContact.class)))
                .thenAnswer(invocation -> {
                    CustomerContact contact = invocation.getArgument(0);
                    if (contact.getId() == null) {
                        contact.setId(10);
                    }
                    return contact;
                });
    }

    @Test
    void save_shouldUpdateDeviceStatus_whenNewContactIsTheLatest() {
        stubSaveAndTechnician();
        when(customerContactRepository
                        .findFirstByDeviceIdAndDeliveryStatusNotOrderByLastContactDescIdDesc(
                                DEVICE_ID, ContactDeliveryStatus.FAILED))
                .thenAnswer(invocation ->
                        Optional.of(contactWithId(10, ServiceOrderStatusEnum.PRONTO)));

        customerContactService.save(input("pronto", "2026-06-03T10:00:00"));

        verify(serviceOrderCommands).ensureOpenForContact(DEVICE_ID);
        verify(serviceOrderCommands).applyContactStatus(DEVICE_ID, ServiceOrderStatusEnum.PRONTO);
    }

    @Test
    void save_shouldNotUpdateDeviceStatus_whenBackdatedContactIsNotTheLatest() {
        stubSaveAndTechnician();
        when(customerContactRepository
                        .findFirstByDeviceIdAndDeliveryStatusNotOrderByLastContactDescIdDesc(
                                DEVICE_ID, ContactDeliveryStatus.FAILED))
                .thenReturn(Optional.of(contactWithId(5, ServiceOrderStatusEnum.ENTREGUE)));

        customerContactService.save(input("em_andamento", "2024-01-01T10:00:00"));

        verify(serviceOrderCommands, never())
                .applyContactStatus(anyInt(), any(ServiceOrderStatusEnum.class));
    }

    @Test
    void save_shouldThrowNotFound_whenDeviceDoesNotExist() {
        doThrow(new NotFoundException("Aparelho com id 1 não encontrado"))
                .when(serviceOrderCommands)
                .ensureOpenForContact(DEVICE_ID);

        assertThatThrownBy(
                        () -> customerContactService.save(input("pronto", "2026-06-03T10:00:00")))
                .isInstanceOf(NotFoundException.class);
        verify(customerContactRepository, never()).save(any());
    }

    @Test
    void update_shouldNotRevertDeviceStatus_whenEditingAnOldContact() {
        stubSaveAndTechnician();
        CustomerContact oldContact = contactWithId(3, ServiceOrderStatusEnum.EM_ANDAMENTO);
        when(customerContactRepository.findById(3)).thenReturn(Optional.of(oldContact));
        when(customerContactRepository
                        .findFirstByDeviceIdAndDeliveryStatusNotOrderByLastContactDescIdDesc(
                                DEVICE_ID, ContactDeliveryStatus.FAILED))
                .thenReturn(Optional.of(contactWithId(7, ServiceOrderStatusEnum.ENTREGUE)));

        customerContactService.update(3, input("aguardando", "2024-01-10T09:00:00"));

        verify(serviceOrderCommands, never())
                .applyContactStatus(anyInt(), any(ServiceOrderStatusEnum.class));
    }

    @Test
    void update_shouldNotTouchDeviceStatus_whenContactStatusDidNotChange() {
        stubSaveAndTechnician();
        CustomerContact latestContact = contactWithId(7, ServiceOrderStatusEnum.EM_ANDAMENTO);
        when(customerContactRepository.findById(7)).thenReturn(Optional.of(latestContact));

        customerContactService.update(7, input("em_andamento", "2026-06-03T10:00:00"));

        verify(serviceOrderCommands, never())
                .applyContactStatus(anyInt(), any(ServiceOrderStatusEnum.class));
        verify(customerContactRepository, never())
                .findFirstByDeviceIdAndDeliveryStatusNotOrderByLastContactDescIdDesc(
                        anyInt(), any());
    }

    @Test
    void update_shouldUpdateDeviceStatus_whenLatestContactStatusChanges() {
        stubSaveAndTechnician();
        CustomerContact latestContact = contactWithId(7, ServiceOrderStatusEnum.EM_ANDAMENTO);
        when(customerContactRepository.findById(7)).thenReturn(Optional.of(latestContact));
        when(customerContactRepository
                        .findFirstByDeviceIdAndDeliveryStatusNotOrderByLastContactDescIdDesc(
                                DEVICE_ID, ContactDeliveryStatus.FAILED))
                .thenReturn(Optional.of(latestContact));

        customerContactService.update(7, input("pronto", "2026-06-03T10:00:00"));

        verify(serviceOrderCommands).applyContactStatus(DEVICE_ID, ServiceOrderStatusEnum.PRONTO);
    }

    @Test
    void save_shouldRejectContactOnClosedOrder() {
        stubTechnician();
        doThrow(ServiceOrderConflictException.closed(DEVICE_ID))
                .when(serviceOrderCommands)
                .ensureOpenForContact(DEVICE_ID);

        assertThatThrownBy(
                        () -> customerContactService.save(input("pronto", "2026-06-03T10:00:00")))
                .isInstanceOf(ServiceOrderConflictException.class);
        verify(customerContactRepository, never()).save(any());
        verify(serviceOrderCommands, never())
                .applyContactStatus(anyInt(), any(ServiceOrderStatusEnum.class));
    }

    @Test
    void update_shouldRejectEditingContactOfClosedOrder() {
        stubTechnician();
        when(customerContactRepository.findById(7))
                .thenReturn(Optional.of(contactWithId(7, ServiceOrderStatusEnum.ENTREGUE)));
        doThrow(ServiceOrderConflictException.closed(DEVICE_ID))
                .when(serviceOrderCommands)
                .ensureOpenForContact(DEVICE_ID);

        assertThatThrownBy(() ->
                        customerContactService.update(7, input("pronto", "2026-06-03T10:00:00")))
                .isInstanceOf(ServiceOrderConflictException.class);
        verify(customerContactRepository, never()).save(any());
    }

    @Test
    void save_shouldHandleNullContactTypeWithoutNpeAndParseUtcZDate() {
        stubSaveAndTechnician();
        when(customerContactRepository
                        .findFirstByDeviceIdAndDeliveryStatusNotOrderByLastContactDescIdDesc(
                                DEVICE_ID, ContactDeliveryStatus.FAILED))
                .thenAnswer(invocation ->
                        Optional.of(contactWithId(10, ServiceOrderStatusEnum.EM_ANDAMENTO)));

        CustomerContactInputDto dto =
                new CustomerContactInputDto(
                        DEVICE_ID,
                        null,
                        2,
                        null,
                        "teste",
                        true,
                        ServiceOrderStatusEnum.EM_ANDAMENTO,
                        "2025-08-31T19:55:13Z",
                        null);
        var saved = customerContactService.save(dto);

        Timestamp expectedTimestamp =
                Timestamp.valueOf(
                        OffsetDateTime.parse("2025-08-31T19:55:13Z")
                                .atZoneSameInstant(TestClock.DEFAULT_ZONE)
                                .toLocalDateTime());
        Assertions.assertThat(saved.lastContact()).isEqualTo(expectedTimestamp.toLocalDateTime());
        verify(phoneService, never()).findByNumber(anyString());
    }

    @Test
    void save_shouldNormalizeContactChannelAndRequirePhoneForLigacao() {
        CustomerContactInputDto dto =
                new CustomerContactInputDto(
                        DEVICE_ID,
                        "Ligação",
                        2,
                        null,
                        "teste",
                        true,
                        ServiceOrderStatusEnum.EM_ANDAMENTO,
                        "2025-08-31T19:55:13",
                        null);

        assertThatThrownBy(() -> customerContactService.save(dto))
                .isInstanceOf(BadRequestException.class);
        verify(customerContactRepository, never()).save(any());
    }

    @Test
    void save_shouldRejectUnknownContactChannel() {
        CustomerContactInputDto dto =
                new CustomerContactInputDto(
                        DEVICE_ID,
                        "pombo_correio",
                        2,
                        null,
                        "teste",
                        true,
                        ServiceOrderStatusEnum.EM_ANDAMENTO,
                        "2025-08-31T19:55:13",
                        null);

        assertThatThrownBy(() -> customerContactService.save(dto))
                .isInstanceOf(BadRequestException.class);
        verify(customerContactRepository, never()).save(any());
    }

    @Test
    void save_shouldLinkRegisteredPhone_whenPhoneIdIsInformed() {
        stubSaveAndTechnician();
        stubPhoneOwnership(12);
        when(phoneService.findById(12)).thenReturn(phone(12, "44987654321"));

        CustomerContactOutputDto saved =
                customerContactService.save(inputWithPhoneId(12, "mensagem", null));

        assertThat(saved.phone()).isEqualTo("44987654321");
        verify(phoneService).findByNumber("44987654321");
    }

    @Test
    void save_shouldPreferLinkedPhoneNumber_whenNumberAndPhoneIdAreInformed() {
        stubSaveAndTechnician();
        stubPhoneOwnership(12);
        when(phoneService.findById(12)).thenReturn(phone(12, "44987654321"));

        CustomerContactOutputDto saved =
                customerContactService.save(inputWithPhoneId(12, "mensagem", "11999998888"));

        assertThat(saved.phone()).isEqualTo("44987654321");
    }

    @Test
    void save_shouldRejectPhoneOfAnotherCustomer() {
        stubTechnician();
        when(serviceOrderCommands.customerIdOf(DEVICE_ID)).thenReturn(Optional.of(CUSTOMER_ID));
        when(customerPhoneRepository.findById(new CustomerPhoneId(CUSTOMER_ID, 50)))
                .thenReturn(Optional.empty());
        when(phoneService.findById(50)).thenReturn(phone(50, "44911112222"));

        assertThatThrownBy(() ->
                        customerContactService.save(inputWithPhoneId(50, "pessoalmente", null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("O telefone informado não pertence ao cliente da OS");
        verify(customerContactRepository, never()).save(any());
    }

    @Test
    void save_shouldStoreManualDeliveryMetadata_forTechnicianContacts() {
        stubSaveAndTechnician();

        customerContactService.save(input("em_andamento", "2026-06-03T10:00:00"));

        ArgumentCaptor<CustomerContact> captor = ArgumentCaptor.forClass(CustomerContact.class);
        verify(customerContactRepository).save(captor.capture());
        assertThat(captor.getValue().isAutomated()).isFalse();
        assertThat(captor.getValue().getDeliveryStatus()).isEqualTo(ContactDeliveryStatus.MANUAL);
    }

    @Test
    void save_shouldThrowNotFound_whenLinkedPhoneDoesNotExist() {
        stubTechnician();
        when(phoneService.findById(99))
                .thenThrow(new NotFoundException("O telefone informado não está cadastrado"));

        assertThatThrownBy(() ->
                        customerContactService.save(inputWithPhoneId(99, "pessoalmente", null)))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("O telefone informado não está cadastrado");
        verify(customerContactRepository, never()).save(any());
    }

    @Test
    void update_shouldPreserveAutomatedDeliveryMetadata_whenEditing() {
        stubSaveAndTechnician();
        CustomerContact contact = contactWithId(7, ServiceOrderStatusEnum.EM_ANDAMENTO);
        contact.setAutomated(true);
        contact.setDeliveryStatus(ContactDeliveryStatus.FAILED);
        when(customerContactRepository.findById(7)).thenReturn(Optional.of(contact));

        customerContactService.update(7, input("pronto", "2026-06-03T10:00:00"));

        ArgumentCaptor<CustomerContact> captor = ArgumentCaptor.forClass(CustomerContact.class);
        verify(customerContactRepository).save(captor.capture());
        assertThat(captor.getValue().isAutomated()).isTrue();
        assertThat(captor.getValue().getDeliveryStatus()).isEqualTo(ContactDeliveryStatus.FAILED);
    }

    private static CustomerContactInputDto input(String deviceStatus, String contactDate) {
        return new CustomerContactInputDto(
                DEVICE_ID,
                "pessoalmente",
                2,
                null,
                "teste",
                true,
                ServiceOrderStatusEnum.fromString(deviceStatus),
                contactDate,
                null);
    }

    private static CustomerContactInputDto inputWithPhoneId(
            Integer phoneId, String channel, String phoneNumber) {
        return new CustomerContactInputDto(
                DEVICE_ID,
                channel,
                2,
                phoneNumber,
                "teste",
                true,
                ServiceOrderStatusEnum.EM_ANDAMENTO,
                "2026-06-03T10:00:00",
                phoneId);
    }

    private static Phone phone(int id, String number) {
        return Phone.builder().idCellphone(id).number(number).build();
    }

    private static CustomerContact contactWithId(int id, ServiceOrderStatusEnum status) {
        return CustomerContactTestBuilder.aCustomerContact()
                .withId(id)
                .withDeviceId(DEVICE_ID)
                .withStatus(status)
                .build();
    }

    @Test
    void markSentManually_shouldTurnFailedAutomaticContactIntoManual() {
        stubSaveAndTechnician();
        CustomerContact failed = contactWithId(9, ServiceOrderStatusEnum.PRONTO);
        failed.setTechnicianId(2);
        failed.setAutomated(true);
        failed.setDeliveryStatus(ContactDeliveryStatus.FAILED);
        failed.setType("mensagem");
        failed.setConversation("Seu aparelho está pronto");
        failed.setLastContact(Timestamp.valueOf("2026-01-01 08:00:00"));
        when(customerContactRepository.findById(9)).thenReturn(Optional.of(failed));

        CustomerContactOutputDto result = customerContactService.markSentManually(9);

        verify(serviceOrderCommands).ensureOpenForContact(DEVICE_ID);
        assertThat(failed.getDeliveryStatus()).isEqualTo(ContactDeliveryStatus.MANUAL);
        assertThat(failed.isAutomated()).isFalse();
        assertThat(failed.isHasMadeContact()).isTrue();
        assertThat(failed.getLastContact().toLocalDateTime())
                .isEqualTo(LocalDateTime.now(TestClock.FIXED));
        assertThat(result.conversation()).isEqualTo("Seu aparelho está pronto");
        verify(serviceOrderCommands, never())
                .applyContactStatus(anyInt(), any(ServiceOrderStatusEnum.class));
    }

    @Test
    void markSentManually_shouldNotLookUpTechnician_whenContactHasNoOwner() {
        stubSave();
        CustomerContact failed = contactWithId(9, ServiceOrderStatusEnum.PRONTO);
        failed.setTechnicianId(null);
        failed.setAutomated(true);
        failed.setDeliveryStatus(ContactDeliveryStatus.FAILED);
        failed.setType("mensagem");
        failed.setConversation("Recebemos sua OS");
        when(customerContactRepository.findById(9)).thenReturn(Optional.of(failed));

        CustomerContactOutputDto result = customerContactService.markSentManually(9);

        assertThat(failed.getDeliveryStatus()).isEqualTo(ContactDeliveryStatus.MANUAL);
        assertThat(result.technicianId()).isNull();
        assertThat(result.technicianName()).isNull();
        verifyNoInteractions(technicianService);
    }

    @Test
    void markSentManually_shouldRejectContactThatDidNotFail() {
        CustomerContact sent = contactWithId(9, ServiceOrderStatusEnum.PRONTO);
        sent.setDeliveryStatus(ContactDeliveryStatus.SENT);
        when(customerContactRepository.findById(9)).thenReturn(Optional.of(sent));

        assertThatThrownBy(() -> customerContactService.markSentManually(9))
                .isInstanceOf(BadRequestException.class);
        verify(customerContactRepository, never()).save(any());
    }
}
