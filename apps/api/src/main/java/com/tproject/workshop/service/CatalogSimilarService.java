package com.tproject.workshop.service;

import com.tproject.workshop.dto.catalog.CatalogMatchResponse;
import com.tproject.workshop.dto.catalog.CatalogSimilarRequest;
import com.tproject.workshop.dto.catalog.CatalogSimilarResponse;
import com.tproject.workshop.enums.CatalogKind;
import com.tproject.workshop.repository.jdbc.CatalogSimilarRepository;
import com.tproject.workshop.repository.jdbc.CatalogSimilarRepository.Candidate;
import com.tproject.workshop.utils.CatalogSimilarity;
import com.tproject.workshop.utils.CatalogSimilarity.KeyedName;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CatalogSimilarService {

    private static final int MAX_SIMILAR = 3;

    private static final Comparator<Match> MOST_SIMILAR_FIRST =
            Comparator.comparingInt(Match::distance)
                    .thenComparing(
                            match -> match.candidate().deviceCount(), Comparator.reverseOrder())
                    .thenComparing(match -> match.candidate().id());

    private final CatalogSimilarRepository catalogSimilarRepository;

    private record Match(Candidate candidate, int distance) {}

    public CatalogSimilarResponse findSimilar(CatalogSimilarRequest request) {
        KeyedName wanted = KeyedName.of(request.name());
        if (wanted.key().isEmpty()) {
            return new CatalogSimilarResponse(null, List.of());
        }

        List<Candidate> candidates =
                catalogSimilarRepository.findCandidates(
                        request.kind(), wanted.key(), request.brandId());

        Optional<Candidate> existing =
                candidates.stream()
                        .filter(candidate -> wanted.key().equals(candidate.nameKey()))
                        .findFirst();
        if (existing.isPresent()) {
            return new CatalogSimilarResponse(toResponse(existing.get()), List.of());
        }

        boolean digitsMustMatch = request.kind() == CatalogKind.MODEL;
        List<CatalogMatchResponse> similar =
                candidates.stream()
                        .flatMap(candidate -> match(wanted, candidate, digitsMustMatch))
                        .sorted(MOST_SIMILAR_FIRST)
                        .limit(MAX_SIMILAR)
                        .map(match -> toResponse(match.candidate()))
                        .toList();
        return new CatalogSimilarResponse(null, similar);
    }

    private static Stream<Match> match(
            KeyedName wanted, Candidate candidate, boolean digitsMustMatch) {
        KeyedName name = new KeyedName(candidate.name(), candidate.nameKey());
        if (digitsMustMatch && !CatalogSimilarity.hasSameDigits(wanted, name)) {
            return Stream.empty();
        }
        return CatalogSimilarity.distance(wanted, name).stream()
                .mapToObj(distance -> new Match(candidate, distance));
    }

    private static CatalogMatchResponse toResponse(Candidate candidate) {
        return new CatalogMatchResponse(candidate.id(), candidate.name(), candidate.deviceCount());
    }
}
