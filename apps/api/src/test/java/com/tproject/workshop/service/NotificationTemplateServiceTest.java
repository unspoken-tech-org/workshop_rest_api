package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tproject.workshop.dto.notification.NotificationTemplateResponse;
import com.tproject.workshop.dto.notification.NotificationTemplateUpdateRequest;
import com.tproject.workshop.dto.serviceorder.ServiceOrderResponse;
import com.tproject.workshop.enums.NotificationTemplateKey;
import com.tproject.workshop.exception.BadRequestException;
import com.tproject.workshop.exception.NotFoundException;
import com.tproject.workshop.model.NotificationTemplate;
import com.tproject.workshop.repository.NotificationTemplateRepository;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class NotificationTemplateServiceTest {

    private static final String KEY = "SERVICE_ORDER_CREATED";
    private static final int ORDER_ID = 7;

    @Mock private NotificationTemplateRepository notificationTemplateRepository;
    @Mock private ServiceOrderQueries serviceOrderQueries;
    @Spy private NotificationTemplateRenderer renderer;

    @InjectMocks private NotificationTemplateService notificationTemplateService;

    @Test
    void list_shouldSortByKeyAndExposeDefaultBody() {
        when(notificationTemplateRepository.findAll())
                .thenReturn(
                        List.of(
                                template("SERVICE_ORDER_READY", "ready", true),
                                template(KEY, "created", true)));

        List<NotificationTemplateResponse> responses = notificationTemplateService.list();

        assertThat(responses)
                .extracting(NotificationTemplateResponse::key)
                .containsExactly("SERVICE_ORDER_CREATED", "SERVICE_ORDER_READY");
        assertThat(responses.get(0).defaultBody())
                .isEqualTo(NotificationTemplateKey.SERVICE_ORDER_CREATED.defaultBody());
    }

    @Test
    void find_shouldNormalizeKeyCase() {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(Optional.of(template(KEY, "created", true)));

        NotificationTemplateResponse response =
                notificationTemplateService.find("service_order_created");

        assertThat(response.key()).isEqualTo(KEY);
    }

    @Test
    void find_shouldThrowNotFound_whenKeyIsUnknown() {
        when(notificationTemplateRepository.findById("UNKNOWN")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> notificationTemplateService.find("UNKNOWN"))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Template de notificação \"UNKNOWN\" não encontrado");
    }

    @Test
    void update_shouldTrimBodyAndKeepEnabled_whenOnlyBodyIsInformed() {
        NotificationTemplate template = template(KEY, "old", true);
        stubExistingAndSave(template);

        NotificationTemplateResponse response =
                notificationTemplateService.update(
                        KEY, new NotificationTemplateUpdateRequest("  novo texto  ", null, null));

        assertThat(response.body()).isEqualTo("novo texto");
        assertThat(response.enabled()).isTrue();
    }

    @Test
    void update_shouldToggleEnabled_whenOnlyEnabledIsInformed() {
        NotificationTemplate template = template(KEY, "old", true);
        stubExistingAndSave(template);

        NotificationTemplateResponse response =
                notificationTemplateService.update(
                        KEY, new NotificationTemplateUpdateRequest(null, false, null));

        assertThat(response.enabled()).isFalse();
        assertThat(response.body()).isEqualTo("old");
    }

    @Test
    void update_shouldRestoreDefaultBody() {
        NotificationTemplate template = template(KEY, "custom", false);
        stubExistingAndSave(template);

        NotificationTemplateResponse response =
                notificationTemplateService.update(
                        KEY, new NotificationTemplateUpdateRequest(null, null, true));

        assertThat(response.body())
                .isEqualTo(NotificationTemplateKey.SERVICE_ORDER_CREATED.defaultBody());
        assertThat(response.enabled()).isFalse();
    }

    @Test
    void update_shouldThrowBadRequest_whenNoFieldIsInformed() {
        stubExisting(template(KEY, "old", true));

        assertThatThrownBy(() ->
                        notificationTemplateService.update(
                                KEY, new NotificationTemplateUpdateRequest(null, null, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage(
                        "Informe ao menos um campo para atualizar: body, enabled ou restoreDefault");
    }

    @Test
    void update_shouldThrowBadRequest_whenBodyIsBlank() {
        stubExisting(template(KEY, "old", true));

        assertThatThrownBy(() ->
                        notificationTemplateService.update(
                                KEY, new NotificationTemplateUpdateRequest("   ", null, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("O texto do template não pode ser vazio");
    }

    @Test
    void update_shouldThrowBadRequest_whenBodyAndRestoreDefaultAreInformed() {
        stubExisting(template(KEY, "old", true));

        assertThatThrownBy(() ->
                        notificationTemplateService.update(
                                KEY, new NotificationTemplateUpdateRequest("novo", null, true)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Informe body ou restoreDefault, mas não os dois juntos");
    }

    @Test
    void update_shouldThrowNotFound_whenTemplateDoesNotExist() {
        when(notificationTemplateRepository.findById(KEY)).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                        notificationTemplateService.update(
                                KEY, new NotificationTemplateUpdateRequest("novo", null, null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void renderForOrder_shouldRenderVariablesFromTheOrder() throws Exception {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(
                        Optional.of(
                                template(
                                        KEY,
                                        "Olá {cliente}, seu {aparelho} (OS #{os})!"
                                                + " Valor: {valor}. Saldo: {saldo}.",
                                        true)));
        when(serviceOrderQueries.findOrderOrThrow(ORDER_ID, Duration.ZERO))
                .thenReturn(order("500.00", "150.00", "50.00"));

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered)
                .hasValue(
                        "Olá Ana, seu Celular Samsung Galaxy S24 (OS #7)!"
                                + " Valor: R$ 500,00. Saldo: R$ 350,00.");
    }

    @Test
    void renderForOrder_shouldClampBalanceAtZero_whenPaymentsExceedTheAmount() throws Exception {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(Optional.of(template(KEY, "Saldo: {saldo}", true)));
        when(serviceOrderQueries.findOrderOrThrow(ORDER_ID, Duration.ZERO))
                .thenReturn(order("500.00", "900.00"));

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered).hasValue("Saldo: R$ 0,00");
    }

    @Test
    void renderForOrder_shouldRenderNewPlaceholders() throws Exception {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(
                        Optional.of(
                                template(
                                        KEY,
                                        "Acessórios: {acessorios}. Defeito: {defeito}."
                                                + " Laudo: {laudo}. Garantia: {garantia}.",
                                        true)));
        when(serviceOrderQueries.findOrderOrThrow(ORDER_ID, Duration.ZERO))
                .thenReturn(order("500.00", "150.00", "50.00"));

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered)
                .hasValue(
                        "Acessórios: carregador, capa e película. Defeito: Não liga."
                                + " Laudo: Troca da placa principal. Garantia: 12/03/2027.");
    }

    @Test
    void renderForOrder_shouldFormatSingleAccessory() throws Exception {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(Optional.of(template(KEY, "Acessórios: {acessorios}", true)));
        when(serviceOrderQueries.findOrderOrThrow(ORDER_ID, Duration.ZERO))
                .thenReturn(
                        orderWith(
                                "Não liga",
                                "Troca da placa principal",
                                "2027-03-12",
                                """
                                [{"id": 1, "name": "carregador"}]
                                """,
                                "500.00"));

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered).hasValue("Acessórios: carregador");
    }

    @Test
    void renderForOrder_shouldFormatTwoAccessoriesWithE() throws Exception {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(Optional.of(template(KEY, "Acessórios: {acessorios}", true)));
        when(serviceOrderQueries.findOrderOrThrow(ORDER_ID, Duration.ZERO))
                .thenReturn(
                        orderWith(
                                "Não liga",
                                "Troca da placa principal",
                                "2027-03-12",
                                """
                                [{"id": 1, "name": "carregador"}, {"id": 2, "name": "capa"}]
                                """,
                                "500.00"));

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered).hasValue("Acessórios: carregador e capa");
    }

    @Test
    void renderForOrder_shouldUseDefaultTexts_whenFieldsAreMissing() throws Exception {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(
                        Optional.of(
                                template(
                                        KEY,
                                        "Acessórios: {acessorios}. Defeito: {defeito}."
                                                + " Laudo: {laudo}. Garantia: {garantia}.",
                                        true)));
        when(serviceOrderQueries.findOrderOrThrow(ORDER_ID, Duration.ZERO))
                .thenReturn(orderWith(null, "   ", null, "[]", "500.00"));

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered)
                .hasValue(
                        "Acessórios: nenhum acessório. Defeito: defeito não informado."
                                + " Laudo: laudo não informado. Garantia: sem garantia.");
    }

    @Test
    void renderForOrder_shouldIgnoreBlankAccessoryNames() throws Exception {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(Optional.of(template(KEY, "Acessórios: {acessorios}", true)));
        when(serviceOrderQueries.findOrderOrThrow(ORDER_ID, Duration.ZERO))
                .thenReturn(
                        orderWith(
                                "Não liga",
                                "Troca da placa principal",
                                "2027-03-12",
                                """
                                [{"id": 1, "name": "  "}, {"id": 2, "name": "capa"}]
                                """,
                                "500.00"));

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered).hasValue("Acessórios: capa");
    }

    @Test
    void renderForOrder_shouldDeduplicateAccessoriesKeepingFirstOccurrence() throws Exception {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(Optional.of(template(KEY, "Acessórios: {acessorios}", true)));
        when(serviceOrderQueries.findOrderOrThrow(ORDER_ID, Duration.ZERO))
                .thenReturn(
                        orderWith(
                                "Não liga",
                                "Troca da placa principal",
                                "2027-03-12",
                                """
                                [{"id": 1, "name": "carregador"}, {"id": 2, "name": " carregador "}, {"id": 3, "name": "carregador"}]
                                """,
                                "500.00"));

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered).hasValue("Acessórios: carregador");
    }

    @Test
    void renderForOrder_shouldReturnEmpty_whenTemplateIsDisabled() {
        when(notificationTemplateRepository.findById(KEY))
                .thenReturn(Optional.of(template(KEY, "Olá {cliente}", false)));

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered).isEmpty();
        verifyNoInteractions(serviceOrderQueries);
    }

    @Test
    void renderForOrder_shouldReturnEmpty_whenTemplateDoesNotExist() {
        when(notificationTemplateRepository.findById(KEY)).thenReturn(Optional.empty());

        Optional<String> rendered =
                notificationTemplateService.renderForOrder(
                        NotificationTemplateKey.SERVICE_ORDER_CREATED, ORDER_ID);

        assertThat(rendered).isEmpty();
        verifyNoInteractions(serviceOrderQueries);
    }

    private void stubExisting(NotificationTemplate template) {
        when(notificationTemplateRepository.findById(KEY)).thenReturn(Optional.of(template));
    }

    private void stubExistingAndSave(NotificationTemplate template) {
        stubExisting(template);
        when(notificationTemplateRepository.save(template)).thenReturn(template);
    }

    private static NotificationTemplate template(String key, String body, boolean enabled) {
        NotificationTemplate template = new NotificationTemplate();
        template.setKey(key);
        template.setBody(body);
        template.setEnabled(enabled);
        return template;
    }

    private static ServiceOrderResponse order(String serviceValue, String... paymentValues)
            throws Exception {
        return orderWith(
                "Não liga",
                "Troca da placa principal",
                "2027-03-12",
                """
                [{"id": 1, "name": "carregador"}, {"id": 2, "name": "capa"}, {"id": 3, "name": "película"}]
                """,
                serviceValue,
                paymentValues);
    }

    private static ServiceOrderResponse orderWith(
            String problem,
            String budget,
            String warrantyUntil,
            String accessoriesJson,
            String serviceValue,
            String... paymentValues)
            throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        StringBuilder payments = new StringBuilder();
        for (int i = 0; i < paymentValues.length; i++) {
            if (i > 0) {
                payments.append(',');
            }
            String category = i == 0 ? "servicos" : "taxa_orcamento";
            payments.append(
                    String.format(
                            "{\"id\": %d, \"paymentValue\": %s, \"category\": \"%s\"}",
                            i + 1, paymentValues[i], category));
        }
        String json =
                """
                {
                  "id": 7,
                  "serviceValue": %s,
                  "problem": %s,
                  "budget": %s,
                  "warrantyUntil": %s,
                  "accessories": %s,
                  "customer": {"id": 1, "name": "Ana"},
                  "customerDevice": {"id": 1, "type": "Celular", "brand": "Samsung",
                                     "model": "Galaxy S24"},
                  "payments": [%s]
                }
                """
                        .formatted(
                                serviceValue,
                                mapper.writeValueAsString(problem),
                                mapper.writeValueAsString(budget),
                                warrantyUntil == null
                                        ? "null"
                                        : mapper.writeValueAsString(warrantyUntil),
                                accessoriesJson,
                                payments);
        return mapper.readValue(json, ServiceOrderResponse.class);
    }
}
