package com.v1.paymenthub.modules.payments.adapter.in.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public record PaymentWebhookRequest(
        @NotBlank String externalId,
        @NotNull @Positive BigDecimal amount,
        @NotBlank String currency
) {
}