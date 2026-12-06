package com.tproject.workshop.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.tproject.workshop.enums.ContactDeliveryStatus;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import jakarta.persistence.*;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.Hibernate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Getter
@Setter
@ToString
@Entity(name = "customer_contact")
public class CustomerContact {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", updatable = false)
    private Integer id;

    @Column(name = "id_service_order", nullable = false)
    private int deviceId;

    /** Null on automated contacts of orders without a technician (see V25). */
    @Column(name = "id_technician")
    private Integer technicianId;

    @Column(name = "phone")
    private String phone;

    /** Registered phone used in the contact; null on legacy rows without an explicit link. */
    @Column(name = "phone_id")
    private Integer phoneId;

    /** True when the contact was sent by an automatic notification instead of a technician. */
    @Column(name = "automated", nullable = false)
    private boolean automated;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false)
    private ContactDeliveryStatus deliveryStatus = ContactDeliveryStatus.MANUAL;

    @Column(name = "type", nullable = false)
    private String type;

    @Column(name = "has_made_contact")
    private boolean hasMadeContact;

    @Column(name = "last_contact", nullable = false)
    private Timestamp lastContact;

    @Column(name = "conversation")
    private String conversation;

    @JsonIgnore
    @Enumerated(EnumType.STRING)
    @Column(name = "device_status")
    private ServiceOrderStatusEnum deviceStatus;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) return false;
        CustomerContact that = (CustomerContact) o;
        return getId() != null && getId().equals(that.getId());
    }

    @Override
    public int hashCode() {
        return Hibernate.getClass(this).hashCode();
    }
}
