package com.tproject.workshop.notification.whatsapp;

import java.io.Serial;

/**
 * The provider did not deliver the message. Never reaches a controller: the dispatcher records the
 * failure on the customer contact instead.
 */
public class WhatsAppDeliveryException extends RuntimeException {

    @Serial private static final long serialVersionUID = 1L;

    public WhatsAppDeliveryException(String message) {
        super(message);
    }

    public WhatsAppDeliveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
