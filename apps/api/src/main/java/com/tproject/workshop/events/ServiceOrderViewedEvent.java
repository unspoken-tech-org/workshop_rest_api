package com.tproject.workshop.events;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

@Getter
public class ServiceOrderViewedEvent extends ApplicationEvent {
    private final int serviceOrderId;

    public ServiceOrderViewedEvent(Object source, int serviceOrderId) {
        super(source);
        this.serviceOrderId = serviceOrderId;
    }
}
