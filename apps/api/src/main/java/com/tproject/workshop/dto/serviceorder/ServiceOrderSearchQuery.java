package com.tproject.workshop.dto.serviceorder;

import com.tproject.workshop.utils.UtilsString;
import com.tproject.workshop.validation.CpfCnpjValidator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the {@code q} of the service order list looks for (decision 10, rule of 01/12). The whole
 * term is classified once, in this order, and only one kind of lookup runs:
 *
 * <ol>
 *   <li>{@code AP-12} / {@code ap 12}: the physical device;
 *   <li>{@code OS-1} / {@code os 1} / {@code #1}, or 1 to 7 digits: the order;
 *   <li>8 or 9 digits, ignoring spaces, dots, dashes, slashes and parentheses: a phone ending with
 *       them (a number typed without the area code);
 *   <li>10 or 11 digits: a phone equal to them or, with 11, the CPF;
 *   <li>a valid CNPJ, numeric or alphanumeric: the CNPJ;
 *   <li>anything else: free text, each word fuzzy over customer name, type and brand.
 * </ol>
 *
 * Model, label and serial number are not searchable, and fragments of a phone or document never
 * match.
 */
public record ServiceOrderSearchQuery(
        Integer orderId,
        Integer customerDeviceId,
        String phoneSuffix,
        String phoneFull,
        String document,
        String text) {

    public static final ServiceOrderSearchQuery NONE =
            new ServiceOrderSearchQuery(null, null, null, null, null, null);

    private static final Pattern DEVICE_CODE = Pattern.compile("(?i)^AP[-\\s]?(\\d{1,9})$");
    private static final Pattern ORDER_CODE = Pattern.compile("(?i)^(?:OS[-\\s]?|#)(\\d{1,9})$");
    private static final Pattern ORDER_NUMBER = Pattern.compile("^\\d{1,7}$");
    private static final Pattern SEPARATORS = Pattern.compile("[\\s().\\-/]");
    private static final Pattern DOCUMENT_CHARACTERS = Pattern.compile("^[0-9A-Za-z\\s.\\-/]+$");

    /** Classifies a trimmed {@code q}; {@code null} or blank means no lookup. */
    public static ServiceOrderSearchQuery parse(String q) {
        if (q == null || q.isBlank()) {
            return NONE;
        }
        String term = q.trim();
        Matcher device = DEVICE_CODE.matcher(term);
        if (device.matches()) {
            return new ServiceOrderSearchQuery(
                    null, Integer.valueOf(device.group(1)), null, null, null, null);
        }
        Matcher order = ORDER_CODE.matcher(term);
        if (order.matches()) {
            return byOrder(order.group(1));
        }
        if (ORDER_NUMBER.matcher(term).matches()) {
            return byOrder(term);
        }
        String digits = SEPARATORS.matcher(term).replaceAll("");
        if (digits.chars().allMatch(Character::isDigit)) {
            if (digits.length() == 8 || digits.length() == 9) {
                return new ServiceOrderSearchQuery(null, null, digits, null, null, null);
            }
            if (digits.length() == 10) {
                return new ServiceOrderSearchQuery(null, null, null, digits, null, null);
            }
            if (digits.length() == 11) {
                return new ServiceOrderSearchQuery(null, null, null, digits, digits, null);
            }
        }
        if (DOCUMENT_CHARACTERS.matcher(term).matches() && CpfCnpjValidator.isCnpj(term)) {
            return new ServiceOrderSearchQuery(
                    null, null, null, null, UtilsString.normalizeDocument(term), null);
        }
        return new ServiceOrderSearchQuery(null, null, null, null, null, term);
    }

    private static ServiceOrderSearchQuery byOrder(String number) {
        return new ServiceOrderSearchQuery(Integer.valueOf(number), null, null, null, null, null);
    }
}
