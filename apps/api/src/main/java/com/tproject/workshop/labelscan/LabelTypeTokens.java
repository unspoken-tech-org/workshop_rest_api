package com.tproject.workshop.labelscan;

import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc.CatalogEntry;
import com.tproject.workshop.utils.CatalogName;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Third step of the type matching (contract §2.1): deterministic token normalization of {@code
 * labelType}. Exact token-set equality first; otherwise the most specific type (most tokens; ties:
 * smaller name, then lower id) whose tokens are all contained in the label tokens.
 */
public final class LabelTypeTokens {

    static final Set<String> IGNORED =
            Set.of(
                    "de",
                    "da",
                    "do",
                    "das",
                    "dos",
                    "a",
                    "o",
                    "e",
                    "para",
                    "com",
                    "em",
                    "eletrico",
                    "eletrica",
                    "automatico",
                    "automatica",
                    "eletrodomestico",
                    "aparelho",
                    "equipamento",
                    "produto",
                    "kit",
                    "maquina");

    private LabelTypeTokens() {}

    static Set<String> tokens(String raw) {
        if (raw == null) {
            return Set.of();
        }
        Set<String> tokens = new TreeSet<>(CatalogName.sortedWords(raw));
        tokens.removeAll(IGNORED);
        return tokens;
    }

    public static Optional<CatalogEntry> match(String labelType, List<CatalogEntry> types) {
        Set<String> label = tokens(labelType);
        if (label.isEmpty()) {
            return Optional.empty();
        }
        Comparator<CatalogEntry> byName =
                Comparator.comparing(CatalogEntry::name).thenComparingInt(CatalogEntry::id);
        Optional<CatalogEntry> exact =
                types.stream().filter(t -> tokens(t.name()).equals(label)).min(byName);
        if (exact.isPresent()) {
            return exact;
        }
        return types.stream()
                .filter(t -> {
                    Set<String> typeTokens = tokens(t.name());
                    return !typeTokens.isEmpty() && label.containsAll(typeTokens);
                })
                .min(
                        Comparator.comparingInt((CatalogEntry t) -> -tokens(t.name()).size())
                                .thenComparing(byName));
    }
}
