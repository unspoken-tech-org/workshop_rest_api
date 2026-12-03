package com.tproject.workshop.integration.support;

import com.tproject.workshop.notification.whatsapp.WhatsAppDeliveryException;
import com.tproject.workshop.notification.whatsapp.WhatsAppNotificationProvider;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stub provider shared by every integration test (registered by {@link WhatsAppTestConfig}): keeps
 * the messages it "sent" and fails for the numbers registered with {@link #failFor(String)}. Tests
 * use unique phone numbers, so they never see each other's messages.
 */
public class RecordingWhatsAppNotificationProvider implements WhatsAppNotificationProvider {

    public record SentMessage(String phoneNumber, String text) {}

    private final List<SentMessage> sent = new CopyOnWriteArrayList<>();
    private final Set<String> failing = ConcurrentHashMap.newKeySet();

    @Override
    public void send(String phoneNumber, String text) {
        if (failing.contains(phoneNumber)) {
            throw new WhatsAppDeliveryException("stub failure for " + phoneNumber);
        }
        sent.add(new SentMessage(phoneNumber, text));
    }

    @Override
    public String name() {
        return "recording-stub";
    }

    public void failFor(String phoneNumber) {
        failing.add(phoneNumber);
    }

    public List<SentMessage> sentTo(String phoneNumber) {
        return sent.stream().filter(message -> message.phoneNumber().equals(phoneNumber)).toList();
    }
}
