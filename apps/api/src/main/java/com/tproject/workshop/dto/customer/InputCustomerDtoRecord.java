package com.tproject.workshop.dto.customer;

import com.tproject.workshop.dto.cellphone.InputPhoneDto;
import com.tproject.workshop.validation.CpfCnpj;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public record InputCustomerDtoRecord(
        @Schema(description = "Full customer name", example = "John Doe") @NotBlank String name,
        @Schema(
                        description =
                                "CPF or CNPJ used as a unique identifier. Accepts 11 digits (CPF) or 14"
                                        + " characters (numeric or alphanumeric CNPJ), with or without"
                                        + " mask.",
                        example = "52998224725")
                @NotBlank
                @CpfCnpj(message = "Número de CPF ou CNPJ inválido")
                String cpf,
        @Schema(
                        description =
                                "Self-declared gender label. Required for CPF and ignored for CNPJ,"
                                        + " which is stored as NULL.",
                        example = "male")
                String gender,
        @Schema(description = "Primary email for notifications", example = "john.doe@example.com")
                String email,
        @Schema(
                        description =
                                "Customer phone numbers including flags for the primary contact",
                        example =
                                "[{\"id\":1,\"name\":\"Mobile\",\"number\":\"11999991111\",\"isPrimary\":true}]")
                @NotEmpty
                @Size(
                        min = 1,
                        max = 4,
                        message = "Não é possível ter menos de 1 ou mais de 4 telefones")
                @Valid
                List<InputPhoneDto> phones,
        @Schema(
                        description =
                                "Permanent customer notes shared by every device and service order",
                        example = "Prefere contato por WhatsApp; só retira à tarde",
                        maxLength = 500)
                @Size(max = 500, message = "A observação deve ter no máximo 500 caracteres")
                String notes) {}
