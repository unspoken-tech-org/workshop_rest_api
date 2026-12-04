package com.tproject.workshop.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Renders the {@code {placeholder}} tokens of a notification template. Unknown tokens are kept
 * as-is on purpose: a typo stays visible in the message instead of silently disappearing.
 */
@Component
public class NotificationTemplateRenderer {

    public static final String CUSTOMER = "cliente";
    public static final String ORDER = "os";
    public static final String DEVICE = "aparelho";
    public static final String AMOUNT = "valor";
    public static final String BALANCE = "saldo";
    public static final String ACCESSORIES = "acessorios";
    public static final String DEFECT = "defeito";
    public static final String REPORT = "laudo";
    public static final String WARRANTY = "garantia";

    private static final Locale BRAZILIAN_PORTUGUESE = Locale.forLanguageTag("pt-BR");

    public String render(String body, Variables variables) {
        return render(body, variables.asMap());
    }

    public String render(String body, Map<String, String> values) {
        if (body == null || values == null || values.isEmpty()) {
            return body;
        }
        String rendered = body;
        for (Map.Entry<String, String> value : values.entrySet()) {
            if (value.getValue() != null) {
                rendered = rendered.replace("{" + value.getKey() + "}", value.getValue());
            }
        }
        return rendered;
    }

    /** Brazilian currency formatting, so the message reads like the rest of the app. */
    public String formatAmount(BigDecimal value) {
        BigDecimal amount = value == null ? BigDecimal.ZERO : value;
        DecimalFormat format =
                new DecimalFormat(
                        "#,##0.00", DecimalFormatSymbols.getInstance(BRAZILIAN_PORTUGUESE));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return "R$ " + format.format(amount);
    }

    /** Values available to the supported placeholders. */
    public record Variables(
            String customer,
            String order,
            String device,
            String amount,
            String balance,
            String accessories,
            String defect,
            String report,
            String warranty) {

        public Variables(
                String customer, String order, String device, String amount, String balance) {
            this(customer, order, device, amount, balance, null, null, null, null);
        }

        public Map<String, String> asMap() {
            Map<String, String> values = new LinkedHashMap<>();
            values.put(CUSTOMER, customer);
            values.put(ORDER, order);
            values.put(DEVICE, device);
            values.put(AMOUNT, amount);
            values.put(BALANCE, balance);
            values.put(ACCESSORIES, accessories);
            values.put(DEFECT, defect);
            values.put(REPORT, report);
            values.put(WARRANTY, warranty);
            return values;
        }
    }
}
