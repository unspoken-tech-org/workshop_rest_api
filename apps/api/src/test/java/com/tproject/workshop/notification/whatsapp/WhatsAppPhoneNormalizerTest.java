package com.tproject.workshop.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class WhatsAppPhoneNormalizerTest {

    @ParameterizedTest
    @CsvSource({
        "11987654321, 5511987654321@c.us",
        "(11) 98765-4321, 5511987654321@c.us",
        "1133334444, 551133334444@c.us",
        "011987654321, 5511987654321@c.us",
        "5511987654321, 5511987654321@c.us",
        "+55 11 98765-4321, 5511987654321@c.us"
    })
    void shouldConvertBrazilianNumberToChatId_whenNumberIsValid(String number, String chatId) {
        assertThat(WhatsAppPhoneNormalizer.toChatId(number)).isEqualTo(chatId);
    }

    @ParameterizedTest
    @CsvSource({
        "11987654321, 5511987654321",
        "(11) 98765-4321, 5511987654321",
        "5511987654321, 5511987654321",
        "+55 11 98765-4321, 5511987654321"
    })
    void shouldReturnCanonicalDigits_whenNumberIsValid(String number, String canonicalDigits) {
        assertThat(WhatsAppPhoneNormalizer.toCanonicalDigits(number)).isEqualTo(canonicalDigits);
    }

    @ParameterizedTest
    @CsvSource({
        "44999019787, 554499019787",
        "4499019787, 554499019787",
        "554499019787, 554499019787",
        "1133334444, 551133334444"
    })
    void shouldIgnoreMobileNinthDigit_whenBuildingComparisonKey(String number, String key) {
        assertThat(WhatsAppPhoneNormalizer.toComparisonKey(number)).isEqualTo(key);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"123", "98765432", "4411987654321", "119876543210000"})
    void shouldRejectNumber_whenItCannotBeBrazilian(String number) {
        assertThatThrownBy(() -> WhatsAppPhoneNormalizer.toChatId(number))
                .isInstanceOf(WhatsAppDeliveryException.class);
    }
}
