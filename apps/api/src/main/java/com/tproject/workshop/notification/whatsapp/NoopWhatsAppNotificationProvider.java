package com.tproject.workshop.notification.whatsapp;

/** Used when automatic WhatsApp is disabled: nothing is sent and the attempt is reported failed. */
public class NoopWhatsAppNotificationProvider implements WhatsAppNotificationProvider {

    @Override
    public void send(String phoneNumber, String text) {
        throw new WhatsAppDeliveryException("Envio automático de WhatsApp desabilitado");
    }

    @Override
    public String name() {
        return "noop";
    }
}
