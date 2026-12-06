package com.tproject.workshop.dto.customer;

import com.tproject.workshop.dto.cellphone.CellPhoneOutputDeviceDto;
import com.tproject.workshop.dto.serviceorder.MinifiedDeviceTableOutputDto;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldNameConstants;

@Data
@Builder
@AllArgsConstructor
@FieldNameConstants(asEnum = true)
@NoArgsConstructor
public class CustomerOutputDto {

    private Integer customerId;
    private String name;
    private String cpf;
    private String gender;
    private String email;
    private String notes;
    private LocalDateTime createdAt;
    private List<CellPhoneOutputDeviceDto> phones;
    private List<MinifiedDeviceTableOutputDto> customerDevices;
}
