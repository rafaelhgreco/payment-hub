package com.v1.paymenthub.modules.payments;

import com.v1.paymenthub.modules.payments.adapter.in.web.PaymentWebhookMapper;
import com.v1.paymenthub.modules.payments.adapter.out.http.MerchantNotifierAdapter;
import com.v1.paymenthub.modules.payments.adapter.out.http.NotifyMerchantCommandMapper;
import com.v1.paymenthub.modules.payments.adapter.out.persistence.JpaPaymentRepositoryAdapter;
import com.v1.paymenthub.modules.payments.adapter.out.persistence.PaymentPersistenceMapper;
import com.v1.paymenthub.modules.payments.adapter.out.persistence.SpringDataPaymentRepository;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.modules.payments.application.port.out.MerchantNotifier;
import com.v1.paymenthub.modules.payments.application.port.out.PaymentRepository;
import com.v1.paymenthub.modules.payments.application.service.ReceivePaymentService;
import com.v1.paymenthub.modules.payments.domain.policy.PaymentReviewPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;

import java.time.Clock;

@Configuration
public class PaymentsConfig {

    @Bean
    @Primary
    PaymentRepository paymentRepository(SpringDataPaymentRepository springRepository, PaymentPersistenceMapper mapper) {
        return new JpaPaymentRepositoryAdapter(springRepository, mapper);
    }

    @Bean
    RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    @Primary
    MerchantNotifier merchantNotifier(RestClient.Builder restClientBuilder, NotifyMerchantCommandMapper mapper) {
        return new MerchantNotifierAdapter(restClientBuilder, mapper);
    }

    @Bean
    ReceivePaymentUseCase receivePaymentUseCase(
            PaymentRepository repository,
            MerchantNotifier notifier,
            PaymentReviewPolicy reviewPolicy,
            Clock clock) {
        return new ReceivePaymentService(repository, notifier, reviewPolicy, clock);
    }

    @Bean
    NotifyMerchantCommandMapper notifyMerchantCommandMapper() {
        return new NotifyMerchantCommandMapper();
    }

    @Bean
    PaymentReviewPolicy paymentReviewPolicy() {
        return new PaymentReviewPolicy(com.v1.paymenthub.sharedkernel.model.Money.of(java.math.BigDecimal.valueOf(10000), "BRL"));
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}