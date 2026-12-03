package com.tproject.workshop.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.tproject.workshop.service.NotificationTemplateRenderer.Variables;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class NotificationTemplateRendererTest {

    private final NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();

    @Test
    void shouldRenderEverySupportedPlaceholder() {
        String body =
                "Olá {cliente}, seu {aparelho} (OS #{os}) está pronto!"
                        + " Valor: {valor}. Saldo: {saldo}.";

        String rendered =
                renderer.render(
                        body,
                        new Variables(
                                "Ana",
                                "42",
                                "Celular Samsung Galaxy S24",
                                "R$ 500,00",
                                "R$ 200,00"));

        assertThat(rendered)
                .isEqualTo(
                        "Olá Ana, seu Celular Samsung Galaxy S24 (OS #42) está pronto!"
                                + " Valor: R$ 500,00. Saldo: R$ 200,00.");
    }

    @Test
    void shouldKeepUnknownPlaceholders_whenTheyAreNotSupported() {
        String rendered =
                renderer.render(
                        "Olá {cliente}, {desconhecido}",
                        new Variables("Ana", "1", null, null, null));

        assertThat(rendered).isEqualTo("Olá Ana, {desconhecido}");
    }

    @Test
    void shouldFormatAmountInBrazilianCurrency() {
        assertThat(renderer.formatAmount(new BigDecimal("1500"))).isEqualTo("R$ 1.500,00");
        assertThat(renderer.formatAmount(new BigDecimal("89.9"))).isEqualTo("R$ 89,90");
        assertThat(renderer.formatAmount(new BigDecimal("0.005"))).isEqualTo("R$ 0,01");
        assertThat(renderer.formatAmount(null)).isEqualTo("R$ 0,00");
    }
}
