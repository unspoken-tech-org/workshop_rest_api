package com.tproject.workshop.notification.whatsapp;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;

/**
 * Optional safety guard for local/dev environments. It decorates the configured provider so a
 * developer machine connected to a real WhatsApp session cannot message a customer by accident.
 *
 * <p>Rules, both off by default: {@code dev-redirect-to} redirects every message to that test
 * number and wins over the allowlist; otherwise a non-empty {@code dev-allowlist} only delivers to
 * its numbers, compared with or without the mobile 9th digit. The redirect target goes through the
 * provider, which resolves its WhatsApp chat id. A blocked send fails with {@link
 * WhatsAppDeliveryException} and never reaches the provider.
 *
 * <p>Logs never include the original destination: the phone number is PII and this logger is
 * shipped to the log backend.
 */
@Slf4j
public class DevGuardWhatsAppNotificationProvider implements WhatsAppNotificationProvider {

    private static final String PROPERTIES_PREFIX = "workshop.notifications.whatsapp.";

    private final WhatsAppNotificationProvider delegate;
    private final String redirectTo;
    private final Set<String> allowlist;

    public DevGuardWhatsAppNotificationProvider(
            WhatsAppNotificationProvider delegate,
            String devRedirectTo,
            List<String> devAllowlist) {
        this.delegate = delegate;
        this.redirectTo = normalizeRedirect(devRedirectTo);
        this.allowlist = redirectTo == null ? normalizeAllowlist(devAllowlist) : Set.of();
        if (redirectTo != null) {
            log.warn(
                    "WhatsApp dev redirect is active: every message goes to the configured test number");
        } else if (!allowlist.isEmpty()) {
            log.warn(
                    "WhatsApp dev allowlist is active: only {} allowlisted number(s) can receive messages",
                    allowlist.size());
        }
    }

    @Override
    public void send(String phoneNumber, String text) {
        if (redirectTo != null) {
            log.warn(
                    "WhatsApp dev redirect is active: sending to the configured test number (original destination omitted)");
            delegate.send(redirectTo, text);
            return;
        }
        if (allowlist.isEmpty()
                || allowlist.contains(WhatsAppPhoneNormalizer.toComparisonKey(phoneNumber))) {
            delegate.send(phoneNumber, text);
            return;
        }
        log.warn(
                "WhatsApp dev allowlist is active: delivery blocked because the destination is not allowlisted (destination omitted)");
        throw new WhatsAppDeliveryException(
                "Envio bloqueado pela allowlist de desenvolvimento do WhatsApp");
    }

    @Override
    public String name() {
        return delegate.name();
    }

    private static String normalizeRedirect(String phoneNumber) {
        return Optional.ofNullable(phoneNumber)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> normalizeConfigNumber("dev-redirect-to", value))
                .orElse(null);
    }

    private static Set<String> normalizeAllowlist(List<String> phoneNumbers) {
        return Optional.ofNullable(phoneNumbers).stream()
                .flatMap(List::stream)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> normalizeConfigNumber("dev-allowlist", value))
                .map(WhatsAppPhoneNormalizer::toComparisonKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Invalid configuration fails fast instead of silently leaving the guard disabled. */
    private static String normalizeConfigNumber(String property, String phoneNumber) {
        try {
            return WhatsAppPhoneNormalizer.toCanonicalDigits(phoneNumber);
        } catch (WhatsAppDeliveryException e) {
            throw new IllegalStateException(
                    PROPERTIES_PREFIX + property + " has an invalid phone number", e);
        }
    }
}
