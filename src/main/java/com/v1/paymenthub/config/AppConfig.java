package com.v1.paymenthub.config;

import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.application.service.ReceivePaymentService;
import com.v1.paymenthub.application.port.out.PaymentRepository;
import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.adapter.out.repository.InMemoryPaymentRepository;
import com.v1.paymenthub.adapter.out.messaging.RecordingPaymentEventPublisher;
import com.v1.paymenthub.domain.policy.PaymentReviewPolicy;
import com.v1.paymenthub.domain.model.Money;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.time.Clock;

@Configuration
public class AppConfig {

    @Bean
    public PaymentRepository paymentRepository() {
        return new InMemoryPaymentRepository();
    }

    @Bean
    public PaymentEventPublisher paymentEventPublisher() {
        return new RecordingPaymentEventPublisher();
    }

    @Bean
    public PaymentReviewPolicy paymentReviewPolicy() {
        return new PaymentReviewPolicy(Money.of(new BigDecimal("10000.00"), "BRL"));
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public ReceivePaymentUseCase receivePaymentUseCase(
            PaymentRepository repository,
            PaymentEventPublisher publisher,
            PaymentReviewPolicy reviewPolicy,
            Clock clock) {
        return new ReceivePaymentService(repository, publisher, reviewPolicy, clock);
    }
}
