package com.v1.paymenthub.modules.payments.adapter.out.persistence;

import com.v1.paymenthub.modules.payments.domain.model.Payment;
import com.v1.paymenthub.modules.payments.domain.model.types.PaymentStatus;
import com.v1.paymenthub.sharedkernel.model.Money;
import com.v1.paymenthub.sharedkernel.model.PaymentId;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ObjectFactory;
import org.mapstruct.factory.Mappers;

import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

@Mapper
public interface PaymentPersistenceMapper {

    PaymentPersistenceMapper INSTANCE = Mappers.getMapper(PaymentPersistenceMapper.class);

    @Mapping(target = "id", source = "payment.id.value")
    @Mapping(target = "provider", source = "payment.provider")
    @Mapping(target = "externalId", source = "payment.externalId")
    @Mapping(target = "amount", source = "payment.money.amount")
    @Mapping(target = "currency", source = "payment.money.currency.currencyCode")
    @Mapping(target = "status", source = "payment.status")
    @Mapping(target = "receivedAt", source = "payment.receivedAt")
    @Mapping(target = "updatedAt", source = "payment.updatedAt")
    PaymentEntity toEntity(Payment payment);

    @Mapping(target = "provider", source = "entity.provider")
    @Mapping(target = "externalId", source = "entity.externalId")
    @Mapping(target = "money", expression = "java(new com.v1.paymenthub.sharedkernel.model.Money(entity.getAmount(), java.util.Currency.getInstance(entity.getCurrency())))")
    @Mapping(target = "status", source = "entity.status")
    @Mapping(target = "receivedAt", source = "entity.receivedAt")
    @Mapping(target = "updatedAt", source = "entity.updatedAt")
    Payment toDomain(PaymentEntity entity);

    @ObjectFactory
    default Payment createPayment(PaymentId id, String provider, String externalId, Money money,
                                  PaymentStatus status, Instant receivedAt, Instant updatedAt) {
        return Payment.restore(id, provider, externalId, money, status, receivedAt, updatedAt);
    }

    default PaymentId map(UUID value) {
        return new PaymentId(value);
    }
}