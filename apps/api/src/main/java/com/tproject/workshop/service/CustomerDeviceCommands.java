package com.tproject.workshop.service;

import com.tproject.workshop.dto.customerdevice.CustomerDeviceCreateRequest;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceMergeRequest;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceUpdateRequest;
import com.tproject.workshop.enums.DeviceVoltage;
import com.tproject.workshop.exception.BadRequestException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.exception.ServiceOrderConflictException;
import com.tproject.workshop.labelscan.LabelScanConsumption;
import com.tproject.workshop.model.BrandsModelsTypes;
import com.tproject.workshop.model.Color;
import com.tproject.workshop.model.Customer;
import com.tproject.workshop.model.CustomerDevice;
import com.tproject.workshop.model.ServiceOrder;
import com.tproject.workshop.repository.CustomerDeviceRepository;
import com.tproject.workshop.repository.CustomerRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Write side of physical customer devices (JPA, transactional). */
@Service
@RequiredArgsConstructor
@Transactional
public class CustomerDeviceCommands {

    private final CustomerDeviceRepository customerDeviceRepository;
    private final CustomerRepository customerRepository;
    private final ServiceOrderRepository serviceOrderRepository;
    private final TypesBrandsModelsService typeBrandModelService;
    private final ColorService colorService;
    private final LabelScanConsumption labelScanConsumption;

    public int create(CustomerDeviceCreateRequest request) {
        Customer customer =
                customerRepository
                        .findById(request.customerId())
                        .orElseThrow(() -> NotFoundException.of("Cliente", request.customerId()));
        BrandsModelsTypes bmt =
                typeBrandModelService.createOrReturnExistentBrandModelType(
                        request.typeBrandModel());
        List<Integer> colorIds = resolveColorIds(request.colors());

        CustomerDevice device = new CustomerDevice(customer, bmt, colorIds);
        device.setSerialNumber(trimToNull(request.serialNumber()));
        device.setLabel(trimToNull(request.label()));
        device.setPhysicalNotes(trimToNull(request.physicalNotes()));
        return customerDeviceRepository.save(device).getId();
    }

    public int update(int id, CustomerDeviceUpdateRequest request) {
        CustomerDevice device = fetch(id);
        UUID labelScanId =
                request.labelScanId() == null
                        ? null
                        : labelScanConsumption.validate(
                                request.labelScanId(),
                                device.getCustomer().getIdCustomer(),
                                LabelScanConsumption.Target.DEVICE_PATCH,
                                device.getId());
        if (request.typeBrandModel() != null) {
            BrandsModelsTypes bmt =
                    typeBrandModelService.findExistentBrandModelTypeOrFail(
                            request.typeBrandModel());
            device.setBrandsModelsTypes(bmt);
        }
        if (request.colors() != null) {
            if (request.colors().isEmpty()) {
                throw new BadRequestException("A lista de cores não pode ser vazia");
            }
            device.setColorIds(resolveColorIds(request.colors()));
        }
        if (request.serialNumber() != null) {
            device.setSerialNumber(trimToNull(request.serialNumber()));
        }
        if (request.label() != null) {
            device.setLabel(trimToNull(request.label()));
        }
        if (request.physicalNotes() != null) {
            device.setPhysicalNotes(trimToNull(request.physicalNotes()));
        }
        if (request.voltage() != null) {
            device.setVoltage(
                    request.voltage().isEmpty()
                            ? null
                            : DeviceVoltage.parseOptional(request.voltage()));
        }
        CustomerDevice saved = customerDeviceRepository.save(device);
        if (labelScanId != null) {
            labelScanConsumption.consume(labelScanId, saved);
        }
        return device.getId();
    }

