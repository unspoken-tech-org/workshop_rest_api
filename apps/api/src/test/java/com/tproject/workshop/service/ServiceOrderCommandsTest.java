package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.tproject.workshop.dto.serviceorder.ServiceOrderUpdateRequest;
import com.tproject.workshop.enums.ServiceOrderHistoryFieldEnum;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.errorhandling.ErrorCode;
import com.tproject.workshop.events.observability.ObservabilityEventCatalog;
import com.tproject.workshop.events.observability.ObservabilityEventRecorder;
import com.tproject.workshop.exception.ServiceOrderConflictException;
import com.tproject.workshop.integration.support.TestClock;
import com.tproject.workshop.model.BrandsModelsTypes;
import com.tproject.workshop.model.Customer;
import com.tproject.workshop.model.CustomerDevice;
import com.tproject.workshop.model.ServiceOrder;
import com.tproject.workshop.model.ServiceOrderHistory;
import com.tproject.workshop.repository.CustomerDeviceRepository;
import com.tproject.workshop.repository.CustomerRepository;
import com.tproject.workshop.repository.PaymentRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import com.tproject.workshop.support.fixtures.ServiceOrderTestBuilder;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ServiceOrderCommandsTest {

    private static final int DEVICE_ID = 1;
    private static final Timestamp NOW = Timestamp.from(TestClock.FIXED.instant());

    @Mock private ServiceOrderRepository serviceOrderRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private CustomerDeviceRepository customerDeviceRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private ColorService colorService;
    @Mock private TypesBrandsModelsService typeBrandModelService;
    @Mock private TechnicianService technicianService;
    @Mock private ObservabilityEventRecorder eventRecorder;
    @Spy private Clock clock = TestClock.FIXED;

    @InjectMocks private ServiceOrderCommands commands;

    private ServiceOrder device;

    @BeforeEach
    void setUp() {
        device = anOrder(ServiceOrderTestBuilder.aDevice());
    }

    private static ServiceOrder anOrder(ServiceOrderTestBuilder builder) {
        return builder.withId(DEVICE_ID)
                .withStatus(ServiceOrderStatusEnum.EM_ANDAMENTO)
                .withBudgetFee(new BigDecimal("50.00"))
                .withServiceValue(null)
                .build();
    }

    private void stubFindById() {
        when(serviceOrderRepository.findById(DEVICE_ID)).thenReturn(Optional.of(device));
    }

    @Test
    void changeStatus_shouldStampClosedAtAndRecordEvents_whenOrderCloses() {
        stubFindById();

        commands.changeStatus(DEVICE_ID, ServiceOrderStatusEnum.ENTREGUE, "status");

        assertThat(device.getClosedAt()).isEqualTo(NOW);
        assertThat(device.getDepartureDate()).isEqualTo(NOW);
        verify(eventRecorder)
                .record(
                        ObservabilityEventCatalog.DEVICE_STATUS_CHANGED,
                        Map.of(
                                "status.previous", "em_andamento",
                                "status.new", "entregue",
                                "change.origin", "status"));
        verify(eventRecorder).record(eq(ObservabilityEventCatalog.DEVICE_CLOSED), anyMap());
    }

    @Test
    void changeStatus_shouldRejectReopeningClosedOrder() {
        device = closedOrder(ServiceOrderStatusEnum.ENTREGUE);
        stubFindById();

        assertThatThrownBy(() ->
                        commands.changeStatus(DEVICE_ID, ServiceOrderStatusEnum.NOVO, "status"))
                .isInstanceOf(ServiceOrderConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.SERVICE_ORDER_CLOSED);
        assertThat(device.getDeviceStatus()).isEqualTo(ServiceOrderStatusEnum.ENTREGUE);
        verifyNoInteractions(eventRecorder);
    }

    @Test
    void markUrgent_shouldRejectClosedOrderInsteadOfReopeningIt() {
        device = closedOrder(ServiceOrderStatusEnum.DESCARTADO);
        stubFindById();

        assertThatThrownBy(() -> commands.markUrgent(DEVICE_ID, true))
                .isInstanceOf(ServiceOrderConflictException.class);
        assertThat(device.getDeviceStatus()).isEqualTo(ServiceOrderStatusEnum.DESCARTADO);
        assertThat(device.isUrgency()).isFalse();
    }

    @Test
    void markUrgent_shouldRecordOnlyWhenUrgencyChanges() {
        device = anOrder(ServiceOrderTestBuilder.aDevice().withUrgency(true));
        stubFindById();

        commands.markUrgent(DEVICE_ID, true);
        verify(eventRecorder, never())
                .record(eq(ObservabilityEventCatalog.DEVICE_URGENCY_CHANGED), anyMap());

        commands.markUrgent(DEVICE_ID, false);
        verify(eventRecorder)
                .record(
                        ObservabilityEventCatalog.DEVICE_URGENCY_CHANGED,
                        Map.of("device.urgency", "normal"));
    }

    @Test
    void changeStatus_shouldResetUrgencyAndKeepRevision_withUppercaseHistory() {
        device = anOrder(ServiceOrderTestBuilder.aDevice().withUrgency(true).withRevision(true));
        stubFindById();

        commands.changeStatus(DEVICE_ID, ServiceOrderStatusEnum.PRONTO, "status");

        assertThat(device.isUrgency()).isFalse();
        assertThat(device.isRevision()).isTrue();
        assertThat(device.getDeviceStatus()).isEqualTo(ServiceOrderStatusEnum.PRONTO);
        assertThat(device.getDeviceHistory())
                .extracting(
                        ServiceOrderHistory::getFieldName,
                        ServiceOrderHistory::getOldValue,
                        ServiceOrderHistory::getNewValue)
                .containsExactlyInAnyOrder(
                        tuple(
                                ServiceOrderHistoryFieldEnum.STATUS.getField(),
                                "EM_ANDAMENTO",
                                "PRONTO"),
                        tuple(ServiceOrderHistoryFieldEnum.URGENCY.getField(), "true", "false"));
        verify(eventRecorder)
                .record(
                        ObservabilityEventCatalog.DEVICE_URGENCY_CHANGED,
                        Map.of("device.urgency", "normal"));
    }

    @Test
    void patch_shouldRecordBudgetChangesWithBandsOnly() {
        stubFindById();

        commands.patch(DEVICE_ID, update(new BigDecimal("150.00"), new BigDecimal("600.00")));

        verify(eventRecorder)
                .record(
                        ObservabilityEventCatalog.DEVICE_BUDGET_CHANGED,
                        Map.of(
                                "budget.field", "budget_fee",
                                "budget.change_type", "increase",
                                "budget.value_band", "medium"));
        verify(eventRecorder)
                .record(
                        ObservabilityEventCatalog.DEVICE_BUDGET_CHANGED,
                        Map.of(
                                "budget.field", "service_value",
                                "budget.change_type", "set",
                                "budget.value_band", "high"));
    }

    @Test
    void patch_shouldRecordClearedAndDecrease() {
        stubFindById();
        device.setServiceValue(new BigDecimal("300.00"));

        commands.patch(DEVICE_ID, update(BigDecimal.ZERO, new BigDecimal("80.00")));

        verify(eventRecorder)
                .record(
                        ObservabilityEventCatalog.DEVICE_BUDGET_CHANGED,
                        Map.of(
                                "budget.field", "budget_fee",
                                "budget.change_type", "cleared",
                                "budget.value_band", "zero"));
        verify(eventRecorder)
                .record(
                        ObservabilityEventCatalog.DEVICE_BUDGET_CHANGED,
                        Map.of(
                                "budget.field", "service_value",
                                "budget.change_type", "decrease",
                                "budget.value_band", "low"));
    }

    @Test
    void patch_shouldNotRecordBudget_whenUnchanged() {
        stubFindById();

        commands.patch(DEVICE_ID, update(new BigDecimal("50"), BigDecimal.ZERO));

        verify(eventRecorder, never())
                .record(eq(ObservabilityEventCatalog.DEVICE_BUDGET_CHANGED), anyMap());
    }

    @Test
    void patch_shouldRefreshBudgetFeeCollectedFromPaidFees() {
        stubFindById();
        when(paymentRepository.sumPaymentValueByDeviceIdAndCategory(eq(DEVICE_ID), any()))
                .thenReturn(new BigDecimal("50.00"));

        commands.patch(DEVICE_ID, update(new BigDecimal("50.00"), null));

        assertThat(device.isBudgetFeeCollected()).isTrue();
    }

    @Test
    void patch_shouldRejectClosedOrder() {
        device = closedOrder(ServiceOrderStatusEnum.ENTREGUE);
        stubFindById();

        assertThatThrownBy(() -> commands.patch(DEVICE_ID, update(null, null)))
                .isInstanceOf(ServiceOrderConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.SERVICE_ORDER_CLOSED);
    }

    @Test
    void customerIdOf_shouldReadTheCustomerOfThePhysicalDevice() {
        Customer customer = new Customer();
        customer.setIdCustomer(42);
        device.assignCustomerDevice(
                new CustomerDevice(customer, new BrandsModelsTypes(), List.of(5)));
        stubFindById();

        assertThat(commands.customerIdOf(DEVICE_ID)).contains(42);
    }

    @Test
    void customerIdOf_shouldBeEmpty_whenTheOrderHasNoPhysicalDevice() {
        stubFindById();

        assertThat(commands.customerIdOf(DEVICE_ID)).isEmpty();
    }

    @Test
    void ensureOpenForContact_shouldRejectClosedOrder() {
        device = closedOrder(ServiceOrderStatusEnum.ENTREGUE);
        stubFindById();

        assertThatThrownBy(() -> commands.ensureOpenForContact(DEVICE_ID))
                .isInstanceOf(ServiceOrderConflictException.class);
    }

    @Test
    void applyContactStatus_shouldChangeStatusWithContactOrigin() {
        stubFindById();

        commands.applyContactStatus(DEVICE_ID, ServiceOrderStatusEnum.AGUARDANDO);

        assertThat(device.getDeviceStatus()).isEqualTo(ServiceOrderStatusEnum.AGUARDANDO);
        verify(eventRecorder)
                .record(
                        ObservabilityEventCatalog.DEVICE_STATUS_CHANGED,
                        Map.of(
                                "status.previous", "em_andamento",
                                "status.new", "aguardando",
                                "change.origin", "customer_contact"));
    }

    private static ServiceOrder closedOrder(ServiceOrderStatusEnum status) {
        return closedOrder(status, NOW);
    }

    private static ServiceOrder closedOrder(ServiceOrderStatusEnum status, Timestamp departure) {
        return ServiceOrderTestBuilder.aDevice()
                .withId(DEVICE_ID)
                .withStatus(status)
                .withBudgetFee(new BigDecimal("50.00"))
                .withServiceValue(null)
                .withEntryDate(Timestamp.valueOf(LocalDateTime.of(2025, 12, 1, 10, 0)))
                .withDepartureDate(departure)
                .withClosedAt(departure)
                .build();
    }

    private static ServiceOrderUpdateRequest update(BigDecimal budgetFee, BigDecimal serviceValue) {
        return new ServiceOrderUpdateRequest(
                null, null, null, budgetFee, serviceValue, null, null, null, null, null);
    }
}
