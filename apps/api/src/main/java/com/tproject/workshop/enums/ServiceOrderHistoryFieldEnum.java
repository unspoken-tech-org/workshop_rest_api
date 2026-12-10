package com.tproject.workshop.enums;

import lombok.Getter;

@Getter
public enum ServiceOrderHistoryFieldEnum {
    URGENCY("urgency"),
    REVISION("revision"),
    STATUS("device_status"),
    DEPARTURE_DATE("departure_date"),
    CUSTOMER_DEVICE("customer_device"),
    WARRANTY_DAYS("warranty_days"),
    WARRANTY_NOTE("warranty_note"),
    BUDGET_FEE("budget_fee"),
    SERVICE_VALUE("service_value"),
    ORIGIN_ORDER("origin_order"),
    /** A photo was removed: {@code old_value} = photo category, {@code new_value} = photo UUID. */
    PHOTO_DELETED("photo_deleted");

    private final String field;

    ServiceOrderHistoryFieldEnum(String field) {
        this.field = field;
    }
}
