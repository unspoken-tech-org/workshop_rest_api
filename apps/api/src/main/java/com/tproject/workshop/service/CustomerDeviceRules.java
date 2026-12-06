package com.tproject.workshop.service;

import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.exception.ServiceOrderConflictException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure domain rules for physical devices: warranty calculation, overlap detection, disposed-order
 * chronology, and duplicate-candidate compatibility.
 */
final class CustomerDeviceRules {

    static final ZoneId WORKSHOP_ZONE = ZoneId.of("America/Sao_Paulo");

    private CustomerDeviceRules() {}

    record WarrantyInfo(LocalDate warrantyUntil, Boolean inWarranty) {}

    record Visit(
            int orderId,
            int deviceId,
            ServiceOrderStatusEnum status,
            Instant entryDate,
            Instant departureDate,
            Instant closedAt) {

        LocalDate startDate() {
            return entryDate.atZone(WORKSHOP_ZONE).toLocalDate();
        }

        LocalDate endDate() {
            if (!status.isClosed()) {
                return null;
            }
            Instant endInstant =
                    departureDate != null
                            ? departureDate
                            : (closedAt != null ? closedAt : entryDate);
            LocalDate end = endInstant.atZone(WORKSHOP_ZONE).toLocalDate();
            LocalDate start = startDate();
            return end.isBefore(start) ? start : end;
        }
    }

    record DeviceSnapshot(
            int id,
            int customerId,
            int brandModelTypeId,
            List<Integer> sortedColorIds,
            String serialNumber,
            String label,
            List<Visit> visits) {}

    static WarrantyInfo computeWarranty(Instant departureDate, Integer warrantyDays, Instant now) {
        if (departureDate == null) {
            return new WarrantyInfo(null, null);
        }
        if (warrantyDays == null || warrantyDays <= 0) {
            return new WarrantyInfo(null, false);
        }
        LocalDate departure = departureDate.atZone(WORKSHOP_ZONE).toLocalDate();
        LocalDate until = departure.plusDays(warrantyDays);
        LocalDate today = now.atZone(WORKSHOP_ZONE).toLocalDate();
        return new WarrantyInfo(until, !today.isAfter(until));
    }

    static boolean visitsOverlap(Visit a, Visit b) {
        LocalDate aStart = a.startDate();
        LocalDate aEnd = a.endDate();
        LocalDate bStart = b.startDate();
        LocalDate bEnd = b.endDate();

        if (aEnd == null && bEnd == null) {
            return true;
        }
        if (aEnd == null) {
            return aStart.isBefore(bEnd);
        }
        if (bEnd == null) {
            return bStart.isBefore(aEnd);
        }
        return aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
    }

