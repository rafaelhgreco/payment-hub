package com.v1.paymenthub.support;

import com.v1.paymenthub.application.port.out.PaymentRepository;
import com.v1.paymenthub.domain.model.Payment;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class InMemoryPaymentRepository implements PaymentRepository {
    private final Map<String, Payment> store = new HashMap<>();

    @Override
    public Optional<Payment> findByProviderAndExternalId(String provider, String externalId) {
        return Optional.ofNullable(store.get(key(provider, externalId)));
    }
    @Override
    public void save(Payment payment) {
        store.put(key(payment.getProvider(), payment.getExternalId()), payment);
    }

    public int count() {
        return store.size();
    }

    private static String key(String provider, String externalId) {
        return provider + "::" + externalId;
    }
}