    public int merge(int targetId, CustomerDeviceMergeRequest request) {
        CustomerDevice target = fetch(targetId);

        List<Integer> distinctSourceIds = new ArrayList<>(new LinkedHashSet<>(request.sourceIds()));
        if (distinctSourceIds.contains(targetId)) {
            throw new BadRequestException(
                    "O aparelho de destino AP-%d não pode estar em sourceIds", targetId);
        }

        List<CustomerDevice> loadedSources = customerDeviceRepository.findByIdIn(distinctSourceIds);
        Map<Integer, CustomerDevice> sourceById =
                loadedSources.stream()
                        .collect(Collectors.toMap(CustomerDevice::getId, Function.identity()));

        List<CustomerDevice> sources = new ArrayList<>(distinctSourceIds.size());
        for (Integer sourceId : distinctSourceIds) {
            CustomerDevice source = sourceById.get(sourceId);
            if (source == null) {
                throw NotFoundException.of("Aparelho", sourceId);
            }
            if (source.getCustomer().getIdCustomer() != target.getCustomer().getIdCustomer()) {
                throw ServiceOrderConflictException.mergeDifferentCustomer(targetId, sourceId);
            }
            sources.add(source);
        }

        List<Integer> allIds = new ArrayList<>(distinctSourceIds.size() + 1);
        allIds.add(targetId);
        allIds.addAll(distinctSourceIds);

        List<ServiceOrder> allOrders = serviceOrderRepository.findByCustomerDeviceIdIn(allIds);
        Map<Integer, List<CustomerDeviceRules.Visit>> visitsByDevice =
                allOrders.stream()
                        .collect(
                                Collectors.groupingBy(
                                        o -> o.getCustomerDevice().getId(),
                                        Collectors.mapping(
                                                o ->
                                                        new CustomerDeviceRules.Visit(
                                                                o.getId(),
                                                                o.getCustomerDevice().getId(),
                                                                o.getDeviceStatus(),
                                                                o.getEntryDate().toInstant(),
                                                                o.getDepartureDate() != null
                                                                        ? o.getDepartureDate()
                                                                                .toInstant()
                                                                        : null,
                                                                o.getClosedAt() != null
                                                                        ? o.getClosedAt()
                                                                                .toInstant()
                                                                        : null),
                                                Collectors.toList())));

        List<CustomerDeviceRules.DeviceSnapshot> snapshots = new ArrayList<>(allIds.size());
        snapshots.add(toSnapshot(target, visitsByDevice.getOrDefault(targetId, List.of())));
        for (CustomerDevice source : sources) {
            snapshots.add(
                    toSnapshot(source, visitsByDevice.getOrDefault(source.getId(), List.of())));
        }
        CustomerDeviceRules.validateMergeSet(snapshots);

        for (ServiceOrder order : allOrders) {
            if (order.getCustomerDevice().getId() != targetId) {
                order.moveToCustomerDevice(target);
            }
        }
        serviceOrderRepository.saveAll(allOrders);

        for (CustomerDevice source : sources) {
            if (isBlank(target.getLabel()) && !isBlank(source.getLabel())) {
                target.setLabel(source.getLabel());
            }
            if (isBlank(target.getSerialNumber()) && !isBlank(source.getSerialNumber())) {
                target.setSerialNumber(source.getSerialNumber());
            }
            if (isBlank(target.getPhysicalNotes()) && !isBlank(source.getPhysicalNotes())) {
                target.setPhysicalNotes(source.getPhysicalNotes());
            }
        }
        customerDeviceRepository.save(target);
        customerDeviceRepository.deleteAll(sources);
        return target.getId();
    }

    private CustomerDevice fetch(int id) {
        return customerDeviceRepository
                .findById(id)
                .orElseThrow(() -> NotFoundException.of("Aparelho", id));
    }

    private List<Integer> resolveColorIds(List<String> colors) {
        return colors.stream()
                .map(colorService::createOrReturnExistentColor)
                .map(Color::getIdColor)
                .distinct()
                .toList();
    }

    private static CustomerDeviceRules.DeviceSnapshot toSnapshot(
            CustomerDevice device, List<CustomerDeviceRules.Visit> visits) {
        List<Integer> sortedColors =
                device.getColorIds() != null
                        ? device.getColorIds().stream().sorted().toList()
                        : List.of();
        return new CustomerDeviceRules.DeviceSnapshot(
                device.getId(),
                device.getCustomer().getIdCustomer(),
                device.getBrandsModelsTypes().getId(),
                sortedColors,
                device.getSerialNumber(),
                device.getLabel(),
                visits);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
