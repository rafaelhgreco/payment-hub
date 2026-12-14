package com.v1.paymenthub.modules.payments.application.service;

import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.modules.payments.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.modules.payments.application.port.out.PaymentRepository;
import com.v1.paymenthub.modules.payments.application.port.out.MerchantNotifier;
import com.v1.paymenthub.modules.payments.domain.event.PaymentProcessedEvent;
import com.v1.paymenthub.modules.payments.domain.model.Payment;
import com.v1.paymenthub.modules.payments.domain.policy.PaymentReviewPolicy;
import com.v1.paymenthub.sharedkernel.model.Money;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public class ReceivePaymentService implements ReceivePaymentUseCase {
    private final PaymentRepository repository;
    private final PaymentEventPublisher publisher;
    private final MerchantNotifier notifier;
    private final PaymentReviewPolicy reviewPolicy;
    private final Clock clock;

    public ReceivePaymentService(
            PaymentRepository repository,
            PaymentEventPublisher publisher,
            MerchantNotifier notifier,
            PaymentReviewPolicy reviewPolicy,
            Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository is required");
        this.publisher = Objects.requireNonNull(publisher, "publisher is required");
        this.notifier = Objects.requireNonNull(notifier, "notifier is required");
        this.reviewPolicy = Objects.requireNonNull(reviewPolicy, "reviewPolicy is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    @Override
    public ReceivePaymentResult execute(ReceivePaymentCommand command) {
        Optional<Payment> existing = repository.findByProviderAndExternalId(command.provider(), command.externalId());
        if (existing.isPresent()) {
            Payment payment = existing.get();
            return new ReceivePaymentResult(payment.getId(), payment.getStatus(), true);
        }

        Money money = Money.of(command.amount(), command.currency());
        Instant now = clock.instant();

        Payment payment = Payment.receive(command.provider(), command.externalId(), money, now);
        if (reviewPolicy.requiresReview(money)) {
            payment.sendToReview(now);
        } else {
            payment.confirm(now);
        }

        repository.save(payment);
        publisher.publish(PaymentProcessedEvent.from(payment));
        notifier.notify(payment.toNotifyMerchantCommand());

        return new ReceivePaymentResult(payment.getId(), payment.getStatus(), false);
    }
}