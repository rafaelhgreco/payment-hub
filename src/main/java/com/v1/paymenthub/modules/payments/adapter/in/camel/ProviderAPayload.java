package com.v1.paymenthub.modules.payments.adapter.in.camel;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;

public record ProviderAPayload(
        @JsonProperty("provider") String provider,
        @JsonProperty("external_id") String externalId,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("currency") String currency
) {
}