    static boolean devicesOverlap(List<Visit> visitsA, List<Visit> visitsB) {
        for (Visit a : visitsA) {
            for (Visit b : visitsB) {
                if (visitsOverlap(a, b)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Validates that all pairs in the merge set have no overlapping visits and that any DESCARTADO
     * order is the last chronological visit.
     */
    static void validateMergeSet(List<DeviceSnapshot> devices) {
        for (int i = 0; i < devices.size(); i++) {
            for (int j = i + 1; j < devices.size(); j++) {
                DeviceSnapshot a = devices.get(i);
                DeviceSnapshot b = devices.get(j);
                if (devicesOverlap(a.visits(), b.visits())) {
                    throw ServiceOrderConflictException.mergeOverlappingOrders(a.id(), b.id());
                }
            }
        }
        List<Visit> allVisits = devices.stream().flatMap(d -> d.visits().stream()).toList();
        Integer invalidDisposedId = findInvalidDisposedOrder(allVisits);
        if (invalidDisposedId != null) {
            throw ServiceOrderConflictException.mergeDisposedNotLast(invalidDisposedId);
        }
    }

    /**
     * Returns the ID of a DESCARTADO order that violates the chronological rule, or {@code null} if
     * the combined visits are valid.
     */
    static Integer findInvalidDisposedOrder(List<Visit> visits) {
        List<Visit> disposed =
                visits.stream()
                        .filter(v -> v.status() == ServiceOrderStatusEnum.DESCARTADO)
                        .sorted(
                                Comparator.comparing(Visit::entryDate)
                                        .thenComparingInt(Visit::orderId))
                        .toList();
        if (disposed.isEmpty()) {
            return null;
        }
        if (disposed.size() > 1) {
            return disposed.get(0).orderId();
        }
        Visit disposedVisit = disposed.get(0);
        LocalDate disposedStart = disposedVisit.startDate();
        LocalDate disposedEnd = disposedVisit.endDate();
        for (Visit other : visits) {
            if (other.orderId() == disposedVisit.orderId()) {
                continue;
            }
            if (!other.status().isClosed()) {
                return disposedVisit.orderId();
            }
            if (other.startDate().isAfter(disposedStart)) {
                return disposedVisit.orderId();
            }
            if (other.endDate() != null
                    && disposedEnd != null
                    && other.endDate().isAfter(disposedEnd)) {
                return disposedVisit.orderId();
            }
            if (other.startDate().isEqual(disposedStart)
                    && other.entryDate().isAfter(disposedVisit.entryDate())) {
                return disposedVisit.orderId();
            }
        }
        return null;
    }

    static boolean areDuplicateCandidates(DeviceSnapshot a, DeviceSnapshot b) {
        if (a.id() == b.id()) {
            return false;
        }
        if (a.customerId() != b.customerId()
                || a.brandModelTypeId() != b.brandModelTypeId()
                || !Objects.equals(a.sortedColorIds(), b.sortedColorIds())) {
            return false;
        }
        if (bothPresentAndDifferent(a.serialNumber(), b.serialNumber())) {
            return false;
        }
        if (bothPresentAndDifferent(a.label(), b.label())) {
            return false;
        }
        if (devicesOverlap(a.visits(), b.visits())) {
            return false;
        }
        List<Visit> combined = new ArrayList<>(a.visits().size() + b.visits().size());
        combined.addAll(a.visits());
        combined.addAll(b.visits());
        return findInvalidDisposedOrder(combined) == null;
    }

    /**
     * Partitions a bucket of same-spec devices into mutually compatible cliques of size >= 2, so no
     * returned group contains any overlapping or incompatible pair.
     */
    static List<List<DeviceSnapshot>> partitionCompatibleGroups(List<DeviceSnapshot> bucket) {
        if (bucket.size() < 2) {
            return List.of();
        }
        List<DeviceSnapshot> remaining =
                new ArrayList<>(
                        bucket.stream()
                                .sorted(Comparator.comparingInt(DeviceSnapshot::id))
                                .toList());
        List<List<DeviceSnapshot>> groups = new ArrayList<>();
        while (remaining.size() >= 2) {
            DeviceSnapshot seed = remaining.remove(0);
            List<DeviceSnapshot> clique = new ArrayList<>();
            clique.add(seed);
            List<DeviceSnapshot> nextRemaining = new ArrayList<>();
            for (DeviceSnapshot candidate : remaining) {
                boolean compatibleWithAll =
                        clique.stream()
                                .allMatch(member -> areDuplicateCandidates(member, candidate));
                if (compatibleWithAll) {
                    List<Visit> combined = new ArrayList<>();
                    clique.forEach(m -> combined.addAll(m.visits()));
                    combined.addAll(candidate.visits());
                    if (findInvalidDisposedOrder(combined) == null) {
                        clique.add(candidate);
                        continue;
                    }
                }
                nextRemaining.add(candidate);
            }
            if (clique.size() >= 2) {
                groups.add(clique);
            }
            remaining = nextRemaining;
        }
        return groups;
    }

    private static boolean bothPresentAndDifferent(String a, String b) {
        String normA = normalizeOptional(a);
        String normB = normalizeOptional(b);
        return normA != null && normB != null && !normA.equals(normB);
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
    }
}
