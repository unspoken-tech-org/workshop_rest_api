package com.tproject.workshop.dto.serviceorder;

import com.tproject.workshop.enums.DeviceVoltage;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Full service order. {@code warnings} is filled only by writes that accept a revision outside the
 * warranty (decision 13): {@code warranty.expired} or {@code warranty.none}.
 */
public record ServiceOrderResponse(
        int id,
        String code,
        ServiceOrderStatusEnum status,
        String problem,
        String observation,
        String budget,
        BigDecimal budgetFee,
        BigDecimal serviceValue,
        boolean budgetFeeCollected,
        boolean urgency,
        boolean revision,
        Integer originOrderId,
        Integer warrantyDays,
        LocalDate warrantyUntil,
        boolean inWarranty,
        LocalDateTime entryDate,
        LocalDateTime departureDate,
        LocalDateTime closedAt,
        boolean canUndoClose,
        LocalDateTime undoCloseUntil,
        LocalDateTime lastUpdate,
        Technician technician,
        List<Accessory> accessories,
        CustomerDevice customerDevice,
        Customer customer,
        List<Payment> payments,
        List<Contact> customerContacts,
        List<History> history,
        List<ServiceOrderSummaryResponse> otherOrdersOfSameDevice,
        List<OtherDevice> otherCustomerDevices,
        List<String> warnings,
        LocalDate originWarrantyUntil) {

    public ServiceOrderResponse withWarnings(List<String> newWarnings, LocalDate originUntil) {
        return new ServiceOrderResponse(
                id,
                code,
                status,
                problem,
                observation,
                budget,
                budgetFee,
                serviceValue,
                budgetFeeCollected,
                urgency,
                revision,
                originOrderId,
                warrantyDays,
                warrantyUntil,
                inWarranty,
                entryDate,
                departureDate,
                closedAt,
                canUndoClose,
                undoCloseUntil,
                lastUpdate,
                technician,
                accessories,
                customerDevice,
                customer,
                payments,
                customerContacts,
                history,
                otherOrdersOfSameDevice,
                otherCustomerDevices,
                List.copyOf(newWarnings),
                originUntil);
    }

    public record Technician(int id, String name) {}

    public record Accessory(int id, String name) {}

    public record CustomerDevice(
            int id,
            String code,
            String type,
            String brand,
            String model,
            List<String> colors,
            String serialNumber,
            String label,
            String physicalNotes,
            DeviceVoltage voltage) {}

    public record Customer(int id, String name, String cpf, String notes, List<Phone> phones) {}

    public record Phone(int id, String number, boolean main, String name) {}

    public record Payment(
            int id,
            LocalDateTime paymentDate,
            String paymentType,
            BigDecimal paymentValue,
            String category,
            String receivedBy) {}

    public record Contact(
            int id,
            Integer technicianId,
            String technicianName,
            String phone,
            String phoneLabel,
            boolean mainPhone,
            boolean automated,
            String deliveryStatus,
            String deviceStatus,
            String type,
            boolean hasMadeContact,
            LocalDateTime lastContact,
            String conversation) {}

    public record History(String field, String oldValue, String newValue, LocalDateTime date) {}

    public record OtherDevice(
            int id,
            String code,
            String type,
            String brand,
            String model,
            String label,
            String serialNumber,
            Integer lastOrderId,
            ServiceOrderStatusEnum lastOrderStatus) {}
}
