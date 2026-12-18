package com.tproject.workshop.labelscan;

import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.repository.jdbc.LabelScanRepositoryJdbc.CatalogEntry;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LabelTypeTokensTest {

    private static final List<CatalogEntry> TYPES =
            List.of(
                    new CatalogEntry(1, "aspirador"),
                    new CatalogEntry(2, "secador"),
                    new CatalogEntry(3, "furadeira"),
                    new CatalogEntry(4, "umidificador"),
                    new CatalogEntry(5, "aspirador vertical"),
                    new CatalogEntry(6, "irrigador oral"));

    @ParameterizedTest
    @CsvSource({
        "aspirador de pó, 1",
        "Secador de Cabelo, 2",
        "furadeira de impacto, 3",
        "umidificador de ar, 4",
        "Aspirador Vertical Elétrico, 5",
        "Aparelho Irrigador Oral, 6"
    })
    void shouldPickMostSpecificContainedType_whenLabelTypeHasExtraTokens(
            String labelType, int expectedId) {
        assertThat(LabelTypeTokens.match(labelType, TYPES))
                .get()
                .extracting(CatalogEntry::id)
                .isEqualTo(expectedId);
    }

    @Test
    void shouldPreferExactTokenSet_overContainedTypes() {
        List<CatalogEntry> types =
                List.of(new CatalogEntry(1, "ar"), new CatalogEntry(2, "Condicionador de Ar"));

        assertThat(LabelTypeTokens.match("ar condicionador", types))
                .get()
                .extracting(CatalogEntry::id)
                .isEqualTo(2);
    }

    @Test
    void shouldBreakTiesBySmallerNameThenId() {
        List<CatalogEntry> types =
                List.of(new CatalogEntry(9, "ventilador"), new CatalogEntry(3, "mesa"));

        assertThat(LabelTypeTokens.match("ventilador de mesa", types))
                .get()
                .extracting(CatalogEntry::id)
                .isEqualTo(3);
    }

    @Test
    void shouldReturnEmpty_whenOnlyGenericOrUnknownTokens() {
        assertThat(LabelTypeTokens.match("Aparelho Eletrodoméstico", TYPES)).isEmpty();
        assertThat(LabelTypeTokens.match("Liquidificador", TYPES)).isEmpty();
        assertThat(LabelTypeTokens.match(null, TYPES)).isEmpty();
    }
}
