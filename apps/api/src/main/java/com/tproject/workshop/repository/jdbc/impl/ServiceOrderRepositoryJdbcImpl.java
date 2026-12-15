package com.tproject.workshop.repository.jdbc.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tproject.workshop.dto.serviceorder.AccessoriesResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSearchQuery;
import com.tproject.workshop.dto.serviceorder.ServiceOrderSummaryResponse;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.repository.jdbc.ServiceOrderRepositoryJdbc;
import com.tproject.workshop.utils.UtilsSql;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ServiceOrderRepositoryJdbcImpl implements ServiceOrderRepositoryJdbc {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public Optional<ServiceOrderResponse> findById(int orderId, Duration undoCloseWindow) {
        MapSqlParameterSource params =
                new MapSqlParameterSource()
                        .addValue("ORDER_ID", orderId, Types.INTEGER)
                        .addValue("UNDO_WINDOW_SECONDS", undoCloseWindow.toSeconds(), Types.BIGINT);
        List<String> rows =
                jdbcTemplate.queryForList(
                        UtilsSql.getQuery("serviceorder/getServiceOrder"), params, String.class);
        return rows.stream().findFirst().map(this::readOrder);
    }

    private ServiceOrderResponse readOrder(String json) {
        try {
            return objectMapper.readValue(json, ServiceOrderResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Invalid service order JSON", e);
        }
    }

    @Override
    public Page<ServiceOrderSummaryResponse> list(
            ServiceOrderQuery query,
            ServiceOrderSearchQuery search,
            String orderByField,
            String orderByDirection,
            String alert,
            int readyDays,
            int noContactDays) {
        MapSqlParameterSource params =
                new MapSqlParameterSource()
                        .addValue("STATUS", UtilsSql.toLiteralArray(query.status()))
                        .addValue("TECHNICIAN_ID", query.technicianId(), Types.INTEGER)
                        .addValue("HAS_URGENCY", query.urgency(), Types.BOOLEAN)
                        .addValue("HAS_REVISION", query.revision(), Types.BOOLEAN)
                        .addValue("DEVICE_TYPES", UtilsSql.toLiteralArray(query.deviceTypes()))
                        .addValue("DEVICE_BRANDS", UtilsSql.toLiteralArray(query.deviceBrands()))
                        .addValue(
                                "INITIAL_ENTRY_DATE",
                                toSqlDate(query.initialEntryDate()),
                                Types.DATE)
                        .addValue("FINAL_ENTRY_DATE", toSqlDate(query.finalEntryDate()), Types.DATE)
                        .addValue(
                                "INITIAL_DEPARTURE_DATE",
                                toSqlDate(query.initialDepartureDate()),
                                Types.DATE)
                        .addValue(
                                "FINAL_DEPARTURE_DATE",
                                toSqlDate(query.finalDepartureDate()),
                                Types.DATE)
                        .addValue("ALERT", alert, Types.VARCHAR)
                        .addValue("READY_DAYS", readyDays, Types.INTEGER)
                        .addValue("NO_CONTACT_DAYS", noContactDays, Types.INTEGER)
                        .addValue("ORDER_ID", search.orderId(), Types.INTEGER)
                        .addValue("CUSTOMER_DEVICE_ID", search.customerDeviceId(), Types.INTEGER)
                        .addValue("PHONE_SUFFIX", search.phoneSuffix(), Types.VARCHAR)
                        .addValue("PHONE_FULL", search.phoneFull(), Types.VARCHAR)
                        .addValue("DOCUMENT", search.document(), Types.VARCHAR)
                        .addValue("TEXT_QUERY", search.text(), Types.VARCHAR)
                        .addValue("ORDER_BY_FIELD", orderByField, Types.VARCHAR)
                        .addValue("ORDER_BY_DIRECTION", orderByDirection, Types.VARCHAR)
                        .addValue("PAGE_SIZE", query.size())
                        .addValue("OFFSET", (long) query.page() * query.size());
        long[] total = {0};
        List<ServiceOrderSummaryResponse> rows =
                jdbcTemplate.query(
                        UtilsSql.getQuery("serviceorder/listServiceOrders"),
                        params,
                        (rs, rowNum) -> {
                            total[0] = rs.getLong("total_count");
                            return summary(rs);
                        });
        return new PageImpl<>(rows, PageRequest.of(query.page(), query.size()), total[0]);
    }

    private static ServiceOrderSummaryResponse summary(ResultSet rs) throws SQLException {
        return new ServiceOrderSummaryResponse(
                rs.getInt("id"),
                rs.getString("code"),
                rs.getInt("customer_device_id"),
                rs.getString("customer_device_code"),
                rs.getInt("customer_id"),
                rs.getString("customer_name"),
                rs.getString("type"),
                rs.getString("brand"),
                rs.getString("model"),
                rs.getString("label"),
                rs.getString("serial_number"),
                Optional.ofNullable(rs.getString("status"))
                        .map(ServiceOrderStatusEnum::fromString)
                        .orElse(null),
                rs.getString("problem"),
                rs.getBigDecimal("budget_fee"),
                rs.getBigDecimal("service_value"),
                rs.getBoolean("urgency"),
                rs.getBoolean("revision"),
                (Integer) rs.getObject("technician_id"),
                rs.getString("technician_name"),
                toLocalDateTime(rs.getTimestamp("entry_date")),
                toLocalDateTime(rs.getTimestamp("departure_date")),
                (Integer) rs.getObject("warranty_days"),
                Optional.ofNullable(rs.getDate("warranty_until"))
                        .map(Date::toLocalDate)
                        .orElse(null),
                rs.getBoolean("in_warranty"));
    }

    @Override
    public List<AccessoriesResponse.Item> searchAccessories(String queryKey, int limit) {
        return jdbcTemplate.query(
                UtilsSql.getQuery("serviceorder/searchAccessories"),
                new MapSqlParameterSource()
                        .addValue("QUERY_KEY", queryKey, Types.VARCHAR)
                        .addValue("LIMIT", limit),
                (rs, rowNum) ->
                        new AccessoriesResponse.Item(rs.getInt("id"), rs.getString("name")));
    }

    @Override
    public List<AccessoriesResponse.Item> suggestAccessories(Integer typeId, int limit) {
        return jdbcTemplate.query(
                UtilsSql.getQuery("serviceorder/suggestAccessories"),
                new MapSqlParameterSource()
                        .addValue("TYPE_ID", typeId, Types.INTEGER)
                        .addValue("LIMIT", limit),
                (rs, rowNum) ->
                        new AccessoriesResponse.Item(rs.getInt("id"), rs.getString("name")));
    }

    @Override
    public void replaceAccessories(int orderId, List<String> names) {
        MapSqlParameterSource order = new MapSqlParameterSource("ORDER_ID", orderId);
        jdbcTemplate.update(
                "DELETE FROM service_order_accessories WHERE id_service_order = :ORDER_ID", order);
        Set<String> distinct = new LinkedHashSet<>();
        names.stream().map(String::trim).filter(n -> !n.isEmpty()).forEach(distinct::add);
        List<Integer> ids = new ArrayList<>();
        for (String name : distinct) {
            ids.add(
                    jdbcTemplate.queryForObject(
                            UtilsSql.getQuery("serviceorder/findOrCreateAccessory"),
                            new MapSqlParameterSource("NAME", name),
                            Integer.class));
        }
        for (Integer id : new LinkedHashSet<>(ids)) {
            jdbcTemplate.update(
                    "INSERT INTO service_order_accessories (id_service_order, id_accessory)"
                            + " VALUES (:ORDER_ID, :ACCESSORY_ID) ON CONFLICT DO NOTHING",
                    new MapSqlParameterSource("ORDER_ID", orderId).addValue("ACCESSORY_ID", id));
        }
    }

    private static Date toSqlDate(LocalDate date) {
        return Optional.ofNullable(date).map(Date::valueOf).orElse(null);
    }

    private static LocalDateTime toLocalDateTime(Timestamp ts) {
        return Optional.ofNullable(ts).map(Timestamp::toLocalDateTime).orElse(null);
    }
}
