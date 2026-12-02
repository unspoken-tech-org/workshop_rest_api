package com.tproject.workshop.validation;

import com.tproject.workshop.utils.UtilsString;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Validates CPF and CNPJ (numeric and alphanumeric) check digits.
 *
 * <p>Rule (shared with the Flutter front): the document is normalized to {@code [0-9A-Z]}; 11
 * characters all digits are a CPF, 14 characters are a CNPJ whose first 12 positions accept {@code
 * [0-9A-Z]} and whose 2 check digits are numeric. A character is worth its ASCII code minus 48, so
 * {@code 0-9} map to 0-9 and {@code A-Z} map to 17-42. Documents with every character equal are
 * rejected.
 */
public class CpfCnpjValidator implements ConstraintValidator<CpfCnpj, CharSequence> {

    private static final int CPF_LENGTH = 11;
    private static final int CNPJ_LENGTH = 14;
    private static final int CNPJ_BASE_LENGTH = 12;
    private static final char ASCII_ZERO = '0';

    private static final int[] CPF_FIRST_WEIGHTS = {10, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] CPF_SECOND_WEIGHTS = {11, 10, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] CNPJ_FIRST_WEIGHTS = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] CNPJ_SECOND_WEIGHTS = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    @Override
    public boolean isValid(CharSequence value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        String document = UtilsString.normalizeDocument(value.toString());
        if (document.isEmpty()) {
            return true;
        }
        return isCpf(document) || isCnpj(document);
    }

    /** Returns {@code true} for an 11-digit CPF with valid check digits and distinct digits. */
    public static boolean isCpf(String document) {
        if (document == null) {
            return false;
        }
        String normalized = UtilsString.normalizeDocument(document);
        if (normalized.length() != CPF_LENGTH
                || !isOnlyDigits(normalized)
                || hasAllCharactersEqual(normalized)) {
            return false;
        }
        return checkDigit(normalized, CPF_FIRST_WEIGHTS) == characterValue(normalized.charAt(9))
                && checkDigit(normalized, CPF_SECOND_WEIGHTS)
                        == characterValue(normalized.charAt(10));
    }

    /**
     * Returns {@code true} for a 14-character CNPJ with valid check digits and distinct characters,
     * accepting letters in the first 12 positions (alphanumeric CNPJ).
     */
    public static boolean isCnpj(String document) {
        if (document == null) {
            return false;
        }
        String normalized = UtilsString.normalizeDocument(document);
        if (!hasValidCnpjShape(normalized) || hasAllCharactersEqual(normalized)) {
            return false;
        }
        return checkDigit(normalized, CNPJ_FIRST_WEIGHTS) == characterValue(normalized.charAt(12))
                && checkDigit(normalized, CNPJ_SECOND_WEIGHTS)
                        == characterValue(normalized.charAt(13));
    }

    private static boolean hasValidCnpjShape(String normalized) {
        if (normalized.length() != CNPJ_LENGTH) {
            return false;
        }
        for (int i = 0; i < CNPJ_BASE_LENGTH; i++) {
            if (!isUpperAlphanumeric(normalized.charAt(i))) {
                return false;
            }
        }
        return isDigit(normalized.charAt(12)) && isDigit(normalized.charAt(13));
    }

    private static int checkDigit(String document, int[] weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += characterValue(document.charAt(i)) * weights[i];
        }
        int remainder = sum % 11;
        return remainder < 2 ? 0 : 11 - remainder;
    }

    private static int characterValue(char character) {
        return character - ASCII_ZERO;
    }

    private static boolean hasAllCharactersEqual(String document) {
        return document.chars().distinct().count() == 1;
    }

    private static boolean isOnlyDigits(String document) {
        return document.chars().allMatch(Character::isDigit);
    }

    private static boolean isDigit(char character) {
        return character >= '0' && character <= '9';
    }

    private static boolean isUpperAlphanumeric(char character) {
        return isDigit(character) || (character >= 'A' && character <= 'Z');
    }
}
