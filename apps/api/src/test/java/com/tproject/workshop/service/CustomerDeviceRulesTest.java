package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.errorhandling.ErrorCode;
import com.tproject.workshop.exception.ServiceOrderConflictException;
import com.tproject.workshop.service.CustomerDeviceRules.DeviceSnapshot;
import com.tproject.workshop.service.CustomerDeviceRules.Visit;
import com.tproject.workshop.service.CustomerDeviceRules.WarrantyInfo;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CustomerDeviceRulesTest {

    @Test
    void shouldComputeWarranty_whenDeliveredWithWarrantyDays() {
        Instant departure = Instant.parse("2026-10-01T15:00:00Z");
        Instant nowInside = Instant.parse("2026-11-01T15:00:00Z");
        Instant nowExpired = Instant.parse("2027-01-15T15:00:00Z");

        WarrantyInfo inside = CustomerDeviceRules.computeWarranty(departure, 90, nowInside);
        assertThat(inside.warrantyUntil()).isEqualTo(LocalDate.of(2026, 12, 30));
        assertThat(inside.inWarranty()).isTrue();

        WarrantyInfo expired = CustomerDeviceRules.computeWarranty(departure, 90, nowExpired);
        assertThat(expired.warrantyUntil()).isEqualTo(LocalDate.of(2026, 12, 30));
        assertThat(expired.inWarranty()).isFalse();
    }

    @Test
    void shouldReturnNoWarranty_whenWarrantyDaysNullOrZero() {
        Instant departure = Instant.parse("2026-10-01T15:00:00Z");
        Instant now = Instant.parse("2026-10-10T15:00:00Z");

        assertThat(CustomerDeviceRules.computeWarranty(departure, null, now))
                .isEqualTo(new WarrantyInfo(null, false));
        assertThat(CustomerDeviceRules.computeWarranty(departure, 0, now))
                .isEqualTo(new WarrantyInfo(null, false));
        assertThat(CustomerDeviceRules.computeWarranty(null, 90, now))
                .isEqualTo(new WarrantyInfo(null, null));
    }

    @Test
    void shouldNotOverlap_whenDepartureAndReentryAreOnSameDay() {
        Visit first =
                new Visit(
                        1,
                        10,
                        ServiceOrderStatusEnum.ENTREGUE,
                        Instant.parse("2026-01-01T12:00:00Z"),
                        Instant.parse("2026-01-10T18:00:00Z"),
                        Instant.parse("2026-01-10T18:00:00Z"));
        Visit second =
                new Visit(
                        2,
                        11,
                        ServiceOrderStatusEnum.ENTREGUE,
                        Instant.parse("2026-01-10T14:00:00Z"),
                        Instant.parse("2026-01-20T18:00:00Z"),
                        Instant.parse("2026-01-20T18:00:00Z"));

        assertThat(CustomerDeviceRules.visitsOverlap(first, second)).isFalse();
    }

    @Test
    void shouldOverlap_whenIntervalsIntersectStrictly() {
        Visit first =
                new Visit(
                        1,
                        10,
                        ServiceOrderStatusEnum.ENTREGUE,
                        Instant.parse("2026-01-01T12:00:00Z"),
                        Instant.parse("2026-01-12T18:00:00Z"),
                        Instant.parse("2026-01-12T18:00:00Z"));
        Visit second =
                new Visit(
                        2,
                        11,
                        ServiceOrderStatusEnum.ENTREGUE,
                        Instant.parse("2026-01-10T14:00:00Z"),
                        Instant.parse("2026-01-20T18:00:00Z"),
                        Instant.parse("2026-01-20T18:00:00Z"));

        assertThat(CustomerDeviceRules.visitsOverlap(first, second)).isTrue();
    }

    @Test
    void shouldUseClosedAtFallback_whenClosedOrderHasNoDepartureDate() {
        Visit legacyClosed =
                new Visit(
                        1,
                        10,
                        ServiceOrderStatusEnum.ENTREGUE,
                        Instant.parse("2026-01-01T12:00:00Z"),
                        null,
                        Instant.parse("2026-01-05T12:00:00Z"));
        Visit later =
                new Visit(
                        2,
                        11,
                        ServiceOrderStatusEnum.NOVO,
                        Instant.parse("2026-01-06T12:00:00Z"),
                        null,
                        null);

        assertThat(CustomerDeviceRules.visitsOverlap(legacyClosed, later)).isFalse();
    }

    @Test
    void shouldRejectMerge_whenDisposedOrderIsNotLast() {
        DeviceSnapshot disposedEarly =
                snapshot(
                        10,
                        null,
                        null,
                        List.of(
                                new Visit(
                                        1,
                                        10,
                                        ServiceOrderStatusEnum.DESCARTADO,
                                        Instant.parse("2026-01-01T12:00:00Z"),
                                        Instant.parse("2026-01-05T12:00:00Z"),
                                        Instant.parse("2026-01-05T12:00:00Z"))));
        DeviceSnapshot laterDelivered =
                snapshot(
                        11,
                        null,
                        null,
                        List.of(
                                new Visit(
                                        2,
                                        11,
                                        ServiceOrderStatusEnum.ENTREGUE,
                                        Instant.parse("2026-02-01T12:00:00Z"),
                                        Instant.parse("2026-02-05T12:00:00Z"),
                                        Instant.parse("2026-02-05T12:00:00Z"))));

        assertThatThrownBy(() ->
                        CustomerDeviceRules.validateMergeSet(
                                List.of(disposedEarly, laterDelivered)))
                .isInstanceOf(ServiceOrderConflictException.class)
                .extracting(e -> ((ServiceOrderConflictException) e).getErrorCode())
                .isEqualTo(ErrorCode.CUSTOMER_DEVICE_MERGE_DISPOSED_NOT_LAST);
    }

    @Test
    void shouldExcludeCandidates_whenBothHaveDifferentSerialOrLabel() {
        DeviceSnapshot a = snapshot(10, "SN-1", null, List.of());
        DeviceSnapshot b = snapshot(11, "SN-2", null, List.of());
        DeviceSnapshot c = snapshot(12, null, "Azul", List.of());
        DeviceSnapshot d = snapshot(13, null, "Verde", List.of());
        DeviceSnapshot e = snapshot(14, null, null, List.of());

        assertThat(CustomerDeviceRules.areDuplicateCandidates(a, b)).isFalse();
        assertThat(CustomerDeviceRules.areDuplicateCandidates(c, d)).isFalse();
        assertThat(CustomerDeviceRules.areDuplicateCandidates(a, e)).isTrue();
        assertThat(CustomerDeviceRules.areDuplicateCandidates(c, e)).isTrue();
    }

    @Test
    void shouldPartitionIntoNonOverlappingCliques() {
        DeviceSnapshot d1 =
                snapshot(
                        1,
                        null,
                        null,
                        List.of(
                                new Visit(
                                        1,
                                        1,
                                        ServiceOrderStatusEnum.ENTREGUE,
                                        Instant.parse("2026-01-01T12:00:00Z"),
                                        Instant.parse("2026-01-10T12:00:00Z"),
                                        null)));
        DeviceSnapshot d2 =
                snapshot(
                        2,
                        null,
                        null,
                        List.of(
                                new Visit(
                                        2,
                                        2,
                                        ServiceOrderStatusEnum.ENTREGUE,
                                        Instant.parse("2026-01-05T12:00:00Z"),
                                        Instant.parse("2026-01-15T12:00:00Z"),
                                        null)));
        DeviceSnapshot d3 =
                snapshot(
                        3,
                        null,
                        null,
                        List.of(
                                new Visit(
                                        3,
                                        3,
                                        ServiceOrderStatusEnum.ENTREGUE,
                                        Instant.parse("2026-02-01T12:00:00Z"),
                                        Instant.parse("2026-02-10T12:00:00Z"),
                                        null)));

        List<List<DeviceSnapshot>> groups =
                CustomerDeviceRules.partitionCompatibleGroups(List.of(d1, d2, d3));
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0)).extracting(DeviceSnapshot::id).containsExactly(1, 3);
    }

    private static DeviceSnapshot snapshot(
            int id, String serial, String label, List<Visit> visits) {
        return new DeviceSnapshot(id, 1, 100, List.of(1), serial, label, visits);
    }
}
