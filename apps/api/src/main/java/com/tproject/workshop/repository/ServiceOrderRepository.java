package com.tproject.workshop.repository;

import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.model.ServiceOrder;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ServiceOrderRepository extends JpaRepository<ServiceOrder, Integer> {
    List<ServiceOrder> findByCustomerDeviceCustomerIdCustomerOrderByEntryDateDesc(int customerId);

    /** Whether any order of the physical device has the status (decision 3: disposed device). */
    boolean existsByCustomerDeviceIdAndDeviceStatus(
            int customerDeviceId, ServiceOrderStatusEnum status);

    /** Open orders of the device (decision 3: one open order per physical device). */
    @Query(
            "SELECT COUNT(o) > 0 FROM ServiceOrder o WHERE o.customerDevice.id = :deviceId"
                    + " AND o.deviceStatus NOT IN (com.tproject.workshop.enums.ServiceOrderStatusEnum.ENTREGUE,"
                    + " com.tproject.workshop.enums.ServiceOrderStatusEnum.DESCARTADO)")
    boolean existsOpenOrder(@Param("deviceId") int customerDeviceId);

    /** Latest departure of another order of the device that entered before {@code entryDate}. */
    @Query(
            "SELECT MAX(o.departureDate) FROM ServiceOrder o WHERE o.customerDevice.id = :deviceId"
                    + " AND o.id <> :orderId AND o.entryDate < :entryDate")
    Timestamp findPreviousDeparture(
            @Param("deviceId") int customerDeviceId,
            @Param("orderId") int orderId,
            @Param("entryDate") Timestamp entryDate);

    /** Earliest entry of another order of the device that entered after {@code entryDate}. */
    @Query(
            "SELECT MIN(o.entryDate) FROM ServiceOrder o WHERE o.customerDevice.id = :deviceId"
                    + " AND o.id <> :orderId AND o.entryDate > :entryDate")
    Timestamp findNextEntry(
            @Param("deviceId") int customerDeviceId,
            @Param("orderId") int orderId,
            @Param("entryDate") Timestamp entryDate);

    /**
     * Another order that blocks undoing the closing (decision 8): open or later on the same device,
     * or linked to this one as origin.
     */
    @Query(
            "SELECT COUNT(o) > 0 FROM ServiceOrder o WHERE o.id <> :orderId AND ("
                    + " o.originOrder.id = :orderId OR (o.customerDevice.id = :deviceId AND ("
                    + " o.entryDate > :entryDate OR o.deviceStatus NOT IN ("
                    + "com.tproject.workshop.enums.ServiceOrderStatusEnum.ENTREGUE,"
                    + " com.tproject.workshop.enums.ServiceOrderStatusEnum.DESCARTADO))))")
    boolean existsSubsequentOrder(
            @Param("orderId") int orderId,
            @Param("deviceId") int customerDeviceId,
            @Param("entryDate") Timestamp entryDate);

    Optional<ServiceOrder> findFirstByCustomerDeviceIdAndDeviceStatusOrderByDepartureDateDescIdDesc(
            int customerDeviceId, ServiceOrderStatusEnum status);

    List<ServiceOrder> findByCustomerDeviceIdIn(List<Integer> customerDeviceIds);

    /**
     * Status of the order, locking its row ({@code SELECT ... FOR UPDATE}) until the transaction
     * ends. Serializes writes that depend on a per-order count (the photo limit) without touching
     * the aggregate or its {@code @Version}.
     */
    @Query(
            value = "SELECT device_status FROM service_orders WHERE id = :orderId FOR UPDATE",
            nativeQuery = true)
    Optional<String> lockStatusById(@Param("orderId") int orderId);

    @Modifying
    @Query("UPDATE ServiceOrder d SET d.lastViewedAt = :lastViewedAt WHERE d.id = :deviceId")
    int updateLastViewedAt(
            @Param("deviceId") int deviceId, @Param("lastViewedAt") Timestamp lastViewedAt);
}
