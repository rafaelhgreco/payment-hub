package com.v1.paymenthub.modules.payments.adapter.out.http;

import com.v1.paymenthub.sharedkernel.model.Money;
import com.v1.paymenthub.sharedkernel.model.PaymentId;
import com.v1.paymenthub.sharedkernel.types.PaymentStatus;

import java.time.Instant;

/**
 * Command for notifying merchant of payment processed.
 * ACL: maps internal domain to external API contract.
 */
public record NotifyMerchantCommand(
        PaymentId paymentId,
        String provider,
        String externalId,
        Money money,
        PaymentStatus status,
        Instant processedAt
) {
    // No behavior - pure data carrier for external API
}