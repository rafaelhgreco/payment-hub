# Comunicação Entre Módulos

[← Voltar ao README](../../README.md)

> **Princípio fundamental**: **Anti-Corruption Layer (ACL) obrigatório em todas as fronteiras**. Módulos nunca compartilham modelos de domínio diretamente. Cada módulo é dono do seu modelo e expõe contratos estáveis via Portas.

---

## Visão Geral dos Padrões Permitidos

```mermaid
flowchart LR
    subgraph MOD_A["Módulo A (ex: payments)"]
        DOM_A["Domain Model A"]
        PORT_IN_A["PortIn<br/>UseCase + Command/Result"]
        PORT_OUT_A["PortOut<br/>Repository, EventPublisher"]
        ACL_A["ACL Mapper<br/>A → External"]
    end

    subgraph MOD_B["Módulo B (ex: providers)"]
        DOM_B["Domain Model B"]
        PORT_IN_B["PortIn<br/>UseCase + Command/Result"]
        PORT_OUT_B["PortOut<br/>Repository, EventPublisher"]
        ACL_B["ACL Mapper<br/>B → External"]
    end

    subgraph SHARED["Shared Kernel (MÍNIMO)"]
        SK["Money, PaymentId<br/>Enums técnicos apenas"]
    end

    PORT_IN_A --> DOM_A
    PORT_OUT_A --> DOM_A
    DOM_A -.->|Publica| EVENTS["Domain Events"]
    EVENTS -.->|Consome| PORT_IN_B
    ACL_A -->|Traduz| PORT_OUT_B
    ACL_B -->|Traduz| PORT_IN_A
    DOM_A --> SK
    DOM_B --> SK
```

| Padrão | Quando Usar | Implementação |
|--------|-------------|---------------|
| **Síncrono via PortIn** | Módulo A precisa executar caso de uso do Módulo B **agora** | A injeta `ModuleBUseCase` (interface) e chama `execute(command)`; ACL em A traduz `CommandA → CommandB` |
| **Assíncrono via Domain Events** | Módulo B reage a fato ocorrido em A; **eventual consistency** aceitável | A publica `DomainEvent` via `EventPublisher` (PortOut); B consome via Camel route → `ModuleBUseCase` |
| **Shared Kernel (read-only)** | Tipos primitivos universalmente estáveis | Apenas `Money`, `PaymentId`, enums técnicos (ex: `Currency`, `ProviderType`) em `com.v1.paymenthub.sharedkernel` |

---

## 1. Comunicação Síncrona (PortIn → PortIn)

### Regra: ACL no **Chamador** (Consumer-Driven)

```java
// Módulo A: Precisa notificar lojista (Módulo B: merchants)
package com.v1.paymenthub.modules.payments.application.service;

import com.v1.paymenthub.modules.payments.application.port.out.MerchantNotifier; // PortOut DEFINIDA EM A
import com.v1.paymenthub.modules.merchants.application.port.in.NotifyMerchantUseCase; // PortIn DE B
import com.v1.paymenthub.modules.merchants.application.port.in.NotifyMerchantCommand;

public class ReceivePaymentService implements ReceivePaymentUseCase {
    
    private final MerchantNotifier merchantNotifier; // Implementado em A, delega para B
    
    // ...
    
    private void notifyMerchant(Payment payment) {
        // ACL: traduz modelo de A para Command de B
        var command = NotifyMerchantCommand.from(payment); // Mapper em A
        merchantNotifier.notify(command);
    }
}
```

**Estrutura do ACL no Módulo A (chamador):**

```
modules/payments/
├── adapter/out/
│   └── http/
│       ├── MerchantNotifier.java              # ← PortOut DEFINIDA EM A (interface)
│       └── MerchantNotifierAdapter.java       # ← Implementa PortOut, chama B
└── application/
    └── mapper/
        └── MerchantNotifierMapper.java        # ← Traduz Payment → NotifyMerchantCommand
```

**Implementação do Adapter:**

```java
// modules/payments/adapter/out/http/MerchantNotifierAdapter.java
@Component
@RequiredArgsConstructor
public class MerchantNotifierAdapter implements MerchantNotifier {
    
    private final NotifyMerchantUseCase merchantUseCase; // PortIn do Módulo B
    private final MerchantNotifierMapper mapper;
    
    @Override
    public void notify(NotifyMerchantCommand command) {
        merchantUseCase.execute(command);
    }
}
```

### Checklist Síncrono

- [ ] Módulo A define **sua própria** `PortOut` (ex: `MerchantNotifier`) — **não importa** a `PortIn` de B diretamente no serviço
- [ ] Mapper/ACL fica em `adapter.out.http` (ou `mapper/`) do **módulo A**
- [ ] `PortIn` de B é injetada no **adapter de A**, não no service de domínio
- [ ] Timeout, retry, circuit breaker configurados no adapter de A (resilience é responsabilidade do chamador)

---

## 2. Comunicação Assíncrona (Domain Events)

### Regra: Evento é **fato passado**, imutável, versionado

```java
// modules/payments/domain/event/PaymentProcessedEvent.java
public record PaymentProcessedEvent(
    String eventId,           // UUID único do evento
    int version,              // Versão do schema (v1, v2...)
    Instant occurredAt,       // Quando o fato ocorreu
    String paymentId,         // ID do agregado (PaymentId.toString())
    String provider,
    String externalId,
    Money amount,
    PaymentStatus status
) {}
```

### Publicação (Módulo A - payments)

