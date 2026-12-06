package com.tproject.workshop.integration.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.dto.cellphone.InputPhoneDto;
import com.tproject.workshop.dto.customer.CustomerOutputDto;
import com.tproject.workshop.dto.customer.InputCustomerDtoRecord;
import com.tproject.workshop.dto.serviceorder.TypeBrandModelInputDtoRecord;
import com.tproject.workshop.enums.PaymentCategoryEnum;
import com.tproject.workshop.enums.PaymentMethodEnum;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.events.ServiceOrderViewedEvent;
import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.model.BrandsModelsTypes;
import com.tproject.workshop.model.Customer;
import com.tproject.workshop.model.CustomerDevice;
import com.tproject.workshop.model.Payment;
import com.tproject.workshop.model.ServiceOrder;
import com.tproject.workshop.repository.CustomerDeviceRepository;
import com.tproject.workshop.repository.CustomerRepository;
import com.tproject.workshop.repository.PaymentRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import com.tproject.workshop.service.CustomerService;
import com.tproject.workshop.service.ServiceOrderViewedEventListener;
import com.tproject.workshop.service.TypesBrandsModelsService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

class DomainIntegrityIT extends AbstractIntegrationTest {

    @Autowired private CustomerService customerService;

    @Autowired private CustomerRepository customerRepository;

    @Autowired private ServiceOrderRepository serviceOrderRepository;

    @Autowired private CustomerDeviceRepository customerDeviceRepository;

    @Autowired private PaymentRepository paymentRepository;

    @Autowired private TypesBrandsModelsService typesBrandsModelsService;

    @Autowired private ServiceOrderViewedEventListener serviceOrderViewedEventListener;

    @Autowired private EntityManager entityManager;

    @Test
    @DisplayName(
            "Per-customer phone alias should isolate Customer A from Customer B editing a shared phone")
    void shouldIsolatePhoneAliasPerCustomer() {
        String sharedNumber = "11988887777";

        CustomerOutputDto customerA =
                customerService.saveCustomer(
                        new InputCustomerDtoRecord(
                                "Cliente A",
                                "31781477051",
                                "M",
                                "a@example.com",
                                List.of(new InputPhoneDto(null, "Casa A", sharedNumber, true)),
                                null));

        CustomerOutputDto customerB =
                customerService.saveCustomer(
                        new InputCustomerDtoRecord(
                                "Cliente B",
                                "75386544020",
                                "F",
                                "b@example.com",
                                List.of(
                                        new InputPhoneDto(null, "Principal B", "11988886666", true),
                                        new InputPhoneDto(null, "Trabalho B", sharedNumber, false)),
                                null));

        // Customer B updates their alias for the shared phone
        customerService.updateCustomer(
                customerB.getCustomerId(),
                new InputCustomerDtoRecord(
                        "Cliente B",
                        "75386544020",
                        "F",
                        "b@example.com",
                        List.of(
                                new InputPhoneDto(null, "Principal B", "11988886666", true),
                                new InputPhoneDto(null, "Celular B", sharedNumber, false)),
                        null));

        CustomerOutputDto reloadedA = customerService.findById(customerA.getCustomerId());
        CustomerOutputDto reloadedB = customerService.findById(customerB.getCustomerId());
        CustomerOutputDto reloadedAJpa =
                customerService.findByIdUsingJpa(customerA.getCustomerId());

        assertThat(reloadedA.getPhones()).extracting("name").containsExactly("Casa A");
        assertThat(reloadedAJpa.getPhones()).extracting("name").containsExactly("Casa A");
        assertThat(reloadedB.getPhones())
                .extracting("name")
                .containsExactlyInAnyOrder("Principal B", "Celular B");
    }

