package com.tproject.workshop.notification.whatsapp;

/** Converts Brazilian phone numbers to the WhatsApp chat id format ({@code 55<digits>@c.us}). */
public final class WhatsAppPhoneNormalizer {

    private static final String COUNTRY_CODE = "55";
    private static final String CHAT_SUFFIX = "@c.us";

    private WhatsAppPhoneNormalizer() {}

    /**
     * Accepts national numbers (DDD + 8/9 digits) and numbers already prefixed with 55, ignoring
     * formatting characters and a leading trunk zero.
     *
     * @throws WhatsAppDeliveryException when the number cannot be a Brazilian phone
     */
    public static String toChatId(String phoneNumber) {
        return toCanonicalDigits(phoneNumber) + CHAT_SUFFIX;
    }

    /**
     * Canonical digits including the 55 country code ({@code 5511987654321}), used to compare
     * destinations regardless of formatting.
     *
     * @throws WhatsAppDeliveryException when the number cannot be a Brazilian phone
     */
    public static String toCanonicalDigits(String phoneNumber) {
        String digits = phoneNumber == null ? "" : phoneNumber.replaceAll("\\D", "");
        digits = digits.replaceFirst("^0+", "");
        if (digits.length() == 10 || digits.length() == 11) {
            return COUNTRY_CODE + digits;
        }
        if ((digits.length() == 12 || digits.length() == 13) && digits.startsWith(COUNTRY_CODE)) {
            return digits;
        }
        throw new WhatsAppDeliveryException("Telefone inválido para envio por WhatsApp");
    }
}
