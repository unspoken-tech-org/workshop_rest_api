package com.tproject.workshop.repository.jdbc.impl;

import com.tproject.workshop.enums.CatalogKind;
import com.tproject.workshop.repository.jdbc.CatalogSimilarRepository;
import com.tproject.workshop.utils.UtilsSql;
import java.sql.Types;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CatalogSimilarRepositoryImpl implements CatalogSimilarRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Override
    public List<Candidate> findCandidates(CatalogKind kind, String nameKey, Integer brandId) {
        String query =
                switch (kind) {
                    case TYPE -> "catalog/similarTypes";
                    case BRAND -> "catalog/similarBrands";
                    case MODEL -> "catalog/similarModels";
                };
        return jdbcTemplate.query(
                UtilsSql.getQuery(query),
                new MapSqlParameterSource()
                        .addValue("NAME_KEY", nameKey, Types.VARCHAR)
                        .addValue("BRAND_ID", brandId, Types.INTEGER),
                (rs, rowNum) ->
                        new Candidate(
                                rs.getInt("id"),
                                rs.getString("name"),
                                rs.getString("name_key"),
                                rs.getLong("device_count")));
    }
}
