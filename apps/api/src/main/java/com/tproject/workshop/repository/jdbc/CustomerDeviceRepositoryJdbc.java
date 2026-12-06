package com.tproject.workshop.repository.jdbc;

import com.tproject.workshop.dto.customerdevice.CustomerDeviceColorResponse;
import com.tproject.workshop.dto.customerdevice.CustomerLookupResponse;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;

public interface CustomerDeviceRepositoryJdbc {

    record DeviceRow(
            int id,
            int customerId,
            String customerName,
            int brandModelTypeId,
            int typeId,
            String typeName,
            int brandId,
            String brandName,
            int modelId,
            String modelName,
            List<Integer> sortedColorIds,
            List<CustomerDeviceColorResponse> colors,
            String serialNumber,
            String label,
            String physicalNotes) {}

    record OrderRow(
            int id,
            int customerDeviceId,
            ServiceOrderStatusEnum status,
            Instant entryDate,
            Instant departureDate,
            Instant closedAt,
            String problem,
            String observation,
            String budget,
            BigDecimal budgetFee,
            BigDecimal serviceValue,
            boolean revision,
            boolean urgency,
            Integer originOrderId,
            Integer warrantyDays,
            String technicianName) {}

    List<DeviceRow> findDevicesByCustomerId(int customerId);

    Optional<DeviceRow> findDeviceById(int deviceId);

    List<DeviceRow> findDuplicateBucketDevices();

    List<OrderRow> findOrdersByDeviceIds(List<Integer> deviceIds);

    Optional<CustomerLookupResponse> lookupByDeviceId(int deviceId);

    Optional<CustomerLookupResponse> lookupByOrderId(int orderId);

    Page<CustomerLookupResponse> lookupByDigits(
            String digits, Integer excludeCustomerId, int page, int size);

    Page<CustomerLookupResponse> lookupByText(String searchText, int page, int size);
}
