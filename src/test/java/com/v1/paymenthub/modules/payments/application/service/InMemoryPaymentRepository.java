package com.v1.paymenthub.modules.payments.application.service;

import com.v1.paymenthub.modules.payments.application.port.out.PaymentRepository;
import com.v1.paymenthub.modules.payments.domain.model.Payment;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Profile("test")
public class InMemoryPaymentRepository implements PaymentRepository {

    private final Map<String, Payment> store = new ConcurrentHashMap<>();

    @Override
    public Optional<Payment> findByProviderAndExternalId(String provider, String externalId) {
        return Optional.ofNullable(store.get(provider + ":" + externalId));
    }

    @Override
    public void save(Payment payment) {
        store.put(payment.getProvider() + ":" + payment.getExternalId(), payment);
    }
}