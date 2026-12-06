package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tproject.workshop.enums.ContactDeliveryStatus;
import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.integration.support.TestClock;
import com.tproject.workshop.model.BrandsModelsTypes;
import com.tproject.workshop.model.Customer;
import com.tproject.workshop.model.CustomerContact;
import com.tproject.workshop.model.CustomerDevice;
import com.tproject.workshop.model.CustomerPhone;
import com.tproject.workshop.model.CustomerPhoneId;
import com.tproject.workshop.model.Phone;
import com.tproject.workshop.model.ServiceOrder;
import com.tproject.workshop.model.Technician;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability;
import com.tproject.workshop.notification.whatsapp.WhatsAppObservability.SkipReason;
import com.tproject.workshop.repository.CustomerContactRepository;
import com.tproject.workshop.repository.CustomerPhoneRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AutomatedContactServiceTest {

    private static final int ORDER_ID = 10;
    private static final int CUSTOMER_ID = 3;
    private static final NotificationTemplateKey READY =
            NotificationTemplateKey.SERVICE_ORDER_READY;

    @Mock private ServiceOrderRepository serviceOrderRepository;
    @Mock private CustomerPhoneRepository customerPhoneRepository;
    @Mock private CustomerContactRepository customerContactRepository;
    @Mock private NotificationTemplateService notificationTemplateService;
    @Mock private WhatsAppObservability observability;
    @Spy private Clock clock = TestClock.FIXED;

    @InjectMocks private AutomatedContactService service;

    private static ServiceOrder order(Technician technician) {
        Customer customer = new Customer();
        customer.setIdCustomer(CUSTOMER_ID);
        ServiceOrder order = new ServiceOrder();
        order.setId(ORDER_ID);
        order.assignCustomerDevice(
                new CustomerDevice(customer, new BrandsModelsTypes(), List.of()));
        order.setTechnician(technician);
        ReflectionTestUtils.setField(order, "deviceStatus", ServiceOrderStatusEnum.PRONTO);
        return order;
    }

    private static Technician technician(int id) {
        Technician technician = new Technician();
        technician.setId(id);
        return technician;
    }

    private static CustomerPhone phone(int id, String number, boolean main) {
        Phone phone = new Phone();
        phone.setIdCellphone(id);
        phone.setNumber(number);
        CustomerPhone customerPhone = new CustomerPhone();
        customerPhone.setId(new CustomerPhoneId(CUSTOMER_ID, id));
        customerPhone.setPhone(phone);
        customerPhone.setMain(main);
        return customerPhone;
    }

    private void stubOrder(Technician technician) {
        when(serviceOrderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order(technician)));
    }

    @Test
    void shouldRenderTemplateForMainPhone_whenNoPhoneIsRequested() {
        stubOrder(technician(2));
        when(notificationTemplateService.isEnabled(READY)).thenReturn(true);
        when(notificationTemplateService.renderForOrder(READY, ORDER_ID))
                .thenReturn(Optional.of("Pronto!"));
        when(customerPhoneRepository.findByCustomerIdCustomerAndIsMainTrue(CUSTOMER_ID))
                .thenReturn(Optional.of(phone(7, "11987654321", true)));

        Optional<AutomatedContactService.Draft> draft =
                service.prepare(READY, ORDER_ID, null, null);

        assertThat(draft)
                .contains(
                        new AutomatedContactService.Draft(
                                ORDER_ID,
                                2,
                                7,
                                "11987654321",
                                "Pronto!",
                                ServiceOrderStatusEnum.PRONTO));
    }

    @Test
    void shouldUseCustomMessageAndRequestedPhone_whenInformed() {
        stubOrder(technician(2));
        when(notificationTemplateService.isEnabled(READY)).thenReturn(true);
        when(customerPhoneRepository.findById(new CustomerPhoneId(CUSTOMER_ID, 8)))
                .thenReturn(Optional.of(phone(8, "11911112222", false)));

        Optional<AutomatedContactService.Draft> draft =
                service.prepare(READY, ORDER_ID, 8, "  Retire até sexta  ");

        assertThat(draft)
                .get()
                .satisfies(d -> {
                    assertThat(d.text()).isEqualTo("Retire até sexta");
                    assertThat(d.phoneId()).isEqualTo(8);
                    assertThat(d.phoneNumber()).isEqualTo("11911112222");
                });
        verify(notificationTemplateService, never()).renderForOrder(any(), any(Integer.class));
    }

    @Test
    void shouldFallBackToMainPhone_whenRequestedPhoneIsNotTheCustomers() {
        stubOrder(technician(2));
        when(notificationTemplateService.isEnabled(READY)).thenReturn(true);
        when(notificationTemplateService.renderForOrder(READY, ORDER_ID))
                .thenReturn(Optional.of("Pronto!"));
        when(customerPhoneRepository.findById(new CustomerPhoneId(CUSTOMER_ID, 99)))
                .thenReturn(Optional.empty());
        when(customerPhoneRepository.findByCustomerIdCustomerAndIsMainTrue(CUSTOMER_ID))
                .thenReturn(Optional.empty());
        when(customerPhoneRepository.findByCustomerIdCustomer(CUSTOMER_ID))
                .thenReturn(
                        List.of(phone(12, "11933334444", false), phone(11, "11955556666", false)));

        assertThat(service.prepare(READY, ORDER_ID, 99, null))
                .get()
                .extracting(AutomatedContactService.Draft::phoneId)
                .isEqualTo(11);
    }

    @Test
    void shouldSkip_whenTemplateIsDisabledEvenWithCustomMessage() {
        stubOrder(technician(2));
        when(notificationTemplateService.isEnabled(READY)).thenReturn(false);

        assertThat(service.prepare(READY, ORDER_ID, null, "Mensagem")).isEmpty();
        verify(observability).notificationSkipped(READY, SkipReason.TEMPLATE_DISABLED);
    }

    @Test
    void shouldSkipAndReportReason_whenTheOrderDoesNotExist() {
        when(serviceOrderRepository.findById(ORDER_ID)).thenReturn(Optional.empty());

        assertThat(service.prepare(READY, ORDER_ID, null, null)).isEmpty();
        verify(observability).notificationSkipped(READY, SkipReason.ORDER_NOT_FOUND);
    }

    @Test
    void shouldSkipAndReportReason_whenThereIsNoTextToSend() {
        stubOrder(technician(2));
        when(notificationTemplateService.isEnabled(READY)).thenReturn(true);
        when(notificationTemplateService.renderForOrder(READY, ORDER_ID))
                .thenReturn(Optional.empty());

        assertThat(service.prepare(READY, ORDER_ID, null, "   ")).isEmpty();
        verify(observability).notificationSkipped(READY, SkipReason.EMPTY_TEXT);
    }

    @Test
    void shouldUseLatestContactTechnician_whenOrderHasNone() {
        stubOrder(null);
        when(notificationTemplateService.isEnabled(READY)).thenReturn(true);
        when(notificationTemplateService.renderForOrder(READY, ORDER_ID))
                .thenReturn(Optional.of("Pronto!"));
        CustomerContact previous = new CustomerContact();
        previous.setTechnicianId(4);
        when(customerContactRepository.findFirstByDeviceIdOrderByLastContactDescIdDesc(ORDER_ID))
                .thenReturn(Optional.of(previous));
        when(customerPhoneRepository.findByCustomerIdCustomerAndIsMainTrue(CUSTOMER_ID))
                .thenReturn(Optional.empty());
        when(customerPhoneRepository.findByCustomerIdCustomer(CUSTOMER_ID)).thenReturn(List.of());

        assertThat(service.prepare(READY, ORDER_ID, null, null))
                .get()
                .satisfies(d -> {
                    assertThat(d.technicianId()).isEqualTo(4);
                    assertThat(d.phoneNumber()).isNull();
                });
    }

    @Test
    void shouldPrepareOwnerlessDraft_whenOrderAndLatestContactHaveNoTechnician() {
        stubOrder(null);
        when(notificationTemplateService.isEnabled(READY)).thenReturn(true);
        when(notificationTemplateService.renderForOrder(READY, ORDER_ID))
                .thenReturn(Optional.of("Pronto!"));
        when(customerContactRepository.findFirstByDeviceIdOrderByLastContactDescIdDesc(ORDER_ID))
                .thenReturn(Optional.empty());
        when(customerPhoneRepository.findByCustomerIdCustomerAndIsMainTrue(CUSTOMER_ID))
                .thenReturn(Optional.of(phone(7, "11987654321", true)));

        assertThat(service.prepare(READY, ORDER_ID, null, null))
                .contains(
                        new AutomatedContactService.Draft(
                                ORDER_ID,
                                null,
                                7,
                                "11987654321",
                                "Pronto!",
                                ServiceOrderStatusEnum.PRONTO));
    }

    @Test
    void shouldRecordOwnerlessContact_whenOrderHasNoTechnician() {
        when(customerContactRepository.save(any(CustomerContact.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        AutomatedContactService.Draft draft =
                new AutomatedContactService.Draft(
                        ORDER_ID, null, null, null, "Pronto!", ServiceOrderStatusEnum.PRONTO);

        CustomerContact contact = service.record(draft, ContactDeliveryStatus.FAILED);

        assertThat(contact.getTechnicianId()).isNull();
        assertThat(contact.isAutomated()).isTrue();
        assertThat(contact.getDeliveryStatus()).isEqualTo(ContactDeliveryStatus.FAILED);
    }

    @Test
    void shouldRecordAutomatedMessageContact_whenRecording() {
        when(customerContactRepository.save(any(CustomerContact.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        AutomatedContactService.Draft draft =
                new AutomatedContactService.Draft(
                        ORDER_ID, 2, 7, "11987654321", "Pronto!", ServiceOrderStatusEnum.PRONTO);

        CustomerContact contact = service.record(draft, ContactDeliveryStatus.FAILED);

        assertThat(contact.isAutomated()).isTrue();
        assertThat(contact.getDeliveryStatus()).isEqualTo(ContactDeliveryStatus.FAILED);
        assertThat(contact.getType()).isEqualTo("mensagem");
        assertThat(contact.getConversation()).isEqualTo("Pronto!");
        assertThat(contact.getPhoneId()).isEqualTo(7);
        assertThat(contact.getDeviceId()).isEqualTo(ORDER_ID);
        assertThat(contact.isHasMadeContact()).isFalse();
        assertThat(contact.getLastContact().toLocalDateTime())
                .isEqualTo(LocalDateTime.now(TestClock.FIXED));
    }
}
