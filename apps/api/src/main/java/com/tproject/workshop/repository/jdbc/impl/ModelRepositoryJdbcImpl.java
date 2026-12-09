package com.tproject.workshop.repository.jdbc.impl;

import com.tproject.workshop.dto.model.ModelSearchParam;
import com.tproject.workshop.dto.model.ModelSearchResponse;
import com.tproject.workshop.repository.jdbc.ModelRepositoryJdbc;
import com.tproject.workshop.utils.UtilsSql;
import java.sql.Types;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ModelRepositoryJdbcImpl implements ModelRepositoryJdbc {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Override
    public Page<ModelSearchResponse> searchModels(ModelSearchParam params) {
        MapSqlParameterSource sqlParams =
                new MapSqlParameterSource()
                        .addValue("TYPE_ID", params.typeId(), Types.INTEGER)
                        .addValue("BRAND_ID", params.brandId(), Types.INTEGER)
                        .addValue("QUERY", params.query(), Types.VARCHAR)
                        .addValue("INCLUDE_OTHER_TYPES", params.includeOtherTypes(), Types.BOOLEAN)
                        .addValue("PAGE_SIZE", params.size(), Types.INTEGER)
                        .addValue("OFFSET", (long) params.page() * params.size(), Types.BIGINT);

        List<ModelSearchResponse> models =
                jdbcTemplate.query(
                        UtilsSql.getQuery("model/searchModels"),
                        sqlParams,
                        getModelSearchResponseMapper());

        Long total =
                jdbcTemplate.queryForObject(
                        UtilsSql.getQuery("model/searchModels.count"), sqlParams, Long.class);

        return new PageImpl<>(
                models, PageRequest.of(params.page(), params.size()), total != null ? total : 0);
    }

    private RowMapper<ModelSearchResponse> getModelSearchResponseMapper() {
        return (rs, rowNum) ->
                new ModelSearchResponse(
                        rs.getInt("id_model"),
                        rs.getString("model"),
                        rs.getBoolean("in_selected_type"),
                        List.of((String[]) rs.getArray("type_names").getArray()));
    }
}
