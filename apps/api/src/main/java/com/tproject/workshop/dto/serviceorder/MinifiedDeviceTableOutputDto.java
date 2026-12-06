package com.tproject.workshop.dto.serviceorder;

import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.experimental.FieldNameConstants;

@FieldNameConstants(asEnum = true)
@Data
public class MinifiedDeviceTableOutputDto {

    private int deviceId;
    private int customerId;
    private String typeBrandModel;
    private ServiceOrderStatusEnum deviceStatus;
    private String problem;
    private boolean hasUrgency;
    private boolean revision;
    private LocalDateTime entryDate;
    private LocalDateTime departureDate;
}
