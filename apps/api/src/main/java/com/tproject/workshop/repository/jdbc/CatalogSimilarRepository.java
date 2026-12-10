package com.tproject.workshop.repository.jdbc;

import com.tproject.workshop.enums.CatalogKind;
import java.util.List;

public interface CatalogSimilarRepository {

    record Candidate(int id, String name, String nameKey, long deviceCount) {}

    /**
     * Every type or brand; for models, those linked to the brand plus the one holding {@code
     * nameKey}, whatever its brand.
     */
    List<Candidate> findCandidates(CatalogKind kind, String nameKey, Integer brandId);
}
