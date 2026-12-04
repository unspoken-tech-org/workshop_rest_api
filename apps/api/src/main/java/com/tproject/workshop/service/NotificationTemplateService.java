package com.tproject.workshop.service;

import com.tproject.workshop.dto.notification.NotificationTemplateResponse;
import com.tproject.workshop.dto.notification.NotificationTemplateUpdateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.enums.PaymentCategoryEnum;
import com.tproject.workshop.exception.BadRequestException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.model.NotificationTemplate;
import com.tproject.workshop.repository.NotificationTemplateRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationTemplateService {

    private final NotificationTemplateRepository notificationTemplateRepository;
    private final ServiceOrderQueries serviceOrderQueries;
    private final NotificationTemplateRenderer renderer;

    public List<NotificationTemplateResponse> list() {
        return notificationTemplateRepository.findAll().stream()
                .sorted(Comparator.comparing(NotificationTemplate::getKey))
                .map(NotificationTemplateResponse::from)
                .toList();
    }

    public NotificationTemplateResponse find(String key) {
        return NotificationTemplateResponse.from(findModel(key));
    }

    @Transactional
    public NotificationTemplateResponse update(
            String key, NotificationTemplateUpdateRequest request) {
        NotificationTemplate template = findModel(key);
        if (request == null
                || (request.body() == null
                        && request.enabled() == null
                        && request.restoreDefault() == null)) {
            throw new BadRequestException(
                    "Informe ao menos um campo para atualizar: body, enabled ou restoreDefault");
        }

        if (Boolean.TRUE.equals(request.restoreDefault())) {
            if (request.body() != null) {
                throw new BadRequestException(
                        "Informe body ou restoreDefault, mas não os dois juntos");
            }
            String defaultBody = NotificationTemplateKey.defaultBodyFor(template.getKey());
            if (defaultBody == null) {
                throw new BadRequestException(
                        "Não há texto padrão para o template \"%s\"", template.getKey());
            }
            template.setBody(defaultBody);
        } else if (request.body() != null) {
            if (request.body().isBlank()) {
                throw new BadRequestException("O texto do template não pode ser vazio");
            }
            template.setBody(request.body().trim());
        }

        if (request.enabled() != null) {
            template.setEnabled(request.enabled());
        }

        return NotificationTemplateResponse.from(notificationTemplateRepository.save(template));
    }

    /** True when the template exists and is enabled (disabled templates are never sent). */
    public boolean isEnabled(NotificationTemplateKey key) {
        return notificationTemplateRepository
                .findById(key.name())
                .map(NotificationTemplate::isEnabled)
                .orElse(false);
    }

    /**
     * Text of the template rendered for an order, or empty when the template is disabled (the
     * caller must not send the notification in that case).
     */
    public Optional<String> renderForOrder(NotificationTemplateKey key, int orderId) {
        Optional<NotificationTemplate> template =
                notificationTemplateRepository.findById(key.name());
        if (template.isEmpty() || !template.get().isEnabled()) {
            return Optional.empty();
        }
        // The undo-close window only affects canUndoClose, which is irrelevant for rendering.
        ServiceOrderResponse order = serviceOrderQueries.findOrderOrThrow(orderId, Duration.ZERO);
        return Optional.of(renderer.render(template.get().getBody(), variablesOf(order)));
    }

    private NotificationTemplateRenderer.Variables variablesOf(ServiceOrderResponse order) {
        BigDecimal amount = valueOrZero(order.serviceValue());
        BigDecimal balance = amount.subtract(paidForServices(order)).max(BigDecimal.ZERO);
        return new NotificationTemplateRenderer.Variables(
                order.customer() != null ? order.customer().name() : "",
                String.valueOf(order.id()),
                deviceDescription(order.customerDevice()),
                renderer.formatAmount(amount),
                renderer.formatAmount(balance),
                accessoriesDescription(order.accessories()),
                textOrDefault(order.problem(), "defeito não informado"),
                textOrDefault(order.budget(), "laudo não informado"),
                warrantyDescription(order.warrantyUntil()));
    }

    private static BigDecimal paidForServices(ServiceOrderResponse order) {
        if (order.payments() == null) {
            return BigDecimal.ZERO;
        }
        return order.payments().stream()
                .filter(payment -> payment.paymentValue() != null)
                .filter(payment ->
                        PaymentCategoryEnum.SERVICOS
                                .getDbValue()
                                .equalsIgnoreCase(payment.category()))
                .map(ServiceOrderResponse.Payment::paymentValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal valueOrZero(BigDecimal value) {
        return Objects.requireNonNullElse(value, BigDecimal.ZERO);
    }

    private static String deviceDescription(ServiceOrderResponse.CustomerDevice device) {
        if (device == null) {
            return "aparelho";
        }
        String description =
                Stream.of(device.type(), device.brand(), device.model())
                        .filter(value -> value != null && !value.isBlank())
                        .collect(Collectors.joining(" "));
        if (!description.isBlank()) {
            return description;
        }
        return device.label() != null && !device.label().isBlank() ? device.label() : "aparelho";
    }

    private static final DateTimeFormatter WARRANTY_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static String accessoriesDescription(List<ServiceOrderResponse.Accessory> accessories) {
        if (accessories == null) {
            return "nenhum acessório";
        }
        List<String> names =
                accessories.stream()
                        .filter(accessory ->
                                accessory != null
                                        && accessory.name() != null
                                        && !accessory.name().isBlank())
                        .map(accessory -> accessory.name().trim())
                        .distinct()
                        .toList();
        if (names.isEmpty()) {
            return "nenhum acessório";
        }
        if (names.size() == 1) {
            return names.get(0);
        }
        if (names.size() == 2) {
            return names.get(0) + " e " + names.get(1);
        }
        return String.join(", ", names.subList(0, names.size() - 1))
                + " e "
                + names.get(names.size() - 1);
    }

    private static String textOrDefault(String value, String defaultText) {
        return value == null || value.isBlank() ? defaultText : value.trim();
    }

    private static String warrantyDescription(LocalDate warrantyUntil) {
        return warrantyUntil == null ? "sem garantia" : warrantyUntil.format(WARRANTY_FORMAT);
    }

    private NotificationTemplate findModel(String key) {
        String normalized = normalizeKey(key);
        return notificationTemplateRepository
                .findById(normalized)
                .orElseThrow(() ->
                        new NotFoundException(
                                "Template de notificação \"%s\" não encontrado", key));
    }

    private static String normalizeKey(String key) {
        return NotificationTemplateKey.fromString(key).map(Enum::name).orElse(key);
    }
}
