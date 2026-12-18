package com.tproject.workshop.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.dto.contact.CustomerContactInputDto;
import com.tproject.workshop.dto.serviceorder.ServiceOrderCreateRequest;
import com.tproject.workshop.enums.ServiceOrderStatusEnum;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Bean Validation rules carried by the request records, without Spring. */
class DtoValidationTest {

    private Validator validator;

    @BeforeEach
    void setUp() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @Test
    void shouldRejectBlankOrNullContactType() {
        CustomerContactInputDto dto =
                new CustomerContactInputDto(
                        1,
                        "   ",
                        2,
                        null,
                        "Mensagem",
                        true,
                        ServiceOrderStatusEnum.EM_ANDAMENTO,
                        "2026-05-01T10:00:00",
                        null);

        Set<ConstraintViolation<CustomerContactInputDto>> violations = validator.validate(dto);

        assertThat(violations)
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactly("contactType");
    }

    @Test
    void shouldRejectBlankColorsInsideList() {
        ServiceOrderCreateRequest.NewDevice device =
                new ServiceOrderCreateRequest.NewDevice(
                        1,
                        new com.tproject.workshop.dto.serviceorder.TypeBrandModelInputDtoRecord(
                                "Celular", "Samsung", "A54"),
                        List.of("azul", "   "),
                        null,
                        null,
                        null,
                        null);

        Set<ConstraintViolation<ServiceOrderCreateRequest.NewDevice>> violations =
                validator.validate(device);

        assertThat(violations).isNotEmpty();
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().startsWith("colors"));
    }
}
