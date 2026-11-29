package com.tproject.workshop.service;

import com.tproject.workshop.dto.device.DeviceOutputDto;
import com.tproject.workshop.dto.device.DeviceQueryParam;
import com.tproject.workshop.dto.device.DeviceSearchParam;
import com.tproject.workshop.dto.device.DeviceTableDto;
import com.tproject.workshop.dto.serviceorder.AccessoriesResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSummaryResponse;
import com.tproject.workshop.exception.BadRequestException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.repository.jdbc.DeviceRepositoryJdbc;
import com.tproject.workshop.repository.jdbc.ServiceOrderRepositoryJdbc;
import java.text.Normalizer;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

/**
 * Read side of service orders (JDBC). Runs outside the write transaction, so it always sees what
 * {@link ServiceOrderCommands} already committed, without {@code saveAndFlush}.
 */
@Service
@RequiredArgsConstructor
public class ServiceOrderQueries {

    private final DeviceRepositoryJdbc deviceRepositoryJdbc;
    private final ServiceOrderRepositoryJdbc serviceOrderRepositoryJdbc;

    private static final Pattern DEVICE_CODE = Pattern.compile("(?i)^AP-?(\\d{1,9})$");
    private static final Pattern ORDER_CODE = Pattern.compile("(?i)^(?:OS-?)?(\\d{1,9})$");
    private static final Set<String> SORT_FIELDS = Set.of("entryDate", "status", "name", "id");
    private static final int ACCESSORY_LIMIT = 10;

    public ServiceOrderResponse findOrderOrThrow(int orderId, Duration undoCloseWindow) {
        return serviceOrderRepositoryJdbc
                .findById(orderId, undoCloseWindow)
                .orElseThrow(() -> NotFoundException.of("OS", orderId));
    }

    /** Filtered list; {@code q} is ignored (use {@link #searchOrders}). */
    public Page<ServiceOrderSummaryResponse> listOrders(ServiceOrderQuery query) {
        String[] sort = sort(query.sort());
        return serviceOrderRepositoryJdbc.list(query, null, null, null, sort[0], sort[1]);
    }

    /**
     * Search of decision 10: {@code AP-1423} finds the device, {@code OS-1423} or {@code 1423} the
     * order, anything else is fuzzy over customer, type, brand, model, label and serial number.
     */
    public Page<ServiceOrderSummaryResponse> searchOrders(ServiceOrderQuery query) {
        String[] sort = sort(query.sort());
        String q = query.q();
        if (q == null) {
            return serviceOrderRepositoryJdbc.list(query, null, null, null, sort[0], sort[1]);
        }
        Matcher device = DEVICE_CODE.matcher(q);
        if (device.matches()) {
            return serviceOrderRepositoryJdbc.list(
                    query, null, Integer.valueOf(device.group(1)), null, sort[0], sort[1]);
        }
        Matcher order = ORDER_CODE.matcher(q);
        if (order.matches()) {
            return serviceOrderRepositoryJdbc.list(
                    query, Integer.valueOf(order.group(1)), null, null, sort[0], sort[1]);
        }
        return serviceOrderRepositoryJdbc.list(query, null, null, q, sort[0], sort[1]);
    }

    private static String[] sort(String sort) {
        if (sort == null || sort.isBlank()) {
            return new String[] {"entryDate", "DESC"};
        }
        String[] parts = sort.split(",", 2);
        String field = parts[0].trim();
        if (!SORT_FIELDS.contains(field)) {
            throw new BadRequestException(
                    "Ordenação inválida: %s (use %s)", field, String.join(", ", SORT_FIELDS));
        }
        String direction =
                parts.length > 1 && parts[1].trim().equalsIgnoreCase("asc") ? "ASC" : "DESC";
        return new String[] {field, direction};
    }

    public AccessoriesResponse accessories(String q, Integer typeId) {
        String key =
                Optional.ofNullable(q)
                        .map(v -> Normalizer.normalize(v, Normalizer.Form.NFD))
                        .map(v -> v.replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT))
                        .map(v -> v.replaceAll("[^a-z0-9]", ""))
                        .filter(v -> !v.isEmpty())
                        .orElse(null);
        return new AccessoriesResponse(
                serviceOrderRepositoryJdbc.searchAccessories(key, ACCESSORY_LIMIT),
                serviceOrderRepositoryJdbc.suggestAccessories(typeId, ACCESSORY_LIMIT));
    }

    public Page<DeviceTableDto> list(DeviceQueryParam params) {
        return deviceRepositoryJdbc.listTable(params);
    }

    public Page<DeviceTableDto> search(DeviceSearchParam params) {
        return deviceRepositoryJdbc.searchTable(params);
    }

    public DeviceOutputDto findByIdOrThrow(int orderId) {
        return deviceRepositoryJdbc
                .findByDeviceId(orderId)
                .orElseThrow(() -> NotFoundException.of("Aparelho", orderId));
    }
}
