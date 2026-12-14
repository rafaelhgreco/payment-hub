package com.v1.paymenthub.modules.payments.adapter.out.persistence;

import com.v1.paymenthub.modules.payments.application.port.out.PaymentRepository;
import com.v1.paymenthub.modules.payments.domain.model.Payment;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaPaymentRepositoryAdapter implements PaymentRepository {

    private final SpringDataPaymentRepository springRepository;
    private final PaymentPersistenceMapper mapper;

    public JpaPaymentRepositoryAdapter(SpringDataPaymentRepository springRepository, PaymentPersistenceMapper mapper) {
        this.springRepository = springRepository;
        this.mapper = mapper;
    }

    @Override
    public Optional<Payment> findByProviderAndExternalId(String provider, String externalId) {
        return springRepository.findByProviderAndExternalId(provider, externalId)
                .map(mapper::toDomain);
    }

    @Override
    public void save(Payment payment) {
        PaymentEntity entity = mapper.toEntity(payment);
        springRepository.save(entity);
    }
}