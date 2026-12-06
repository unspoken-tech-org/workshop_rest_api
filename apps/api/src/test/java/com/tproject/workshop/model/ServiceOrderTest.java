package com.tproject.workshop.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import com.tproject.workshop.enums.ServiceOrderHistoryFieldEnum;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.errorhandling.ErrorCode;
import com.tproject.workshop.exception.BadRequestException;
import com.tproject.workshop.exception.ServiceOrderConflictException;
import com.tproject.workshop.integration.support.TestClock;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Pure unit tests of the aggregate: decisions 2, 3 and 6 to 9, no Spring and no database. */
class ServiceOrderTest {

    private static final Instant NOW = TestClock.FIXED.instant();
    private static final Duration WINDOW = Duration.ofHours(4);

    private static ServiceOrder openOrder() {
        Customer customer = new Customer();
        customer.setIdCustomer(1);
        CustomerDevice device = new CustomerDevice(customer, new BrandsModelsTypes(), List.of(3));
        return ServiceOrder.open(
                device,
                null,
                false,
                "Não liga",
                null,
                new BigDecimal("50.00"),
                false,
                null,
                NOW.minus(Duration.ofDays(2)));
    }

    private static ServiceOrder closedOrder(ServiceOrderStatusEnum status) {
        ServiceOrder order = openOrder();
        order.changeStatus(ServiceOrderStatusEnum.PRONTO, NOW.minus(Duration.ofHours(1)));
        order.changeStatus(status, NOW);
        return order;
    }

    @Test
    void open_shouldStartAsNewWithHistoryAndDefaultWarranty() {
        ServiceOrder order = openOrder();

        assertThat(order.getDeviceStatus()).isEqualTo(ServiceOrderStatusEnum.NOVO);
        assertThat(order.getWarrantyDays()).isEqualTo(ServiceOrder.DEFAULT_WARRANTY_DAYS);
        assertThat(order.getCustomerDevice().getCustomer().getIdCustomer()).isEqualTo(1);
        assertThat(order.getDeviceHistory())
                .extracting(ServiceOrderHistory::getFieldName, ServiceOrderHistory::getNewValue)
                .containsExactly(tuple(ServiceOrderHistoryFieldEnum.STATUS.getField(), "NOVO"));
    }

