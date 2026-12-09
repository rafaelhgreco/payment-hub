package com.v1.paymenthub.domain.model;

import com.v1.paymenthub.domain.exception.IllegalPaymentTransitionException;
import com.v1.paymenthub.domain.exception.InvalidPaymentException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;

public class PaymentTest {
    private static final Instant NOW = Instant.parse("2026-10-16T12:00:00Z");
    private final Money tenReais = Money.of(new BigDecimal("10.00"), "BRL");

    @Test
    void shouldStartAsReceived() {
        Payment payment = Payment.receive("provider-a", "evt-1", tenReais, NOW);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.RECEIVED);
        assertThat(payment.getReceivedAt()).isEqualTo(NOW);
    }

    @Test
    void shouldRejectZeroAmount() {
        Money zero = Money.of(BigDecimal.ZERO, "BRL");

        assertThatThrownBy(() -> Payment.receive("provider-a", "evt-1", zero, NOW))
                .isInstanceOf(InvalidPaymentException.class);
    }

    @Test
    void shouldNotConfirmTwice() {
        Payment payment = Payment.receive("provider-a", "evt-1", tenReais, NOW);
        payment.confirm(NOW);

        assertThatThrownBy(() -> payment.confirm(NOW)).isInstanceOf(IllegalPaymentTransitionException.class);
    }

    @Test
    void shouldAllowConfirmingAfterReview() {
        Payment payment = Payment.receive("provider-a", "evt-1", tenReais, NOW);
        payment.sendToReview(NOW);
        payment.confirm(NOW);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CONFIRMED);
    }
}
