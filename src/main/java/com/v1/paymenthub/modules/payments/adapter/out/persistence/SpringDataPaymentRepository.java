package com.v1.paymenthub.modules.payments.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface SpringDataPaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    Optional<PaymentEntity> findByProviderAndExternalId(String provider, String externalId);

    long countByProviderAndExternalId(String provider, String externalId);
}