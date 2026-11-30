package com.tproject.workshop.utils;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

public class UtilsString {

    private static final Pattern NON_DOCUMENT_CHARACTER = Pattern.compile("[^0-9A-Z]");

    public static String capitalizeEachWord(String str) {
        return Arrays.stream(str.split(" "))
                .map(StringUtils::capitalize)
                .reduce((a, b) -> a + " " + b)
                .orElse("");
    }

    public static String normalizeString(String value) {
        if (value == null) {
            return null;
        }
        return value.toLowerCase()
                .replaceAll("[áàâã]", "a")
                .replaceAll("[éèê]", "e")
                .replaceAll("[íìî]", "i")
                .replaceAll("[óòôõ]", "o")
                .replaceAll("[úùû]", "u")
                .replaceAll("[ç]", "c");
    }

    public static String onlyDigits(String value) {
        if (value == null) {
            return null;
        }

        return value.replaceAll("\\D", "");
    }

    /**
     * Normalizes a CPF/CNPJ to the format stored by the API: uppercase and only {@code [0-9A-Z]}.
     * Example: {@code 12.abc.345/01de-35} becomes {@code 12ABC34501DE35}.
     */
    public static String normalizeDocument(String value) {
        if (value == null) {
            return null;
        }

        return NON_DOCUMENT_CHARACTER.matcher(value.toUpperCase(Locale.ROOT)).replaceAll("");
    }

    /**
     * Formats a CPF ({@code 000.000.000-00}) or a CNPJ ({@code XX.XXX.XXX/XXXX-00}). Values that do
     * not match either shape are returned exactly as received.
     */
    public static String formatDocument(String document) {
        if (document == null) {
            return null;
        }
        String normalized = normalizeDocument(document);
        if (normalized.length() == 11 && onlyDigits(normalized).length() == 11) {
            return String.format(
                    "%s.%s.%s-%s",
                    normalized.substring(0, 3),
                    normalized.substring(3, 6),
                    normalized.substring(6, 9),
                    normalized.substring(9, 11));
        }
        if (isCnpjShape(normalized)) {
            return String.format(
                    "%s.%s.%s/%s-%s",
                    normalized.substring(0, 2),
                    normalized.substring(2, 5),
                    normalized.substring(5, 8),
                    normalized.substring(8, 12),
                    normalized.substring(12, 14));
        }
        return document;
    }

    private static boolean isCnpjShape(String normalized) {
        if (normalized.length() != 14) {
            return false;
        }
        for (int i = 0; i < 12; i++) {
            char character = normalized.charAt(i);
            boolean upperAlphanumeric =
                    (character >= '0' && character <= '9')
                            || (character >= 'A' && character <= 'Z');
            if (!upperAlphanumeric) {
                return false;
            }
        }
        return normalized
                .substring(12)
                .chars()
                .allMatch(character -> character >= '0' && character <= '9');
    }

    /** Returns {@code ""} when the value is {@code null}, keeping JSON contracts free of nulls. */
    public static String emptyIfNull(String value) {
        return value == null ? "" : value;
    }

    /**
     * Formats a phone number to the Brazilian standard. Example output: - Mobile: (11) 91234-5678 -
     * Landline: (11) 1234-5678 Accepts only digits, ignores other characters.
     *
     * @param phoneNumber String containing the phone number (with or without mask)
     * @return Formatted string or the original value if formatting is not possible
     */
    public static String formatPhoneNumberBR(String phoneNumber) {
        if (phoneNumber == null) return null;
        String digits = onlyDigits(phoneNumber);
        if (digits.length() == 11) {
            // Mobile: (XX) 9XXXX-XXXX
            return String.format(
                    "(%s) %s-%s",
                    digits.substring(0, 2), digits.substring(2, 7), digits.substring(7, 11));
        } else if (digits.length() == 10) {
            // Landline: (XX) XXXX-XXXX
            return String.format(
                    "(%s) %s-%s",
                    digits.substring(0, 2), digits.substring(2, 6), digits.substring(6, 10));
        } else {
            // Não é possível formatar, retorna original
            return phoneNumber;
        }
    }
}