    @Test
    @DisplayName(
            "ServiceOrderViewedEventListener should update last_viewed_at without modifying last_update or version")
    void shouldUpdateLastViewedAtWithoutTouchingLastUpdateOrVersion() {
        Customer customer =
                customerRepository.saveAndFlush(
                        Customer.builder()
                                .name("Viewer Customer")
                                .cpf("46203912042")
                                .gender("M")
                                .email("viewer@example.com")
                                .build());

        BrandsModelsTypes bmt =
                typesBrandsModelsService.createOrReturnExistentBrandModelType(
                        new TypeBrandModelInputDtoRecord("Celular", "Samsung", "A54"));

        CustomerDevice physicalDevice =
                customerDeviceRepository.saveAndFlush(new CustomerDevice(customer, bmt, List.of()));
        ServiceOrder device = new ServiceOrder();
        device.assignCustomerDevice(physicalDevice);
        device.setProblem("Tela");
        device.setBudgetFee(BigDecimal.ZERO);
        ReflectionTestUtils.setField(device, "deviceStatus", ServiceOrderStatusEnum.NOVO);
        ReflectionTestUtils.setField(device, "entryDate", Timestamp.from(Instant.now()));
        ServiceOrder saved = serviceOrderRepository.saveAndFlush(device);

        Timestamp originalLastUpdate = saved.getLastUpdate();
        Long originalVersion = saved.getVersion();

        serviceOrderViewedEventListener.onServiceOrderViewed(
                new ServiceOrderViewedEvent(this, saved.getId()));

        ServiceOrder afterView = null;
        Instant deadline = Instant.now().plusSeconds(3);
        while (Instant.now().isBefore(deadline)) {
            entityManager.clear();
            afterView = serviceOrderRepository.findById(saved.getId()).orElseThrow();
            if (afterView.getLastViewedAt() != null) {
                break;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        assertThat(afterView).isNotNull();
        assertThat(afterView.getLastViewedAt()).isNotNull();
        assertThat(afterView.getLastUpdate()).isEqualTo(originalLastUpdate);
        assertThat(afterView.getVersion()).isEqualTo(originalVersion);
    }

    @Test
    @DisplayName(
            "Optimistic locking @Version should reject stale updates on Device, Customer, and Payment")
    void shouldRejectStaleVersionUpdatesWithOptimisticLocking() {
        Customer customer =
                customerRepository.saveAndFlush(
                        Customer.builder()
                                .name("Versioned Customer")
                                .cpf("45931651055")
                                .gender("F")
                                .email("version@example.com")
                                .build());

        Customer staleCustomer =
                Customer.builder()
                        .idCustomer(customer.getIdCustomer())
                        .name("Stale Name")
                        .cpf(customer.getCpf())
                        .gender(customer.getGender())
                        .email(customer.getEmail())
                        .createdAt(customer.getCreatedAt())
                        .version(customer.getVersion())
                        .build();

        customer.setName("Updated Name");
        Customer updatedCustomer = customerRepository.saveAndFlush(customer);

        assertThatThrownBy(() -> customerRepository.saveAndFlush(staleCustomer))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        BrandsModelsTypes bmt =
                typesBrandsModelsService.createOrReturnExistentBrandModelType(
                        new TypeBrandModelInputDtoRecord("Notebook", "Dell", "Inspiron"));

        CustomerDevice customerDevice =
                customerDeviceRepository.saveAndFlush(
                        new CustomerDevice(updatedCustomer, bmt, List.of()));
        ServiceOrder device = new ServiceOrder();
        device.assignCustomerDevice(customerDevice);
        device.setProblem("Teclado");
        device.setBudgetFee(BigDecimal.ZERO);
        ReflectionTestUtils.setField(device, "deviceStatus", ServiceOrderStatusEnum.NOVO);
        ReflectionTestUtils.setField(device, "entryDate", Timestamp.from(Instant.now()));
        ServiceOrder savedDevice = serviceOrderRepository.saveAndFlush(device);

        ServiceOrder staleDevice = new ServiceOrder();
        staleDevice.setId(savedDevice.getId());
        staleDevice.assignCustomerDevice(customerDevice);
        staleDevice.setProblem("Stale Problem");
        staleDevice.setBudgetFee(BigDecimal.ZERO);
        ReflectionTestUtils.setField(staleDevice, "deviceStatus", ServiceOrderStatusEnum.NOVO);
        ReflectionTestUtils.setField(staleDevice, "entryDate", savedDevice.getEntryDate());
        staleDevice.setVersion(savedDevice.getVersion());

        savedDevice.setProblem("Updated Problem");
        ServiceOrder updatedDevice = serviceOrderRepository.saveAndFlush(savedDevice);

        assertThatThrownBy(() -> serviceOrderRepository.saveAndFlush(staleDevice))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        ServiceOrder currentDevice =
                serviceOrderRepository.findById(updatedDevice.getId()).orElseThrow();

        Payment payment = new Payment();
        payment.setDevice(currentDevice);
        payment.setPaymentDate(Timestamp.from(Instant.now()));
        payment.setPaymentType(PaymentMethodEnum.PIX);
        payment.setPaymentValue(new BigDecimal("100.00"));
        payment.setCategory(PaymentCategoryEnum.SERVICOS);
        Payment savedPayment = paymentRepository.saveAndFlush(payment);

        Payment stalePayment = new Payment();
        stalePayment.setId(savedPayment.getId());
        stalePayment.setDevice(currentDevice);
        stalePayment.setVersion(savedPayment.getVersion());

        savedPayment.setDevice(currentDevice);
        savedPayment.setUpdatedAt(Timestamp.from(Instant.now()));
        paymentRepository.saveAndFlush(savedPayment);

        // If updatedAt changed, version bumped to 1 while stalePayment still has version 0
        assertThat(paymentRepository.findById(savedPayment.getId()).orElseThrow().getVersion())
                .isGreaterThan(stalePayment.getVersion());
        assertThatThrownBy(() -> paymentRepository.saveAndFlush(stalePayment))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    @DisplayName(
            "V15 should create foreign key, history timeline, and pg_trgm GIN indexes (renamed by"
                    + " V26)")
    void shouldCreateV15ForeignKeyAndTrigramIndexes() {
        List<String> existingIndexes =
                jdbcTemplate.queryForList(
                        "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'",
                        String.class);

        assertThat(existingIndexes)
                .contains(
                        "ix_service_orders_id_technician",
                        "ix_service_orders_last_viewed_at",
                        "ix_service_order_history_id_service_order",
                        "ix_service_order_history_history_date",
                        "ix_payments_id_service_order",
                        "ix_customer_contact_id_service_order_last_contact",
                        "ix_customer_phones_id_phone",
                        "ix_customers_name_trgm",
                        "ix_customers_email_trgm",
                        "ix_customers_cpf_trgm",
                        "ix_phones_number_trgm",
                        "ix_brands_brand_trgm",
                        "ix_models_model_trgm",
                        "ix_types_type_trgm");

        String normalized =
                jdbcTemplate.queryForObject(
                        "SELECT public.immutable_unaccent('Conceição JoãO')", String.class);
        assertThat(normalized).isEqualTo("Conceicao JoaO");
    }

    @Test
    @DisplayName("V16 should enforce payment and device CHECK constraints and NOT NULL columns")
    void shouldEnforceV16PaymentAndDeviceConstraints() {
        List<String> constraints =
                jdbcTemplate.queryForList(
                        "SELECT conname FROM pg_constraint WHERE contype = 'c'", String.class);

        assertThat(constraints)
                .contains(
                        "chk_payments_payment_value_positive",
                        "chk_payments_payment_type_valid",
                        "chk_payments_category_valid",
                        "chk_service_orders_budget_fee_non_negative",
                        "chk_service_orders_service_value_non_negative",
                        "chk_service_orders_status_valid",
                        "chk_service_orders_departure_after_entry");

        String budgetFeeNullable =
                jdbcTemplate.queryForObject(
                        "SELECT is_nullable FROM information_schema.columns "
                                + "WHERE table_name = 'service_orders' AND column_name = 'budget_fee'",
                        String.class);
        String budgetFeeCollectedNullable =
                jdbcTemplate.queryForObject(
                        "SELECT is_nullable FROM information_schema.columns "
                                + "WHERE table_name = 'service_orders' AND column_name = 'budget_fee_collected'",
                        String.class);

        assertThat(budgetFeeNullable).isEqualTo("NO");
        assertThat(budgetFeeCollectedNullable).isEqualTo("NO");
    }
}
