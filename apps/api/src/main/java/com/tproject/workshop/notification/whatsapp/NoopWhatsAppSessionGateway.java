package com.tproject.workshop.notification.whatsapp;

import java.util.Optional;

/** Used when automatic WhatsApp is disabled: there is no session to manage. */
public class NoopWhatsAppSessionGateway implements WhatsAppSessionGateway {

    @Override
    public SessionSnapshot snapshot() {
        return SessionSnapshot.stopped();
    }

    @Override
    public SessionSnapshot start() {
        return SessionSnapshot.stopped();
    }

    @Override
    public Optional<QrCode> qrCode() {
        return Optional.empty();
    }

    @Override
    public SessionSnapshot logout() {
        return SessionSnapshot.stopped();
    }
}
