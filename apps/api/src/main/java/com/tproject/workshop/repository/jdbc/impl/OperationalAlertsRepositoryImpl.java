package com.tproject.workshop.repository.jdbc.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tproject.workshop.dto.serviceorder.OperationalAlertsResponse;
import com.tproject.workshop.exception.WorkshopException;
import com.tproject.workshop.repository.jdbc.OperationalAlertsRepository;
import com.tproject.workshop.utils.UtilsSql;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class OperationalAlertsRepositoryImpl implements OperationalAlertsRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public OperationalAlertsResponse getOperationalAlerts(
            int readyDays, int noContactDays, int discardNoticeDays) {
        try {
            String jsonResult =
                    jdbcTemplate.queryForObject(
                            UtilsSql.getQuery("serviceorder/operationalAlerts"),
                            Map.of(
                                    "READY_DAYS", readyDays,
                                    "NO_CONTACT_DAYS", noContactDays,
                                    "DISCARD_NOTICE_DAYS", discardNoticeDays),
                            String.class);

            return objectMapper.readValue(
                    jsonResult, new TypeReference<OperationalAlertsResponse>() {});
        } catch (EmptyResultDataAccessException e) {
            return null;
        } catch (Exception e) {
            throw new WorkshopException("Falha ao processar o resultado JSON do banco de dados", e);
        }
    }
}
