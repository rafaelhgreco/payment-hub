package com.v1.paymenthub.modules.payments;

import com.v1.paymenthub.modules.payments.adapter.out.persistence.PaymentEntity;
import com.v1.paymenthub.modules.payments.adapter.out.persistence.SpringDataPaymentRepository;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.modules.payments.application.port.out.MerchantNotifier;
import com.v1.paymenthub.modules.payments.domain.model.types.PaymentStatus;
import com.v1.paymenthub.sharedkernel.model.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import com.v1.paymenthub.PaymenthubApplication;
import com.v1.paymenthub.TestcontainersConfiguration;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = PaymenthubApplication.class)
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, PaymentPersistenceIntegrationTest.MockMerchantNotifierConfig.class})
@Transactional
@DisplayName("Integração: Persistência de Payment via JPA Adapter")
class PaymentPersistenceIntegrationTest {

    @Autowired
    ReceivePaymentUseCase receivePaymentUseCase;

    @Autowired
    SpringDataPaymentRepository springRepository;

    @Configuration
    static class MockMerchantNotifierConfig {
        @Bean
        @Primary
        MerchantNotifier mockMerchantNotifier() {
            return Mockito.mock(MerchantNotifier.class);
        }
    }

    @Test
    @DisplayName("Deve persistir payment novo com status CONFIRMED (valor < threshold)")
    void shouldPersistNewPaymentConfirmed() {
        // Given
        var command = new ReceivePaymentCommand(
                "stripe",
                "evt_test_" + UUID.randomUUID(),
                new BigDecimal("100.00"),
                "BRL"
        );

        // When
        ReceivePaymentResult result = receivePaymentUseCase.execute(command);

        // Then - Verifica retorno do UseCase
        assertThat(result.paymentId()).isNotNull();
        assertThat(result.status()).isEqualTo(PaymentStatus.CONFIRMED);
        assertThat(result.duplicate()).isFalse();

        // And - Verifica DIRETAMENTE no banco via Spring Data Repository
        Optional<PaymentEntity> entityOpt = springRepository.findByProviderAndExternalId(
                command.provider(), command.externalId()
        );

        assertThat(entityOpt).isPresent();
        PaymentEntity entity = entityOpt.get();

        assertThat(entity.getProvider()).isEqualTo("stripe");
        assertThat(entity.getExternalId()).isEqualTo(command.externalId());
        assertThat(entity.getAmount()).isEqualByComparingTo("100.00");
        assertThat(entity.getCurrency()).isEqualTo("BRL");
        assertThat(entity.getStatus()).isEqualTo(PaymentStatus.CONFIRMED);
        assertThat(entity.getId()).isEqualTo(result.paymentId().value());
        assertThat(entity.getReceivedAt()).isNotNull();
        assertThat(entity.getUpdatedAt()).isNotNull();
    }

    @Test
    @DisplayName("Deve persistir payment com status UNDER_REVIEW (valor > threshold)")
    void shouldPersistPaymentUnderReview() {
        // Given - Valor acima de 10.000 BRL (threshold configurado)
        var command = new ReceivePaymentCommand(
                "mercadopago",
                "evt_mp_" + UUID.randomUUID(),
                new BigDecimal("15000.00"),
                "BRL"
        );

        // When
        ReceivePaymentResult result = receivePaymentUseCase.execute(command);

        // Then
        assertThat(result.status()).isEqualTo(PaymentStatus.UNDER_REVIEW);

        // Verifica no banco
        PaymentEntity entity = springRepository.findByProviderAndExternalId(
                command.provider(), command.externalId()
        ).orElseThrow();

        assertThat(entity.getStatus()).isEqualTo(PaymentStatus.UNDER_REVIEW);
        assertThat(entity.getAmount()).isEqualByComparingTo("15000.00");
    }

    @Test
    @DisplayName("Deve retornar duplicate=true para payment já existente (idempotência)")
    void shouldReturnDuplicateForExistingPayment() {
        // Given - Primeiro request
        var command = new ReceivePaymentCommand(
                "pagarme",
                "evt_pg_" + UUID.randomUUID(),
                new BigDecimal("500.00"),
                "BRL"
        );
        receivePaymentUseCase.execute(command);

        // When - Segundo request com mesmo provider + externalId
        ReceivePaymentResult result = receivePaymentUseCase.execute(command);

        // Then
        assertThat(result.duplicate()).isTrue();
        assertThat(result.status()).isEqualTo(PaymentStatus.CONFIRMED);

        // Verifica que só existe UM registro no banco
        long count = springRepository.countByProviderAndExternalId(command.provider(), command.externalId());
        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("Deve persistir payment em moeda diferente (USD) - cai em review por currency mismatch")
    void shouldPersistPaymentDifferentCurrency() {
        var command = new ReceivePaymentCommand(
                "stripe",
                "evt_usd_" + UUID.randomUUID(),
                new BigDecimal("100.00"),
                "USD"
        );

        ReceivePaymentResult result = receivePaymentUseCase.execute(command);

        assertThat(result.status()).isEqualTo(PaymentStatus.UNDER_REVIEW);

        PaymentEntity entity = springRepository.findByProviderAndExternalId(
                command.provider(), command.externalId()
        ).orElseThrow();

        assertThat(entity.getCurrency()).isEqualTo("USD");
        assertThat(entity.getStatus()).isEqualTo(PaymentStatus.UNDER_REVIEW);
    }
}