    @Test
    void open_shouldLinkOriginAndMarkRevision() {
        ServiceOrder origin = closedOrder(ServiceOrderStatusEnum.ENTREGUE);

        ServiceOrder revision =
                ServiceOrder.open(
                        origin.getCustomerDevice(),
                        origin,
                        true,
                        "Mesmo defeito",
                        null,
                        null,
                        false,
                        null,
                        NOW);

        assertThat(revision.getOriginOrder()).isSameAs(origin);
        assertThat(revision.getCustomerDevice()).isSameAs(origin.getCustomerDevice());
        assertThat(revision.isRevision()).isTrue();
        assertThat(revision.getBudgetFee()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void changeStatus_shouldStampDepartureAndClosedAt_whenClosing() {
        ServiceOrder order = openOrder();

        order.changeStatus(ServiceOrderStatusEnum.ENTREGUE, NOW);

        assertThat(order.getDepartureDate()).isEqualTo(Timestamp.from(NOW));
        assertThat(order.getClosedAt()).isEqualTo(Timestamp.from(NOW));
        assertThat(order.isClosed()).isTrue();
    }

    @Test
    void changeStatus_shouldKeepRevisionAndResetUrgency_whenClosing() {
        ServiceOrder order = openOrder();
        order.markUrgent(true);
        order.markRevision(true);

        order.changeStatus(ServiceOrderStatusEnum.ENTREGUE, NOW);

        assertThat(order.isUrgency()).isFalse();
        assertThat(order.isRevision()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(
            value = ServiceOrderStatusEnum.class,
            names = {"NAO_APROVADO", "DESCARTADO"})
    void changeStatus_shouldClearWarranty_whenStatusHasNoWarranty(ServiceOrderStatusEnum status) {
        ServiceOrder order = openOrder();

        order.changeStatus(status, NOW);

        assertThat(order.getWarrantyDays()).isNull();
    }

    @ParameterizedTest
    @EnumSource(
            value = ServiceOrderStatusEnum.class,
            names = {"ENTREGUE", "DESCARTADO"})
    void closedOrder_shouldRejectOperationalChanges(ServiceOrderStatusEnum status) {
        ServiceOrder order = closedOrder(status);

        assertConflict(() -> order.changeStatus(ServiceOrderStatusEnum.NOVO, NOW));
        assertConflict(() -> order.markUrgent(true));
        assertConflict(() -> order.markRevision(!order.isRevision()));
        assertConflict(() ->
                order.updateDetails(
                        "Outro defeito", null, null, new BigDecimal("50.00"), null, null));
        assertThat(order.getDeviceStatus()).isEqualTo(status);
    }

    @Test
    void closedOrder_shouldAcceptRequestThatRepeatsPersistedValues() {
        ServiceOrder order = closedOrder(ServiceOrderStatusEnum.ENTREGUE);

        assertThat(order.changeStatus(ServiceOrderStatusEnum.ENTREGUE, NOW)).isFalse();
        assertThat(order.markUrgent(false)).isFalse();
        order.updateDetails("Não liga", null, null, new BigDecimal("50"), null, null);
        order.changeDates(null, order.getDepartureDate().toLocalDateTime());
    }

    @Test
    void changeDates_shouldRejectChangingRegisteredDepartureDate() {
        ServiceOrder order = openOrder();
        LocalDateTime departure = LocalDateTime.of(2026, 6, 1, 10, 0);
        order.changeDates(null, departure);

        order.changeDates(null, departure);
        order.changeDates(null, null);

        assertThatThrownBy(() -> order.changeDates(null, departure.plusDays(1)))
                .isInstanceOf(BadRequestException.class);
        assertThat(order.getDepartureDate()).isEqualTo(Timestamp.valueOf(departure));
    }

    @Test
    void changeDates_shouldRejectDepartureBeforeEntry() {
        ServiceOrder order = openOrder();
        LocalDateTime entry = order.getEntryDate().toLocalDateTime();

        assertThatThrownBy(() -> order.changeDates(null, entry.minusDays(1)))
                .isInstanceOf(BadRequestException.class);
        order.changeDates(null, entry);
    }

    @Test
    void changeWarrantyDays_shouldBeBlockedAfterDelivery() {
        ServiceOrder order = openOrder();
        order.changeWarrantyDays(30);
        assertThat(order.getWarrantyDays()).isEqualTo(30);
        order.changeWarrantyDays(null);
        assertThat(order.getWarrantyDays()).isNull();
        assertThatThrownBy(() -> order.changeWarrantyDays(-1))
                .isInstanceOf(BadRequestException.class);

        ServiceOrder delivered = closedOrder(ServiceOrderStatusEnum.ENTREGUE);
        assertConflict(() -> delivered.changeWarrantyDays(10));
    }

    @Test
    void undoClose_shouldRestorePreviousStatusAndClearDeparture_withinWindow() {
        ServiceOrder order = closedOrder(ServiceOrderStatusEnum.DESCARTADO);

        order.undoClose(NOW.plus(WINDOW), WINDOW);

        assertThat(order.getDeviceStatus()).isEqualTo(ServiceOrderStatusEnum.PRONTO);
        assertThat(order.getDepartureDate()).isNull();
        assertThat(order.getClosedAt()).isNull();
        assertThat(order.getWarrantyDays()).isEqualTo(ServiceOrder.DEFAULT_WARRANTY_DAYS);
        assertThat(order.getDeviceHistory())
                .extracting(
                        ServiceOrderHistory::getFieldName,
                        ServiceOrderHistory::getOldValue,
                        ServiceOrderHistory::getNewValue)
                .contains(
                        tuple(
                                ServiceOrderHistoryFieldEnum.STATUS.getField(),
                                "DESCARTADO",
                                "PRONTO"),
                        tuple(
                                ServiceOrderHistoryFieldEnum.DEPARTURE_DATE.getField(),
                                Timestamp.from(NOW).toLocalDateTime().toString(),
                                ""));
    }

    @Test
    void undoClose_shouldRejectAfterWindow() {
        ServiceOrder order = closedOrder(ServiceOrderStatusEnum.ENTREGUE);

        assertThatThrownBy(() -> order.undoClose(NOW.plus(WINDOW).plusSeconds(1), WINDOW))
                .isInstanceOf(ServiceOrderConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNDO_CLOSE_EXPIRED);
        assertThat(order.getDeviceStatus()).isEqualTo(ServiceOrderStatusEnum.ENTREGUE);
    }

    @Test
    void undoClose_shouldRejectOpenOrder() {
        ServiceOrder order = openOrder();

        assertThatThrownBy(() -> order.undoClose(NOW, WINDOW))
                .isInstanceOf(ServiceOrderConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.SERVICE_ORDER_NOT_CLOSED);
    }

    @Test
    void refreshBudgetFeeCollected_shouldRequirePositiveFeeFullyPaid() {
        ServiceOrder order = openOrder();

        order.refreshBudgetFeeCollected(new BigDecimal("49.99"));
        assertThat(order.isBudgetFeeCollected()).isFalse();
        order.refreshBudgetFeeCollected(new BigDecimal("50.00"));
        assertThat(order.isBudgetFeeCollected()).isTrue();
    }

    @Test
    void moveToCustomerDevice_shouldLinkTheTargetDeviceAndRecordHistory() {
        ServiceOrder order = openOrder();
        order.getCustomerDevice().setId(10);
        Customer customer = order.getCustomerDevice().getCustomer();
        CustomerDevice target = new CustomerDevice(customer, new BrandsModelsTypes(), List.of(7));
        target.setId(20);

        order.moveToCustomerDevice(target);

        assertThat(order.getCustomerDevice()).isSameAs(target);
        assertThat(order.getCustomerDevice().getColorIds()).containsExactly(7);
        assertThat(order.getDeviceHistory())
                .extracting(
                        ServiceOrderHistory::getFieldName,
                        ServiceOrderHistory::getOldValue,
                        ServiceOrderHistory::getNewValue)
                .contains(
                        tuple(ServiceOrderHistoryFieldEnum.CUSTOMER_DEVICE.getField(), "10", "20"));
    }

    @Test
    void markRevision_shouldClearChargeableValuesWithHistory() {
        ServiceOrder order = openOrder();
        order.updateDetails(
                "Não liga", null, null, new BigDecimal("50.00"), new BigDecimal("200"), null);

        order.markRevision(true);

        assertThat(order.getBudgetFee()).isZero();
        assertThat(order.getServiceValue()).isZero();
        assertThat(order.getDeviceHistory())
                .extracting(ServiceOrderHistory::getFieldName, ServiceOrderHistory::getOldValue)
                .contains(
                        tuple(ServiceOrderHistoryFieldEnum.BUDGET_FEE.getField(), "50.00"),
                        tuple(ServiceOrderHistoryFieldEnum.SERVICE_VALUE.getField(), "200"));
    }

    @Test
    void updateDetails_shouldRejectChargeOnRevision() {
        ServiceOrder order = openOrder();
        order.markRevision(true);

        assertThatThrownBy(() ->
                        order.updateDetails(
                                "Não liga", null, null, BigDecimal.ZERO, BigDecimal.TEN, null))
                .isInstanceOf(ServiceOrderConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.REVISION_NOT_CHARGEABLE);
    }

    @Test
    void changeStatus_shouldRestoreWarrantyWhenLeavingNaoAprovado() {
        ServiceOrder order = openOrder();
        order.changeWarrantyDays(45);

        order.changeStatus(ServiceOrderStatusEnum.NAO_APROVADO, NOW);
        assertThat(order.getWarrantyDays()).isNull();

        order.changeStatus(ServiceOrderStatusEnum.APROVADO, NOW);
        assertThat(order.getWarrantyDays()).isEqualTo(45);
    }

    @Test
    void correctDepartureDate_shouldRejectOpenOrder() {
        ServiceOrder order = openOrder();

        assertThatThrownBy(() ->
                        order.correctDepartureDate(
                                LocalDateTime.of(2026, 1, 1, 10, 0),
                                LocalDateTime.of(2026, 1, 2, 10, 0)))
                .isInstanceOf(ServiceOrderConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DEPARTURE_DATE_NOT_ALLOWED_OPEN);
    }

    private static void assertConflict(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ServiceOrderConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.SERVICE_ORDER_CLOSED);
    }
}
