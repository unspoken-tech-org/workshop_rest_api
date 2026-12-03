package com.tproject.workshop.service;

import com.tproject.workshop.dto.device.DeviceInputDtoRecord;
import com.tproject.workshop.dto.device.DeviceUpdateInputDtoRecord;
import com.tproject.workshop.dto.serviceorder.ServiceOrderCreateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderUpdateRequest;
import com.tproject.workshop.enums.DeviceStatusEnum;
import com.tproject.workshop.enums.PaymentCategoryEnum;
import com.tproject.workshop.events.observability.ObservabilityEventCatalog;
import com.tproject.workshop.events.observability.ObservabilityEventRecorder;
import com.tproject.workshop.events.observability.TurnaroundBand;
import com.tproject.workshop.events.observability.ValueBand;
import com.tproject.workshop.exception.BadRequestException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.exception.ServiceOrderConflictException;
import com.tproject.workshop.model.BrandsModelsTypes;
import com.tproject.workshop.model.Color;
import com.tproject.workshop.model.Customer;
import com.tproject.workshop.model.CustomerDevice;
import com.tproject.workshop.model.ServiceOrder;
import com.tproject.workshop.model.Technician;
import com.tproject.workshop.repository.CustomerDeviceRepository;
import com.tproject.workshop.repository.CustomerRepository;
import com.tproject.workshop.repository.DeviceRepository;
import com.tproject.workshop.repository.PaymentRepository;
import com.tproject.workshop.repository.jdbc.ServiceOrderRepositoryJdbc;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Write side of service orders (JPA). Loads the {@link ServiceOrder} aggregate, calls its domain
 * methods (which hold decisions 2, 3, 6, 7 and 8) and records the observability events.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ServiceOrderCommands {

    private final DeviceRepository deviceRepository;
    private final CustomerDeviceRepository customerDeviceRepository;
    private final CustomerRepository customerRepository;
    private final PaymentRepository paymentRepository;
    private final ColorService colorService;
    private final TypesBrandsModelsService typeBrandModelService;
    private final TechnicianService technicianService;
    private final ObservabilityEventRecorder eventRecorder;
    private final ServiceOrderRepositoryJdbc serviceOrderRepositoryJdbc;
    private final Clock clock;

    @Value("${workshop.service-order.undo-close-window:PT4H}")
    private Duration undoCloseWindow;

    /** Result of a write that may accept a revision outside the warranty (decision 13). */
    public record WriteResult(int orderId, List<String> warnings, LocalDate originWarrantyUntil) {
        static WriteResult of(int orderId) {
            return new WriteResult(orderId, List.of(), null);
        }
    }

    /**
     * {@code POST /v1/service-orders}: re-entry of a physical device or a new device registered in
     * the same transaction (decisions 3, 7, 12 and 13).
     */
    public WriteResult open(ServiceOrderCreateRequest request) {
        if ((request.customerDeviceId() == null) == (request.newDevice() == null)) {
            throw new BadRequestException(
                    "Informe customerDeviceId ou newDevice (apenas um deles)");
        }
        CustomerDevice device =
                request.customerDeviceId() != null
                        ? existingDeviceForNewOrder(request.customerDeviceId())
                        : customerDeviceRepository.save(newCustomerDevice(request.newDevice()));
        ServiceOrder origin =
                Optional.ofNullable(request.originOrderId()).map(this::fetch).orElse(null);
        if (origin != null) {
            validateOrigin(origin, device, 0);
        }
        if (request.revision()) {
            ensureDeliveredOrder(device.getId());
        }
        Technician technician =
                Optional.ofNullable(request.technicianId())
                        .map(technicianService::findById)
                        .orElse(null);
        ServiceOrder order =
                ServiceOrder.open(
                        device,
                        origin,
                        request.revision(),
                        request.problem(),
                        request.observation(),
                        request.budgetFee(),
                        request.urgency(),
                        technician,
                        Optional.ofNullable(request.warrantyDays())
                                .orElse(ServiceOrder.DEFAULT_WARRANTY_DAYS),
                        clock.instant());
        WriteResult warnings =
                request.revision() ? warrantyWarnings(order, origin, device.getId()) : null;
        ServiceOrder saved = deviceRepository.save(order);
        if (request.accessories() != null) {
            serviceOrderRepositoryJdbc.replaceAccessories(saved.getId(), request.accessories());
        }
        eventRecorder.record(
                ObservabilityEventCatalog.DEVICE_CREATED,
                Map.of("device.urgency", request.urgency() ? "urgent" : "normal"));
        return warnings == null
                ? WriteResult.of(saved.getId())
                : new WriteResult(
                        saved.getId(), warnings.warnings(), warnings.originWarrantyUntil());
    }

    private CustomerDevice existingDeviceForNewOrder(int customerDeviceId) {
        CustomerDevice device =
                customerDeviceRepository
                        .findById(customerDeviceId)
                        .orElseThrow(() ->
                                NotFoundException.of("Aparelho do cliente", customerDeviceId));
        if (deviceRepository.existsByCustomerDeviceIdAndDeviceStatus(
                customerDeviceId, DeviceStatusEnum.DESCARTADO)) {
            throw ServiceOrderConflictException.disposed(customerDeviceId);
        }
        if (deviceRepository.existsOpenOrder(customerDeviceId)) {
            throw ServiceOrderConflictException.hasOpenOrder(customerDeviceId);
        }
        return device;
    }

    private CustomerDevice newCustomerDevice(ServiceOrderCreateRequest.NewDevice dto) {
        Customer customer =
                customerRepository
                        .findById(dto.customerId())
                        .orElseThrow(() -> NotFoundException.of("Cliente", dto.customerId()));
        BrandsModelsTypes brandModelType =
                typeBrandModelService.createOrReturnExistentBrandModelType(dto.typeBrandModel());
        List<Integer> colorIds =
                dto.colors().stream()
                        .map(colorService::createOrReturnExistentColor)
                        .map(Color::getIdColor)
                        .distinct()
                        .toList();
        CustomerDevice device = new CustomerDevice(customer, brandModelType, colorIds);
        device.setSerialNumber(blankToNull(dto.serialNumber()));
        device.setLabel(blankToNull(dto.label()));
        device.setPhysicalNotes(blankToNull(dto.physicalNotes()));
        return device;
    }

    private static String blankToNull(String value) {
        return Optional.ofNullable(value).map(String::trim).filter(v -> !v.isEmpty()).orElse(null);
    }

    /** Origin of a revision: same physical device, delivered, not the order itself (decision 7). */
    private static void validateOrigin(ServiceOrder origin, CustomerDevice device, int orderId) {
        if (origin.getId() == orderId) {
            throw new BadRequestException("A OS de origem deve ser diferente da própria OS");
        }
        if (origin.getCustomerDevice() == null
                || origin.getCustomerDevice().getId() != device.getId()) {
            throw new BadRequestException(
                    "A OS de origem %d pertence a outro aparelho", origin.getId());
        }
        if (origin.getDeviceStatus() != DeviceStatusEnum.ENTREGUE) {
            throw new BadRequestException("A OS de origem %d não está entregue", origin.getId());
        }
    }

    private void ensureDeliveredOrder(int customerDeviceId) {
        if (!deviceRepository.existsByCustomerDeviceIdAndDeviceStatus(
                customerDeviceId, DeviceStatusEnum.ENTREGUE)) {
            throw ServiceOrderConflictException.noPreviousDeliveredOrder(customerDeviceId);
        }
    }

    /**
     * Warnings of a revision (decision 13), from the given origin or the last delivered order of
     * the device; the case is also written to the order history.
     */
    private WriteResult warrantyWarnings(
            ServiceOrder order, ServiceOrder origin, int customerDeviceId) {
        ServiceOrder reference =
                Optional.ofNullable(origin)
                        .or(() ->
                                deviceRepository
                                        .findFirstByCustomerDeviceIdAndDeviceStatusOrderByDepartureDateDescIdDesc(
                                                customerDeviceId, DeviceStatusEnum.ENTREGUE))
                        .orElse(null);
        if (reference == null) {
            return WriteResult.of(order.getId());
        }
        Integer days = reference.getWarrantyDays();
        if (days == null || days == 0 || reference.getDepartureDate() == null) {
            order.noteWarranty("OS de origem sem garantia");
            return new WriteResult(order.getId(), List.of(WARRANTY_NONE), null);
        }
        LocalDate until =
                reference.getDepartureDate().toLocalDateTime().toLocalDate().plusDays(days);
        if (LocalDate.now(clock).isAfter(until)) {
            order.noteWarranty("garantia vencida em " + until.format(BR_DATE));
            return new WriteResult(order.getId(), List.of(WARRANTY_EXPIRED), until);
        }
        return new WriteResult(order.getId(), List.of(), until);
    }

    /** {@code PATCH /v1/service-orders/{id}}: null fields keep the persisted value. */
    public void patch(int orderId, ServiceOrderUpdateRequest request) {
        ServiceOrder order = fetch(orderId);
        if (order.isClosed()) {
            throw ServiceOrderConflictException.closed(orderId);
        }
        if (request.departureDate() != null
                && (order.getDepartureDate() == null
                        || !order.getDepartureDate()
                                .equals(Timestamp.valueOf(request.departureDate())))) {
            throw ServiceOrderConflictException.departureDateNotAllowedOpen(orderId);
        }
        BigDecimal previousBudgetFee = order.getBudgetFee();
        BigDecimal previousServiceValue = order.getServiceValue();
        Technician technician =
                Optional.ofNullable(request.technicianId())
                        .map(technicianService::findById)
                        .orElse(null);
        order.updateDetails(
                Optional.ofNullable(request.problem()).orElse(order.getProblem()),
                Optional.ofNullable(request.observation()).orElse(order.getObservation()),
                Optional.ofNullable(request.budget()).orElse(order.getBudget()),
                Optional.ofNullable(request.budgetFee()).orElse(order.getBudgetFee()),
                Optional.ofNullable(request.serviceValue()).orElse(order.getServiceValue()),
                technician);
        if (request.entryDate() != null) {
            Timestamp previousDeparture =
                    deviceRepository.findPreviousDeparture(
                            order.getCustomerDevice().getId(),
                            orderId,
                            Timestamp.valueOf(request.entryDate()));
            if (previousDeparture != null
                    && request.entryDate().isBefore(previousDeparture.toLocalDateTime())) {
                throw new BadRequestException(
                        "A data de entrada deve ser posterior à saída da OS anterior do aparelho (%s)",
                        previousDeparture.toLocalDateTime().toLocalDate().format(BR_DATE));
            }
            order.changeEntryDate(request.entryDate(), LocalDateTime.now(clock));
        }
        if (request.warrantyDays() != null) {
            order.changeWarrantyDays(request.warrantyDays());
        }
        if (request.accessories() != null) {
            serviceOrderRepositoryJdbc.replaceAccessories(orderId, request.accessories());
        }
        order.refreshBudgetFeeCollected(
                paymentRepository.sumPaymentValueByDeviceIdAndCategory(
                        orderId, PaymentCategoryEnum.TAXA_ORCAMENTO.getDbValue()));
        recordBudgetChange("budget_fee", previousBudgetFee, order.getBudgetFee());
        recordBudgetChange("service_value", previousServiceValue, order.getServiceValue());
    }

    /** {@code PATCH /v1/service-orders/{id}/departure-date} on a closed order (decision 6). */
    public void correctDepartureDate(int orderId, LocalDateTime departureDate) {
        ServiceOrder order = fetch(orderId);
        order.correctDepartureDate(departureDate, LocalDateTime.now(clock));
        Timestamp nextEntry =
                deviceRepository.findNextEntry(
                        order.getCustomerDevice().getId(), orderId, order.getEntryDate());
        if (nextEntry != null && departureDate.isAfter(nextEntry.toLocalDateTime())) {
            throw new BadRequestException(
                    "A data de saída deve ser anterior à entrada da próxima OS do aparelho (%s)",
                    nextEntry.toLocalDateTime().toLocalDate().format(BR_DATE));
        }
    }

    /** {@code POST /v1/service-orders/{id}/undo-close} within the window (decision 8). */
    public void undoClose(int orderId) {
        ServiceOrder order = fetch(orderId);
        if (order.isClosed()
                && deviceRepository.existsSubsequentOrder(
                        orderId, order.getCustomerDevice().getId(), order.getEntryDate())) {
            throw ServiceOrderConflictException.hasSubsequentOrder(orderId);
        }
        order.undoClose(clock.instant(), undoCloseWindow);
    }

    public Duration undoCloseWindow() {
        return undoCloseWindow;
    }

    /**
     * {@code PATCH /v1/service-orders/{id}/revision} (decisions 7 and 13). Unmarking keeps the
     * origin order.
     */
    public WriteResult setRevision(int orderId, boolean revision, Integer originOrderId) {
        ServiceOrder order = fetch(orderId);
        if (order.isClosed()) {
            throw ServiceOrderConflictException.closed(orderId);
        }
        ServiceOrder origin = Optional.ofNullable(originOrderId).map(this::fetch).orElse(null);
        if (origin != null) {
            validateOrigin(origin, order.getCustomerDevice(), orderId);
        }
        if (revision && !order.isRevision()) {
            ensureDeliveredOrder(order.getCustomerDevice().getId());
            if (paymentRepository.existsByDeviceId(orderId)) {
                throw ServiceOrderConflictException.hasPayments(orderId);
            }
        }
        order.linkOrigin(origin);
        order.markRevision(revision);
        if (!revision) {
            return WriteResult.of(orderId);
        }
        return warrantyWarnings(
                order,
                Optional.ofNullable(origin).orElse(order.getOriginOrder()),
                order.getCustomerDevice().getId());
    }

    /**
     * Opens an order. With {@code originOrderId} the new visit reuses the physical device of the
     * origin order (decision 7); otherwise a new physical device is registered.
     *
     * @return the id of the new order
     */
    public int create(DeviceInputDtoRecord dto) {
        Customer customer =
                customerRepository
                        .findById(dto.customerId())
                        .orElseThrow(() -> NotFoundException.of("Cliente", dto.customerId()));
        ServiceOrder origin =
                Optional.ofNullable(dto.originOrderId()).map(this::fetch).orElse(null);
        CustomerDevice device =
                origin != null
                        ? deviceOfOrigin(origin, customer)
                        : customerDeviceRepository.save(newCustomerDevice(customer, dto));
        Technician technician =
                Optional.ofNullable(dto.technicianId())
                        .map(technicianService::findById)
                        .orElse(null);

        ServiceOrder order =
                ServiceOrder.open(
                        device,
                        origin,
                        dto.revision(),
                        dto.problem(),
                        dto.observation(),
                        dto.budgetFee(),
                        dto.hasUrgency(),
                        technician,
                        clock.instant());
        ServiceOrder saved = deviceRepository.save(order);
        eventRecorder.record(
                ObservabilityEventCatalog.DEVICE_CREATED,
                Map.of("device.urgency", dto.hasUrgency() ? "urgent" : "normal"));
        return saved.getId();
    }

    private CustomerDevice deviceOfOrigin(ServiceOrder origin, Customer customer) {
        CustomerDevice device = origin.getCustomerDevice();
        if (device.getCustomer().getIdCustomer() != customer.getIdCustomer()) {
            throw new BadRequestException(
                    "A OS de origem %d pertence a outro cliente", origin.getId());
        }
        // Any order of the device, not only the origin: an older ENTREGUE origin must not
        // reopen a device that a later order discarded (decision 3). This specific conflict is
        // checked before the general "not delivered" rule so a DESCARTADO origin keeps the
        // customer-device.disposed code promised by section 4.3.
        if (deviceRepository.existsByCustomerDeviceIdAndDeviceStatus(
                device.getId(), DeviceStatusEnum.DESCARTADO)) {
            throw ServiceOrderConflictException.disposed(device.getId());
        }
        // Decision 7: only a delivered order is a valid origin of a revision.
        if (origin.getDeviceStatus() != DeviceStatusEnum.ENTREGUE) {
            throw new BadRequestException("A OS de origem %d não está entregue", origin.getId());
        }
        // Decision 3: the physical device accepts one open order at a time.
        if (deviceRepository.existsOpenOrder(device.getId())) {
            throw ServiceOrderConflictException.hasOpenOrder(device.getId());
        }
        return device;
    }

    private CustomerDevice newCustomerDevice(Customer customer, DeviceInputDtoRecord dto) {
        BrandsModelsTypes brandModelType =
                typeBrandModelService.createOrReturnExistentBrandModelType(dto.typeBrandModel());
        List<Integer> colorIds =
                dto.colors().stream()
                        .map(colorService::createOrReturnExistentColor)
                        .map(Color::getIdColor)
                        .distinct()
                        .toList();
        return new CustomerDevice(customer, brandModelType, colorIds);
    }

    /** Returns whether the status actually changed (a repeated status is a no-op). */
    public boolean changeStatus(int orderId, DeviceStatusEnum newStatus, String origin) {
        ServiceOrder order = fetch(orderId);
        return applyStatus(order, newStatus, origin);
    }

    public void markUrgent(int orderId, boolean urgency) {
        ServiceOrder order = fetch(orderId);
        if (order.markUrgent(urgency)) {
            recordUrgencyChange(urgency);
        }
    }

    public void markRevision(int orderId, boolean revision) {
        fetch(orderId).markRevision(revision);
    }

    /**
     * Legacy full update ({@code PUT /v1/device/update}). Details, dates and flags are applied
     * before the status, so closing in the same request still works and a closed order accepts a
     * request that repeats its persisted values. The statuses that reset urgency ignore the
     * requested urgency; the revision is kept as sent (decision 7).
     */
    public void update(DeviceUpdateInputDtoRecord dto) {
        ServiceOrder order = fetch(dto.deviceId());
        BigDecimal previousBudgetFee = order.getBudgetFee();
        BigDecimal previousServiceValue = order.getServiceValue();
        DeviceStatusEnum newStatus = dto.deviceStatus();
        Technician technician =
                Optional.ofNullable(dto.technicianId())
                        .map(technicianService::findById)
                        .orElse(null);

        // Unmarking the revision first lets the same request charge the order (decision 13).
        if (!dto.revision()) {
            order.markRevision(false);
        }
        order.updateDetails(
                dto.problem(),
                dto.observation(),
                dto.budget(),
                dto.budgetFee(),
                dto.serviceValue(),
                technician);
        order.changeDates(dto.entryDate(), dto.departureDate());
        boolean effectiveUrgency = !newStatus.resetsUrgency() && dto.hasUrgency();
        if (order.markUrgent(effectiveUrgency)) {
            recordUrgencyChange(effectiveUrgency);
        }
        order.markRevision(dto.revision());
        applyStatus(order, newStatus, "device_update");
        order.refreshBudgetFeeCollected(
                paymentRepository.sumPaymentValueByDeviceIdAndCategory(
                        order.getId(), PaymentCategoryEnum.TAXA_ORCAMENTO.getDbValue()));

        recordBudgetChange("budget_fee", previousBudgetFee, dto.budgetFee());
        recordBudgetChange("service_value", previousServiceValue, dto.serviceValue());
    }

    /** 404 when the order does not exist, 409 when it is closed (decision 9). */
    @Transactional(readOnly = true)
    public void ensureOpenForContact(int orderId) {
        ServiceOrder order = fetch(orderId);
        if (order.isClosed()) {
            throw ServiceOrderConflictException.closed(orderId);
        }
    }

    /** Customer of the order, or empty when the order has no customer linked. */
    public Optional<Integer> customerIdOf(int orderId) {
        return Optional.ofNullable(fetch(orderId).getCustomer()).map(Customer::getIdCustomer);
    }

    /** Status carried by the latest contact of the order (API #193). */
    public void applyContactStatus(int orderId, DeviceStatusEnum status) {
        applyStatus(fetch(orderId), status, "customer_contact");
    }

    @Transactional(readOnly = true)
    public void ensureExists(int orderId) {
        fetch(orderId);
    }

    private ServiceOrder fetch(int orderId) {
        return deviceRepository
                .findById(orderId)
                .orElseThrow(() -> NotFoundException.of("Aparelho", orderId));
    }

    private boolean applyStatus(ServiceOrder order, DeviceStatusEnum newStatus, String origin) {
        DeviceStatusEnum previous = order.getDeviceStatus();
        boolean previousUrgency = order.isUrgency();
        Instant now = clock.instant();
        if (!order.changeStatus(newStatus, now)) {
            return false;
        }
        eventRecorder.record(
                ObservabilityEventCatalog.DEVICE_STATUS_CHANGED,
                Map.of(
                        "status.previous", previous.name().toLowerCase(Locale.ROOT),
                        "status.new", newStatus.name().toLowerCase(Locale.ROOT),
                        "change.origin", origin));
        if (previousUrgency && !order.isUrgency()) {
            recordUrgencyChange(false);
        }
        if (newStatus.isClosed()) {
            Instant entry =
                    Optional.ofNullable(order.getEntryDate())
                            .map(Timestamp::toInstant)
                            .orElse(null);
            eventRecorder.record(
                    ObservabilityEventCatalog.DEVICE_CLOSED,
                    Map.of(
                            "status.new", newStatus.name().toLowerCase(Locale.ROOT),
                            "turnaround.band", TurnaroundBand.of(entry, now)));
        }
        return true;
    }

    private static final String WARRANTY_EXPIRED = "warranty.expired";
    private static final String WARRANTY_NONE = "warranty.none";
    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private void recordUrgencyChange(boolean current) {
        eventRecorder.record(
                ObservabilityEventCatalog.DEVICE_URGENCY_CHANGED,
                Map.of("device.urgency", current ? "urgent" : "normal"));
    }

    /** Null and zero both mean "no amount"; only the new value's band is emitted. */
    private void recordBudgetChange(String field, BigDecimal previous, BigDecimal current) {
        BigDecimal before = Optional.ofNullable(previous).orElse(BigDecimal.ZERO);
        BigDecimal after = Optional.ofNullable(current).orElse(BigDecimal.ZERO);
        int comparison = after.compareTo(before);
        if (comparison == 0) {
            return;
        }
        String changeType;
        if (before.signum() == 0) {
            changeType = "set";
        } else if (after.signum() == 0) {
            changeType = "cleared";
        } else {
            changeType = comparison > 0 ? "increase" : "decrease";
        }
        eventRecorder.record(
                ObservabilityEventCatalog.DEVICE_BUDGET_CHANGED,
                Map.of(
                        "budget.field", field,
                        "budget.change_type", changeType,
                        "budget.value_band", ValueBand.of(after)));
    }
}
