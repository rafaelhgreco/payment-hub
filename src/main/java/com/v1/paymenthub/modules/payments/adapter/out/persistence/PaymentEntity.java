package com.v1.paymenthub.modules.payments.adapter.out.persistence;

import com.v1.paymenthub.modules.payments.domain.model.types.PaymentStatus;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;

@Entity
@Table(name = "payments", uniqueConstraints = @UniqueConstraint(columnNames = {"provider", "external_id"}))
public class PaymentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "provider", nullable = false)
    private String provider;

    @Column(name = "external_id", nullable = false)
    private String externalId;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private PaymentStatus status;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // JPA requires no-arg constructor
    protected PaymentEntity() {}

    public PaymentEntity(UUID id, String provider, String externalId, BigDecimal amount, String currency,
                         PaymentStatus status, Instant receivedAt, Instant updatedAt) {
        this.id = id;
        this.provider = provider;
        this.externalId = externalId;
        this.amount = amount;
        this.currency = currency;
        this.status = status;
        this.receivedAt = receivedAt;
        this.updatedAt = updatedAt;
    }

    // Getters
    public UUID getId() { return id; }
    public String getProvider() { return provider; }
    public String getExternalId() { return externalId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public PaymentStatus getStatus() { return status; }
    public Instant getReceivedAt() { return receivedAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    // Setters for JPA
    public void setStatus(PaymentStatus status) { this.status = status; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}