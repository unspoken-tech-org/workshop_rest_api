package com.tproject.workshop.service;

import com.tproject.workshop.dto.PageResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceDetailResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceOrderSummaryResponse;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceSummaryResponse;
import com.tproject.workshop.dto.customerdevice.CustomerLookupResponse;
import com.tproject.workshop.dto.customerdevice.DuplicateCandidateGroupResponse;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.repository.CustomerRepository;
import com.tproject.workshop.repository.jdbc.CustomerDeviceRepositoryJdbc;
import com.tproject.workshop.repository.jdbc.CustomerDeviceRepositoryJdbc.DeviceRow;
import com.tproject.workshop.repository.jdbc.CustomerDeviceRepositoryJdbc.OrderRow;
import com.tproject.workshop.service.CustomerDeviceRules.DeviceSnapshot;
import com.tproject.workshop.service.CustomerDeviceRules.Visit;
import com.tproject.workshop.service.CustomerDeviceRules.WarrantyInfo;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read side of physical customer devices and unified counter lookup (JDBC). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerDeviceQueries {

    private static final Pattern AP_CODE = Pattern.compile("^AP-(\\d+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern OS_CODE = Pattern.compile("^OS-(\\d+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PURE_DIGITS = Pattern.compile("^\\d+$");
    private static final Pattern FORMATTED_DOC_OR_PHONE = Pattern.compile("^[\\d()\\-./\\s+]+$");
    private static final Pattern ALPHANUMERIC_CNPJ =
            Pattern.compile("^(?=.*\\d)[0-9A-Za-z.\\-/]{14,18}$");

    private final CustomerDeviceRepositoryJdbc repositoryJdbc;
    private final CustomerRepository customerRepository;
    private final Clock clock;

    public List<CustomerDeviceSummaryResponse> listByCustomer(int customerId) {
        if (!customerRepository.existsById(customerId)) {
            throw NotFoundException.of("Cliente", customerId);
        }
        List<DeviceRow> devices = repositoryJdbc.findDevicesByCustomerId(customerId);
        if (devices.isEmpty()) {
            return List.of();
        }
        Map<Integer, List<OrderRow>> ordersByDevice = loadOrders(devices);
        Map<Integer, DeviceSnapshot> snapshots = buildSnapshots(devices, ordersByDevice);
        Instant now = clock.instant();

        return devices.stream()
                .map(device ->
                        toSummary(
                                device,
                                ordersByDevice.getOrDefault(device.id(), List.of()),
                                findCandidatesFor(device.id(), snapshots),
                                now))
                .toList();
    }

    public CustomerDeviceDetailResponse findById(int deviceId) {
        DeviceRow device =
                repositoryJdbc
                        .findDeviceById(deviceId)
                        .orElseThrow(() -> NotFoundException.of("Aparelho", deviceId));
        List<DeviceRow> peerDevices = repositoryJdbc.findDevicesByCustomerId(device.customerId());
        Map<Integer, List<OrderRow>> ordersByDevice = loadOrders(peerDevices);
        Map<Integer, DeviceSnapshot> snapshots = buildSnapshots(peerDevices, ordersByDevice);
        Instant now = clock.instant();

        List<OrderRow> orders = ordersByDevice.getOrDefault(device.id(), List.of());
        List<Integer> candidateIds = findCandidatesFor(device.id(), snapshots);
        return toDetail(device, orders, candidateIds, now);
    }

    public PageResponse<DuplicateCandidateGroupResponse> findDuplicateCandidates(
            int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.clamp(size, 1, 100);

        List<DeviceRow> bucketDevices = repositoryJdbc.findDuplicateBucketDevices();
        if (bucketDevices.isEmpty()) {
            return PageResponse.from(Page.empty(PageRequest.of(safePage, safeSize)));
        }

        Map<Integer, List<OrderRow>> ordersByDevice = loadOrders(bucketDevices);
        Map<Integer, DeviceRow> rowById =
                bucketDevices.stream()
                        .collect(Collectors.toMap(DeviceRow::id, d -> d, (a, b) -> a));
        Map<Integer, DeviceSnapshot> snapshots = buildSnapshots(bucketDevices, ordersByDevice);

        record BucketKey(int customerId, int brandModelTypeId, List<Integer> sortedColorIds) {}
        Map<BucketKey, List<DeviceSnapshot>> buckets = new LinkedHashMap<>();
        for (DeviceRow row : bucketDevices) {
            BucketKey key =
                    new BucketKey(row.customerId(), row.brandModelTypeId(), row.sortedColorIds());
            buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(snapshots.get(row.id()));
        }

        Instant now = clock.instant();
        List<DuplicateCandidateGroupResponse> allGroups = new ArrayList<>();
        for (List<DeviceSnapshot> bucket : buckets.values()) {
            for (List<DeviceSnapshot> clique :
                    CustomerDeviceRules.partitionCompatibleGroups(bucket)) {
                List<Integer> cliqueIds = clique.stream().map(DeviceSnapshot::id).toList();
                DeviceRow first = rowById.get(clique.get(0).id());
                List<CustomerDeviceSummaryResponse> summaries =
                        clique.stream()
                                .map(snap -> {
                                    DeviceRow row = rowById.get(snap.id());
                                    List<Integer> others =
                                            cliqueIds.stream()
                                                    .filter(id -> id != snap.id())
                                                    .toList();
                                    return toSummary(
                                            row,
                                            ordersByDevice.getOrDefault(row.id(), List.of()),
                                            others,
                                            now);
                                })
                                .toList();
                allGroups.add(
                        new DuplicateCandidateGroupResponse(
                                first.customerId(),
                                first.customerName(),
                                first.typeName(),
                                first.brandName(),
                                first.modelName(),
                                first.colors(),
                                summaries));
            }
        }

        int fromIndex = Math.min(safePage * safeSize, allGroups.size());
        int toIndex = Math.min(fromIndex + safeSize, allGroups.size());
        List<DuplicateCandidateGroupResponse> slice = allGroups.subList(fromIndex, toIndex);
        return PageResponse.from(
                new PageImpl<>(slice, PageRequest.of(safePage, safeSize), allGroups.size()));
    }

    public PageResponse<CustomerLookupResponse> lookupCustomers(
            String rawQuery, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.clamp(size, 1, 100);
        String q = rawQuery != null ? rawQuery.trim() : "";

        if (q.isEmpty()) {
            return PageResponse.from(repositoryJdbc.lookupByText(null, safePage, safeSize));
        }

        Matcher apMatcher = AP_CODE.matcher(q);
        if (apMatcher.matches()) {
            Optional<Integer> id = parsePositiveInt(apMatcher.group(1));
            Optional<CustomerLookupResponse> match = id.flatMap(repositoryJdbc::lookupByDeviceId);
            return singleResultPage(match, safePage, safeSize);
        }

        Matcher osMatcher = OS_CODE.matcher(q);
        if (osMatcher.matches()) {
            Optional<Integer> id = parsePositiveInt(osMatcher.group(1));
            Optional<CustomerLookupResponse> match = id.flatMap(repositoryJdbc::lookupByOrderId);
            return singleResultPage(match, safePage, safeSize);
        }

        if (PURE_DIGITS.matcher(q).matches()) {
            Optional<CustomerLookupResponse> orderMatch =
                    parsePositiveInt(q).flatMap(repositoryJdbc::lookupByOrderId);
            if (orderMatch.isEmpty()) {
                return PageResponse.from(
                        repositoryJdbc.lookupByDigits(q, null, safePage, safeSize));
            }
            CustomerLookupResponse first = orderMatch.get();
            if (safePage == 0) {
                Page<CustomerLookupResponse> rest =
                        repositoryJdbc.lookupByDigits(
                                q, first.customerId(), 0, Math.max(safeSize - 1, 0));
                List<CustomerLookupResponse> combined = new ArrayList<>(safeSize);
                combined.add(first);
                combined.addAll(rest.getContent());
                long total = 1L + rest.getTotalElements();
                return PageResponse.from(
                        new PageImpl<>(combined, PageRequest.of(safePage, safeSize), total));
            }
            Page<CustomerLookupResponse> allRest =
                    repositoryJdbc.lookupByDigits(q, first.customerId(), 0, Integer.MAX_VALUE);
            long total = 1L + allRest.getTotalElements();
            int offset = safePage * safeSize - 1;
            List<CustomerLookupResponse> restList = allRest.getContent();
            int from = Math.min(offset, restList.size());
            int to = Math.min(from + safeSize, restList.size());
            return PageResponse.from(
                    new PageImpl<>(
                            restList.subList(from, to), PageRequest.of(safePage, safeSize), total));
        }

        if (FORMATTED_DOC_OR_PHONE.matcher(q).matches()) {
            String digits = q.replaceAll("\\D", "");
            if (!digits.isEmpty()) {
                return PageResponse.from(
                        repositoryJdbc.lookupByDigits(digits, null, safePage, safeSize));
            }
        }

        if (ALPHANUMERIC_CNPJ.matcher(q).matches()) {
            String normalized = q.replaceAll("[^0-9A-Za-z]", "").toUpperCase();
            if (normalized.length() == 14) {
                Page<CustomerLookupResponse> cnpjPage =
                        repositoryJdbc.lookupByDigits(normalized, null, safePage, safeSize);
                if (cnpjPage.getTotalElements() > 0) {
                    return PageResponse.from(cnpjPage);
                }
            }
        }

        return PageResponse.from(repositoryJdbc.lookupByText(q, safePage, safeSize));
    }

    private PageResponse<CustomerLookupResponse> singleResultPage(
            Optional<CustomerLookupResponse> match, int page, int size) {
        if (match.isEmpty()) {
            return PageResponse.from(Page.empty(PageRequest.of(page, size)));
        }
        List<CustomerLookupResponse> content = page == 0 ? List.of(match.get()) : List.of();
        return PageResponse.from(new PageImpl<>(content, PageRequest.of(page, size), 1L));
    }

    private Map<Integer, List<OrderRow>> loadOrders(List<DeviceRow> devices) {
        List<Integer> ids = devices.stream().map(DeviceRow::id).toList();
        return repositoryJdbc.findOrdersByDeviceIds(ids).stream()
                .collect(Collectors.groupingBy(OrderRow::customerDeviceId));
    }

    private Map<Integer, DeviceSnapshot> buildSnapshots(
            List<DeviceRow> devices, Map<Integer, List<OrderRow>> ordersByDevice) {
        Map<Integer, DeviceSnapshot> map = new LinkedHashMap<>();
        for (DeviceRow row : devices) {
            List<Visit> visits =
                    ordersByDevice.getOrDefault(row.id(), List.of()).stream()
                            .map(o ->
                                    new Visit(
                                            o.id(),
                                            o.customerDeviceId(),
                                            o.status(),
                                            o.entryDate(),
                                            o.departureDate(),
                                            o.closedAt()))
                            .toList();
            map.put(
                    row.id(),
                    new DeviceSnapshot(
                            row.id(),
                            row.customerId(),
                            row.brandModelTypeId(),
                            row.sortedColorIds(),
                            row.serialNumber(),
                            row.label(),
                            visits));
        }
        return map;
    }

    private List<Integer> findCandidatesFor(int deviceId, Map<Integer, DeviceSnapshot> snapshots) {
        DeviceSnapshot current = snapshots.get(deviceId);
        if (current == null) {
            return List.of();
        }
        return snapshots.values().stream()
                .filter(other -> CustomerDeviceRules.areDuplicateCandidates(current, other))
                .map(DeviceSnapshot::id)
                .sorted()
                .toList();
    }

    private CustomerDeviceSummaryResponse toSummary(
            DeviceRow device,
            List<OrderRow> orders,
            List<Integer> duplicateCandidateIds,
            Instant now) {
        List<CustomerDeviceOrderSummaryResponse> mappedOrders =
                orders.stream().map(o -> toOrderSummary(o, now)).toList();
        CustomerDeviceOrderSummaryResponse lastOrder =
                mappedOrders.isEmpty() ? null : mappedOrders.get(0);
        WarrantyInfo warranty = computeDeviceWarranty(orders, now);
        boolean disposed =
                orders.stream().anyMatch(o -> o.status() == ServiceOrderStatusEnum.DESCARTADO);
        Integer openOrderId =
                orders.stream()
                        .filter(o -> !o.status().isClosed())
                        .map(OrderRow::id)
                        .findFirst()
                        .orElse(null);

        return new CustomerDeviceSummaryResponse(
                device.id(),
                "AP-" + device.id(),
                device.customerId(),
                device.typeId(),
                device.typeName(),
                device.brandId(),
                device.brandName(),
                device.modelId(),
                device.modelName(),
                device.colors(),
                device.label(),
                device.serialNumber(),
                device.physicalNotes(),
                orders.size(),
                lastOrder,
                warranty.warrantyUntil(),
                warranty.inWarranty(),
                disposed,
                openOrderId != null,
                openOrderId,
                duplicateCandidateIds);
    }

    private CustomerDeviceDetailResponse toDetail(
            DeviceRow device,
            List<OrderRow> orders,
            List<Integer> duplicateCandidateIds,
            Instant now) {
        List<CustomerDeviceOrderSummaryResponse> mappedOrders =
                orders.stream().map(o -> toOrderSummary(o, now)).toList();
        WarrantyInfo warranty = computeDeviceWarranty(orders, now);
        boolean disposed =
                orders.stream().anyMatch(o -> o.status() == ServiceOrderStatusEnum.DESCARTADO);
        Integer openOrderId =
                orders.stream()
                        .filter(o -> !o.status().isClosed())
                        .map(OrderRow::id)
                        .findFirst()
                        .orElse(null);

        return new CustomerDeviceDetailResponse(
                device.id(),
                "AP-" + device.id(),
                device.customerId(),
                device.customerName(),
                device.typeId(),
                device.typeName(),
                device.brandId(),
                device.brandName(),
                device.modelId(),
                device.modelName(),
                device.colors(),
                device.label(),
                device.serialNumber(),
                device.physicalNotes(),
                warranty.warrantyUntil(),
                warranty.inWarranty(),
                disposed,
                openOrderId != null,
                openOrderId,
                duplicateCandidateIds,
                mappedOrders);
    }

    private CustomerDeviceOrderSummaryResponse toOrderSummary(OrderRow order, Instant now) {
        WarrantyInfo warranty =
                CustomerDeviceRules.computeWarranty(
                        order.departureDate(), order.warrantyDays(), now);
        return new CustomerDeviceOrderSummaryResponse(
                order.id(),
                order.status(),
                toWorkshopLocal(order.entryDate()),
                toWorkshopLocal(order.departureDate()),
                toWorkshopLocal(order.closedAt()),
                order.problem(),
                order.observation(),
                order.budget(),
                order.budgetFee(),
                order.serviceValue(),
                order.revision(),
                order.urgency(),
                order.originOrderId(),
                order.warrantyDays(),
                warranty.warrantyUntil(),
                warranty.inWarranty(),
                order.technicianName());
    }

    private static LocalDateTime toWorkshopLocal(Instant instant) {
        return instant != null
                ? instant.atZone(CustomerDeviceRules.WORKSHOP_ZONE).toLocalDateTime()
                : null;
    }

    private WarrantyInfo computeDeviceWarranty(List<OrderRow> orders, Instant now) {
        return orders.stream()
                .filter(o -> o.status() == ServiceOrderStatusEnum.ENTREGUE)
                .findFirst()
                .map(o ->
                        CustomerDeviceRules.computeWarranty(
                                o.departureDate(), o.warrantyDays(), now))
                .orElse(new WarrantyInfo(null, null));
    }

    private static Optional<Integer> parsePositiveInt(String raw) {
        try {
            int val = Integer.parseInt(raw);
            return val > 0 ? Optional.of(val) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