```java
// modules/payments/application/service/ReceivePaymentService.java
public ReceivePaymentResult execute(ReceivePaymentCommand command) {
    // ... lógica de negócio ...
    
    repository.save(payment);
    
    // Publica via PortOut - NÃO conhece Camel, RabbitMQ, etc.
    publisher.publish(PaymentProcessedEvent.from(payment));
    
    return new ReceivePaymentResult(payment.getId(), payment.getStatus(), false);
}
```

### Consumo (Módulo B - providers ou merchants)

**Rota Camel em `adapter.in.camel` do módulo consumidor:**

```java
// modules/merchants/adapter/in/camel/PaymentEventConsumerRoute.java
@Component
@RequiredArgsConstructor
public class PaymentEventConsumerRoute extends RouteBuilder {
    
    private final NotifyMerchantUseCase notifyMerchantUseCase;
    private final PaymentEventMapper mapper; // ACL: Event → Command
    
    @Override
    public void configure() {
        from("spring-rabbitmq:payment.events?exchange=payment.events&queue=merchants.notify&routingKey=payment.processed")
            .routeId("merchants-payment-processed-consumer")
            .unmarshal().json(JsonLibrary.Jackson, PaymentProcessedEvent.class)
            .process(exchange -> {
                PaymentProcessedEvent event = exchange.getIn().getBody(PaymentProcessedEvent.class);
                var command = mapper.toCommand(event);
                notifyMerchantUseCase.execute(command);
            })
            .onException(Exception.class)
                .handled(true)
                .maximumRedeliveries(3)
                .redeliveryDelay(5000)
                .deadLetterChannel("spring-rabbitmq:payment.events.dlq");
    }
}
```

**Mapper ACL no módulo consumidor:**

```java
// modules/merchants/adapter/in/camel/PaymentEventMapper.java
@Component
public class PaymentEventMapper {
    
    public NotifyMerchantCommand toCommand(PaymentProcessedEvent event) {
        return new NotifyMerchantCommand(
            event.paymentId(),
            event.provider(),
            event.amount(),
            event.status()
        );
    }
}
```

### Checklist Assíncrono

- [ ] Evento definido no **módulo publicador** (`domain/event/`)
- [ ] Evento é `record` imutável com `eventId`, `version`, `occurredAt`
- [ ] Publicação via `PortOut EventPublisher` (interface no módulo publicador)
- [ ] Consumo via rota Camel em `adapter.in.camel` do **módulo consumidor**
- [ ] Mapper ACL no consumidor traduz `Event → Command` da PortIn do consumidor
- [ ] DLQ, retry, idempotência configurados na rota de consumo
- [ ] **Outbox Pattern** (PH-9) para atomicidade banco + broker

---

## 3. Shared Kernel (O Mínimo Absoluto)

### O que PODE estar no Shared Kernel

```
com.v1.paymenthub.sharedkernel/
├── model/
│   ├── Money.java              # Value object universal
│   └── PaymentId.java          # Identificador universal
├── enum/
│   ├── Currency.java           # ISO 4217
│   ├── ProviderType.java       # A, B, C (extensível)
│   └── PaymentStatus.java      # RECEIVED, CONFIRMED, etc.
└── exception/
    └── DomainException.java    # Base para exceções de domínio
```

### Regras do Shared Kernel

| Regra | Descrição |
|-------|-----------|
| **Somente leitura** | Módulos **nunca** modificam classes do shared kernel |
| **Zero dependências** | Shared kernel não importa de nenhum módulo |
| **Versionamento** | Mudanças quebram todos os módulos → **evitar ao máximo** |
| **Apenas primitivos do domínio** | Nada de entidades, agregados, policies, events |

### Como Referenciar

```xml
<!-- pom.xml de cada módulo (se multi-módulo Maven) ou do projeto único -->
<dependency>
    <groupId>com.v1.paymenthub</groupId>
    <artifactId>payment-hub-sharedkernel</artifactId>
    <version>${project.version}</version>
</dependency>
```

> **Nota**: No monolito modular atual (single Maven module), o shared kernel é apenas um package `com.v1.paymenthub.sharedkernel` em `src/main/java`. A extração para artifact separado acontecerá quando houver múltiplos deployables.

---

## Resumo: O Que É Proibido

| Prática Proibida | Alternativa Correta |
|------------------|---------------------|
| `import com.v1.paymenthub.modules.merchants.domain.model.Merchant` em payments | Definir `MerchantNotifier` (PortOut) em payments; ACL traduz |
| Módulo B chamar `PaymentRepository` do módulo A | Módulo A publica `PaymentProcessedEvent`; B consome |
| Shared kernel conter `Payment` ou `PaymentReviewPolicy` | Manter no módulo dono (payments); expor via PortOut/Event |
| Service de A injetar `NotifyMerchantUseCase` de B diretamente | Injetar `MerchantNotifier` (PortOut de A); adapter delega para B |
| Domain event sem `version` e `eventId` | Sempre incluir metadados de versionamento e rastreabilidade |

---

## Validação ArchUnit (Build Failure)

```java
@ArchTest
static final ArchRule modulesDoNotDependOnEachOthersDomain =
    noClasses().that().resideInAPackage("..modules..")
        .should().dependOnClassesThat()
        .resideInAPackage("..modules..domain..")
        .andShould().notBeInSameModule(); // Custom predicate

@ArchTest
static final ArchRule sharedKernelHasNoDependencies =
    noClasses().that().resideInAPackage("..sharedkernel..")
        .should().dependOnClassesThat()
        .resideInAPackage("..modules..");
```