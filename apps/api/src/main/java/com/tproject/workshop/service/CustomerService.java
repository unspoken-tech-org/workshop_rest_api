package com.tproject.workshop.service;

import com.tproject.workshop.dto.cellphone.CellPhoneOutputDeviceDto;
import com.tproject.workshop.dto.cellphone.InputPhoneDto;
import com.tproject.workshop.dto.customer.CustomerFilterDto;
import com.tproject.workshop.dto.customer.CustomerListOutputDto;
import com.tproject.workshop.dto.customer.CustomerOutputDto;
import com.tproject.workshop.dto.customer.InputCustomerDtoRecord;
import com.tproject.workshop.dto.serviceorder.MinifiedDeviceTableOutputDto;
import com.tproject.workshop.events.observability.ObservabilityEventCatalog;
import com.tproject.workshop.events.observability.ObservabilityEventRecorder;
import com.tproject.workshop.exception.BadRequestException;
import com.tproject.workshop.exception.EntityAlreadyExistsException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.exception.WorkshopException;
import com.tproject.workshop.model.BrandsModelsTypes;
import com.tproject.workshop.model.Customer;
import com.tproject.workshop.model.CustomerPhone;
import com.tproject.workshop.model.Phone;
import com.tproject.workshop.model.ServiceOrder;
import com.tproject.workshop.repository.CustomerPhoneRepository;
import com.tproject.workshop.repository.CustomerRepository;
import com.tproject.workshop.repository.PhoneRepository;
import com.tproject.workshop.repository.ServiceOrderRepository;
import com.tproject.workshop.utils.UtilsString;
import com.tproject.workshop.validation.CpfCnpjValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerService {
    private static final String DOCUMENT_ALREADY_IN_USE = "O CPF/CNPJ informado já está em uso";
    private static final String INVALID_DOCUMENT = "Número de CPF ou CNPJ inválido";
    private static final String GENDER_REQUIRED_FOR_CPF =
            "O sexo é obrigatório para clientes com CPF";

    private final CustomerRepository customerRepository;
    private final PhoneRepository phoneRepository;
    private final CustomerPhoneRepository customerPhoneRepository;
    private final ServiceOrderRepository serviceOrderRepository;
    private final ObservabilityEventRecorder eventRecorder;

    public CustomerOutputDto findById(int id) {
        return customerRepository
                .findCustomerById(id)
                .orElseThrow(() -> NotFoundException.of("Cliente", id));
    }

    /**
     * JPA-based implementation for benchmark comparison with JDBC. Returns the same
     * CustomerOutputDto but uses Hibernate instead of native SQL.
     */
    public CustomerOutputDto findByIdUsingJpa(int id) {
        Customer customer =
                customerRepository
                        .findById(id)
                        .orElseThrow(() -> NotFoundException.of("Cliente", id));

        List<CellPhoneOutputDeviceDto> phones =
                customer.getCustomerPhones().stream()
                        .map(cp ->
                                CellPhoneOutputDeviceDto.builder()
                                        .id(cp.getPhone().getIdCellphone())
                                        .number(cp.getPhone().getNumber())
                                        .name(cp.getPhoneAlias())
                                        .main(cp.isMain())
                                        .build())
                        .toList();

        List<ServiceOrder> devices =
                serviceOrderRepository.findByCustomerDeviceCustomerIdCustomerOrderByEntryDateDesc(
                        id);
        List<MinifiedDeviceTableOutputDto> customerDevices =
                devices.stream().map(this::mapDeviceToMinifiedDto).toList();

        return CustomerOutputDto.builder()
                .customerId(customer.getIdCustomer())
                .name(customer.getName())
                .cpf(customer.getCpf())
                .gender(UtilsString.emptyIfNull(customer.getGender()))
                .email(customer.getEmail())
                .notes(customer.getNotes())
                .createdAt(customer.getCreatedAt().toLocalDateTime())
                .phones(phones)
                .customerDevices(customerDevices)
                .build();
    }

    private MinifiedDeviceTableOutputDto mapDeviceToMinifiedDto(ServiceOrder device) {
        MinifiedDeviceTableOutputDto dto = new MinifiedDeviceTableOutputDto();
        dto.setDeviceId(device.getId());
        dto.setCustomerId(device.getCustomerDevice().getCustomer().getIdCustomer());
        dto.setDeviceStatus(device.getDeviceStatus());
        dto.setProblem(device.getProblem());
        dto.setHasUrgency(device.isUrgency());
        dto.setRevision(device.isRevision());
        dto.setEntryDate(
                device.getEntryDate() != null ? device.getEntryDate().toLocalDateTime() : null);
        dto.setDepartureDate(
                device.getDepartureDate() != null
                        ? device.getDepartureDate().toLocalDateTime()
                        : null);

        // Build typeBrandModel string: "Type Brand | Model"
        BrandsModelsTypes bmt = device.getCustomerDevice().getBrandsModelsTypes();
        if (bmt != null) {
            String type = bmt.getIdType() != null ? bmt.getIdType().getType() : "";
            String brand = bmt.getIdBrand() != null ? bmt.getIdBrand().getBrand() : "";
            String model = bmt.getIdModel() != null ? bmt.getIdModel().getModel() : "";
            dto.setTypeBrandModel(String.format("%s %s | %s", type, brand, model).trim());
        }

        return dto;
    }

    public Page<CustomerListOutputDto> searchCustomers(CustomerFilterDto filters) {
        return customerRepository.searchCustomers(filters);
    }

    @Transactional
    public CustomerOutputDto saveCustomer(InputCustomerDtoRecord inputCustomerDto) {
        String document = normalizeDocument(inputCustomerDto.cpf());
        String gender = resolveGender(document, inputCustomerDto.gender());
        customerRepository
                .findFirstByCpf(document)
                .ifPresent(customer -> {
                    throw new EntityAlreadyExistsException(DOCUMENT_ALREADY_IN_USE);
                });

        List<InputPhoneDto> phones =
                Optional.ofNullable(inputCustomerDto.phones()).orElse(new ArrayList<>());
        validatePhones(phones, null);

        Customer customer =
                Customer.builder()
                        .cpf(document)
                        .name(inputCustomerDto.name())
                        .email(inputCustomerDto.email())
                        .gender(gender)
                        .notes(inputCustomerDto.notes())
                        .customerPhones(new ArrayList<>())
                        .build();

        Customer savedCustomer = customerRepository.save(customer);

        if (!phones.isEmpty()) {
            createCustomerPhones(savedCustomer, phones);
        }

        // The JDBC read below does not see changes still pending in the persistence context
        customerRepository.flush();
        eventRecorder.record(
                ObservabilityEventCatalog.CUSTOMER_CREATED,
                Map.of("customer.phone_count_band", phoneCountBand(phones.size())));

        return findById(savedCustomer.getIdCustomer());
    }

    private static String phoneCountBand(int count) {
        return switch (count) {
            case 0 -> "0";
            case 1 -> "1";
            default -> "2_plus";
        };
    }

    private static String normalizeDocument(String value) {
        String document = UtilsString.normalizeDocument(value);
        if (!CpfCnpjValidator.isCpf(document) && !CpfCnpjValidator.isCnpj(document)) {
            throw new BadRequestException(INVALID_DOCUMENT);
        }
        return document;
    }

    /**
     * Gender is required for a CPF (individual) and ignored for a CNPJ (company), which is stored
     * as {@code NULL}.
     */
    private static String resolveGender(String document, String gender) {
        if (CpfCnpjValidator.isCnpj(document)) {
            return null;
        }
        if (gender == null || gender.isBlank()) {
            throw new BadRequestException(GENDER_REQUIRED_FOR_CPF);
        }
        return gender;
    }

    @Transactional
    public CustomerOutputDto updateCustomer(int id, InputCustomerDtoRecord inputCustomerDto) {
        Customer existingCustomer =
                customerRepository
                        .findById(id)
                        .orElseThrow(() -> NotFoundException.of("Cliente", id));

        String document = normalizeDocument(inputCustomerDto.cpf());
        String gender = resolveGender(document, inputCustomerDto.gender());

        customerRepository
                .findFirstByCpf(document)
                .ifPresent(customer -> {
                    if (customer.getIdCustomer() != id) {
                        throw new EntityAlreadyExistsException(DOCUMENT_ALREADY_IN_USE);
                    }
                });

        List<InputPhoneDto> phones =
                Optional.ofNullable(inputCustomerDto.phones()).orElse(new ArrayList<>());
        validatePhones(phones, id);

        existingCustomer.setCpf(document);
        existingCustomer.setName(inputCustomerDto.name());
        existingCustomer.setEmail(inputCustomerDto.email());
        existingCustomer.setGender(gender);
        existingCustomer.setNotes(inputCustomerDto.notes());

        this.syncCustomerPhones(existingCustomer, inputCustomerDto.phones());

        customerRepository.save(existingCustomer);

        customerRepository.flush();

        return findById(id);
    }

    private void createCustomerPhones(Customer customer, List<InputPhoneDto> phoneDtos) {
        for (InputPhoneDto phoneDto : phoneDtos) {
            Phone phone =
                    phoneRepository
                            .findByNumber(phoneDto.number())
                            .orElseGet(() -> {
                                phoneRepository.insertIgnore(phoneDto.number());
                                return phoneRepository
                                        .findByNumber(phoneDto.number())
                                        .orElseThrow(() ->
                                                new WorkshopException(
                                                        "Erro ao criar ou buscar telefone"));
                            });

            Optional<CustomerPhone> existingAssociation =
                    customerPhoneRepository.findByCustomerIdAndPhoneNumber(
                            customer.getIdCustomer(), phone.getNumber());

            if (existingAssociation.isPresent()) {
                throw new EntityAlreadyExistsException(
                        "O número informado já está associado a este cliente");
            }

            if (phoneDto.isPrimary()) {
                customerPhoneRepository.clearMainPhoneForCustomer(customer.getIdCustomer());
            }

            CustomerPhone customerPhone =
                    new CustomerPhone(customer, phone, phoneDto.isPrimary(), phoneDto.name());

            customerPhoneRepository.save(customerPhone);
        }
    }

    private void syncCustomerPhones(Customer customer, List<InputPhoneDto> phoneDtos) {
        if (phoneDtos == null || phoneDtos.isEmpty()) {
            customerPhoneRepository.deleteByCustomerIdCustomer(customer.getIdCustomer());
            return;
        }

        customerPhoneRepository.deleteByCustomerIdCustomer(customer.getIdCustomer());

        createCustomerPhones(customer, phoneDtos);
    }

    /**
     * Validate phone numbers for insert/update customer
     *
     * @param phones numbers to be validated
     * @param customerId this param must be null on customer insertion
     * @throws BadRequestException on:
     *     <p>- Empty phone list
     *     <p>- Multiple primary phones
     *     <p>- Equal phone numbers
     * @throws EntityAlreadyExistsException on updating customer:
     *     <p>- If new inserted phone already exists
     */
    private void validatePhones(List<InputPhoneDto> phones, Integer customerId) {

        if (phones.isEmpty()) {
            throw new BadRequestException("É necessário cadastrar ao menos um telefone");
        }

        boolean hasMultiplePrimaryPhones =
                phones.stream().filter(InputPhoneDto::isPrimary).count() > 1;
        if (hasMultiplePrimaryPhones) {
            throw new BadRequestException("Não é possível ter mais de um telefone primário");
        }

        Set<String> phoneNumbers =
                phones.stream().map(InputPhoneDto::number).collect(Collectors.toSet());
        if (phoneNumbers.size() != phones.size()) {
            throw new BadRequestException("Não é possível ter telefones com números iguais");
        }

        for (var phone : phones) {
            phoneRepository
                    .findByNumber(phone.number())
                    .ifPresent(p -> {
                        List<CustomerPhone> associations =
                                customerPhoneRepository.findByPhone_IdCellphone(p.getIdCellphone());

                        for (CustomerPhone association : associations) {
                            Customer associatedCustomer = association.getCustomer();

                            // On customer update the phone may already exist for this customer
                            if (customerId != null
                                    && customerId.equals(associatedCustomer.getIdCustomer()))
                                continue;

                            // Let pass secondary existent phone
                            if (!phone.isPrimary()) continue;

                            // If trying to use as primary a phone that's already primary for
                            // another customer
                            if (association.isMain()) {
                                throw new EntityAlreadyExistsException(
                                        "O número informado já está cadastrado como principal para outro cliente");
                            }
                        }
                    });
        }
    }
}
