package com.tproject.workshop.notification.whatsapp;

/**
 * Port for sending WhatsApp text messages. The business rules only depend on this interface, so the
 * provider (WAHA today; Evolution API or Meta Cloud API later) can be replaced through
 * configuration without touching them.
 */
public interface WhatsAppNotificationProvider {

    /**
     * Sends {@code text} to a Brazilian phone number (digits, with or without the 55 country code).
     *
     * @throws WhatsAppDeliveryException when the provider does not accept the message
     */
    void send(String phoneNumber, String text);

    /** Short provider identifier used in logs. */
    String name();
}
