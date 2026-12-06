package com.tproject.workshop.repository.jdbc.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tproject.workshop.dto.serviceorder.ServiceOrderStatisticsResponse;
import com.tproject.workshop.exception.WorkshopException;
import com.tproject.workshop.repository.jdbc.ServiceOrderStatisticsRepository;
import com.tproject.workshop.utils.UtilsSql;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ServiceOrderStatisticsRepositoryImpl implements ServiceOrderStatisticsRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public ServiceOrderStatisticsResponse getStatistics() {
        try {
            String jsonResult =
                    jdbcTemplate.queryForObject(
                            UtilsSql.getQuery("serviceorder/statistics"), Map.of(), String.class);

            return objectMapper.readValue(
                    jsonResult, new TypeReference<ServiceOrderStatisticsResponse>() {});
        } catch (EmptyResultDataAccessException e) {
            return null;
        } catch (Exception e) {
            throw new WorkshopException("Falha ao processar o resultado JSON do banco de dados", e);
        }
    }
}
