package com.tproject.workshop.repository.jdbc.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tproject.workshop.config.TimeConfig;
import com.tproject.workshop.dto.customerdevice.CustomerDeviceColorResponse;
import com.tproject.workshop.dto.customerdevice.CustomerLookupResponse;
import com.tproject.workshop.enums.CustomerLookupMatchEnum;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import com.tproject.workshop.repository.jdbc.CustomerDeviceRepositoryJdbc;
import com.tproject.workshop.utils.UtilsSql;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CustomerDeviceRepositoryJdbcImpl implements CustomerDeviceRepositoryJdbc {

    private static final TypeReference<List<CustomerDeviceColorResponse>> COLORS_TYPE =
            new TypeReference<>() {};

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public List<DeviceRow> findDevicesByCustomerId(int customerId) {
        MapSqlParameterSource params =
                new MapSqlParameterSource().addValue("CUSTOMER_ID", customerId, Types.INTEGER);
        return jdbcTemplate.query(
                UtilsSql.getQuery("customerdevice/findDevicesByCustomerId"),
                params,
                deviceRowMapper());
    }

    @Override
    public Optional<DeviceRow> findDeviceById(int deviceId) {
        MapSqlParameterSource params =
                new MapSqlParameterSource().addValue("DEVICE_ID", deviceId, Types.INTEGER);
        try {
            return Optional.ofNullable(
                    jdbcTemplate.queryForObject(
                            UtilsSql.getQuery("customerdevice/findDeviceById"),
                            params,
                            deviceRowMapper()));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    @Override
    public List<DeviceRow> findDuplicateBucketDevices() {
        return jdbcTemplate.query(
                UtilsSql.getQuery("customerdevice/findDuplicateBucketDevices"), deviceRowMapper());
    }

    @Override
    public List<OrderRow> findOrdersByDeviceIds(List<Integer> deviceIds) {
        if (deviceIds.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource params =
                new MapSqlParameterSource().addValue("DEVICE_IDS", deviceIds);
        return jdbcTemplate.query(
                UtilsSql.getQuery("customerdevice/findOrdersByDeviceIds"),
                params,
                orderRowMapper());
    }

    @Override
    public Optional<CustomerLookupResponse> lookupByDeviceId(int deviceId) {
        MapSqlParameterSource params =
                new MapSqlParameterSource().addValue("DEVICE_ID", deviceId, Types.INTEGER);
        try {
            return Optional.ofNullable(
                    jdbcTemplate.queryForObject(
                            UtilsSql.getQuery("customerdevice/lookupByDeviceId"),
                            params,
                            (rs, rowNum) ->
                                    new CustomerLookupResponse(
                                            rs.getInt("customer_id"),
                                            rs.getString("name"),
                                            rs.getString("cpf"),
                                            rs.getString("primary_phone"),
                                            rs.getString("notes"),
                                            CustomerLookupMatchEnum.DEVICE,
                                            rs.getInt("matched_customer_device_id"),
                                            null)));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<CustomerLookupResponse> lookupByOrderId(int orderId) {
        MapSqlParameterSource params =
                new MapSqlParameterSource().addValue("ORDER_ID", orderId, Types.INTEGER);
        try {
            return Optional.ofNullable(
                    jdbcTemplate.queryForObject(
                            UtilsSql.getQuery("customerdevice/lookupByOrderId"),
                            params,
                            (rs, rowNum) ->
                                    new CustomerLookupResponse(
                                            rs.getInt("customer_id"),
                                            rs.getString("name"),
                                            rs.getString("cpf"),
                                            rs.getString("primary_phone"),
                                            rs.getString("notes"),
                                            CustomerLookupMatchEnum.ORDER,
                                            rs.getInt("matched_customer_device_id"),
                                            rs.getInt("matched_service_order_id"))));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    @Override
    public Page<CustomerLookupResponse> lookupByDigits(
            String digits, Integer excludeCustomerId, int page, int size) {
        MapSqlParameterSource params =
                new MapSqlParameterSource()
                        .addValue("DIGITS", digits, Types.VARCHAR)
                        .addValue("EXCLUDE_CUSTOMER_ID", excludeCustomerId, Types.INTEGER)
                        .addValue("PAGE_SIZE", size, Types.INTEGER)
                        .addValue("OFFSET", (long) page * size, Types.BIGINT);
        List<CustomerLookupResponse> content =
                size > 0
                        ? jdbcTemplate.query(
                                UtilsSql.getQuery("customerdevice/lookupByDigits"),
                                params,
                                customerLookupRowMapper())
                        : List.of();
        Long total =
                jdbcTemplate.queryForObject(
                        UtilsSql.getQuery("customerdevice/lookupByDigits.count"),
                        params,
                        Long.class);
        return new PageImpl<>(
                content, PageRequest.of(page, Math.max(size, 1)), total != null ? total : 0L);
    }

    @Override
    public Page<CustomerLookupResponse> lookupByText(String searchText, int page, int size) {
        MapSqlParameterSource params =
                new MapSqlParameterSource()
                        .addValue("SEARCH_TEXT", searchText, Types.VARCHAR)
                        .addValue("PAGE_SIZE", size, Types.INTEGER)
                        .addValue("OFFSET", (long) page * size, Types.BIGINT);
        List<CustomerLookupResponse> content =
                jdbcTemplate.query(
                        UtilsSql.getQuery("customerdevice/lookupByText"),
                        params,
                        customerLookupRowMapper());
        Long total =
                jdbcTemplate.queryForObject(
                        UtilsSql.getQuery("customerdevice/lookupByText.count"), params, Long.class);
        return new PageImpl<>(content, PageRequest.of(page, size), total != null ? total : 0L);
    }

    private RowMapper<CustomerLookupResponse> customerLookupRowMapper() {
        return (rs, rowNum) ->
                new CustomerLookupResponse(
                        rs.getInt("customer_id"),
                        rs.getString("name"),
                        rs.getString("cpf"),
                        rs.getString("primary_phone"),
                        rs.getString("notes"),
                        CustomerLookupMatchEnum.CUSTOMER,
                        null,
                        null);
    }

    private RowMapper<DeviceRow> deviceRowMapper() {
        return (rs, rowNum) ->
                new DeviceRow(
                        rs.getInt("id"),
                        rs.getInt("customer_id"),
                        rs.getString("customer_name"),
                        rs.getInt("brand_model_type_id"),
                        rs.getInt("type_id"),
                        rs.getString("type_name"),
                        rs.getInt("brand_id"),
                        rs.getString("brand_name"),
                        rs.getInt("model_id"),
                        rs.getString("model_name"),
                        extractSortedIntArray(rs, "color_ids"),
                        parseColors(rs.getString("colors_json")),
                        rs.getString("serial_number"),
                        rs.getString("label"),
                        rs.getString("physical_notes"));
    }

    private RowMapper<OrderRow> orderRowMapper() {
        return (rs, rowNum) ->
                new OrderRow(
                        rs.getInt("id"),
                        rs.getInt("customer_device_id"),
                        ServiceOrderStatusEnum.valueOf(rs.getString("device_status")),
                        toWorkshopInstant(rs, "entry_date"),
                        toWorkshopInstant(rs, "departure_date"),
                        toWorkshopInstant(rs, "closed_at"),
                        rs.getString("problem"),
                        rs.getString("observation"),
                        rs.getString("budget"),
                        rs.getBigDecimal("budget_fee"),
                        rs.getBigDecimal("service_value"),
                        rs.getBoolean("is_revision"),
                        rs.getBoolean("has_urgency"),
                        (Integer) rs.getObject("origin_order_id"),
                        (Integer) rs.getObject("warranty_days"),
                        rs.getString("technician_name"));
    }

    private List<Integer> extractSortedIntArray(ResultSet rs, String column) throws SQLException {
        Array sqlArray = rs.getArray(column);
        if (sqlArray == null) {
            return List.of();
        }
        Object raw = sqlArray.getArray();
        if (raw instanceof Integer[] ints) {
            return Arrays.stream(ints).sorted().toList();
        }
        if (raw instanceof Object[] objs) {
            return Arrays.stream(objs).map(o -> ((Number) o).intValue()).sorted().toList();
        }
        return List.of();
    }

    private List<CustomerDeviceColorResponse> parseColors(String json) throws SQLException {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, COLORS_TYPE);
        } catch (Exception e) {
            throw new SQLException("Failed to deserialize colors_json", e);
        }
    }

    /**
     * Columns are {@code timestamp} (no zone): the wall-clock value is the workshop's local time,
     * so it is read as {@link LocalDateTime} and zoned explicitly, independent of the JVM default
     * zone.
     */
    private static Instant toWorkshopInstant(ResultSet rs, String column) throws SQLException {
        LocalDateTime local = rs.getObject(column, LocalDateTime.class);
        return local != null ? local.atZone(TimeConfig.WORKSHOP_ZONE).toInstant() : null;
    }
}
