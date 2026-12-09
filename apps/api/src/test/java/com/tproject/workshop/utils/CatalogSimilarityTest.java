package com.tproject.workshop.utils;

import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.utils.CatalogSimilarity.KeyedName;
import java.util.OptionalInt;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CatalogSimilarityTest {

    @ParameterizedTest(name = "\"{0}\" ~ \"{1}\" = {2}")
    @CsvSource({
        // shorter key with 4 to 6 characters: one edit
        "abcd,abcx,1",
        "abcd,abcde,1",
        "abcdef,abcdex,1",
        "abcdef,abcdefg,1",
        // 7 or more: two edits
        "abcdefg,abcdexy,2",
        "abcdefg,abcdefghi,2",
        "eletroluxx,electrolux,2",
        // swapping two adjacent characters is a single edit
        "abcd,abdc,1",
        "abcdefg,bacdegf,2",
        // same words in another order, at any length
        "a b,b a,0",
        "Lava e Seca,seca-e-lava,0",
        "Forno Elétrico,eletrico forno,0",
        "café x,x cafe,0"
    })
    void shouldReturnDistance_whenNamesAreSimilar(String a, String b, int expected) {
        assertThat(distance(a, b)).hasValue(expected);
        assertThat(distance(b, a)).hasValue(expected);
    }

    @ParameterizedTest(name = "\"{0}\" !~ \"{1}\"")
    @CsvSource({
        "abc,abx",
        "abc,abcd",
        "abcd,abxy",
        "abcd,abcdef",
        "abcdef,abcdxy",
        "abcdef,abcdefgh",
        "abcdefg,abcdxyz",
        "abcdefg,abcdefghij",
        // same letters, different words
        "ab cd,ac bd e",
        "---,abcd",
        "---,***"
    })
    void shouldReturnEmpty_whenNamesAreNotSimilar(String a, String b) {
        assertThat(distance(a, b)).isEmpty();
        assertThat(distance(b, a)).isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\" / \"{1}\" -> {2}")
    @CsvSource({
        "mega turbo 40,mega turbo 30,false",
        "turbo 1 2,turbo 2 1,false",
        "turbo 40,turbo,false",
        "mega turbo 40,mega-trubo 4 0,true",
        "turbo,trubo,true"
    })
    void shouldCompareDigitsInOrder(String a, String b, boolean expected) {
        assertThat(CatalogSimilarity.hasSameDigits(KeyedName.of(a), KeyedName.of(b)))
                .isEqualTo(expected);
    }

    private static OptionalInt distance(String a, String b) {
        return CatalogSimilarity.distance(KeyedName.of(a), KeyedName.of(b));
    }
}
