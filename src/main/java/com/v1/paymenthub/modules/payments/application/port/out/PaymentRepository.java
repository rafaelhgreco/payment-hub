package com.v1.paymenthub.modules.payments.application.port.out;

import com.v1.paymenthub.modules.payments.domain.model.Payment;

import java.util.Optional;

public interface PaymentRepository {

    Optional<Payment> findByProviderAndExternalId(String provider, String externalId);

    void save(Payment payment);
}