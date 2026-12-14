# Estrutura Modular Hexagonal

[← Voltar ao README](../../README.md)

> **Regra única de estrutura**: todo código de negócio vive em `src/modules/<modulo>/` seguindo o padrão hexagonal interno. Infraestrutura cross-cutting (health, metrics, config global) fica **fora** de `modules/`.

---

## Árvore de Diretórios Obrigatória

```
src/
├── main/
│   ├── java/
│   │   └── com.v1.paymenthub/
│   │       ├── modules/                    # ← Módulos de negócio (bounded contexts)
│   │       │   └── <modulo-kebab-case>/    # Ex: payments, providers, merchants
│   │       │       ├── adapter/
│   │       │       │   ├── in/             # Controllers, Consumers, Entrypoints
│   │       │       │   │   ├── web/        # Spring MVC @RestController
│   │       │       │   │   ├── camel/      # Rotas Camel de entrada
│   │       │       │   │   └── cli/        # Comandos CLI (se houver)
│   │       │       │   └── out/            # Implementações de portas de saída
│   │       │       │       ├── persistence/   # JPA Entities, Spring Data, Mappers
│   │       │       │       ├── messaging/     # Camel publishers, consumers
│   │       │       │       └── http/          # Clientes HTTP externos
│   │       │       ├── application/
│   │       │       │   ├── port/
│   │       │       │   │   ├── in/         # UseCase interfaces, Command, Result
│   │       │       │   │   └── out/        # Repository, EventPublisher, Notifier interfaces
│   │       │       │   ├── use-case/       # Implementações de UseCase (opcional, se não for service)
│   │       │       │   └── service/        # Serviços de aplicação / orquestração
│   │       │       └── domain/
│   │       │           ├── model/          # Entidades, Value Objects, Enums
│   │       │           ├── policy/         # Políticas de negócio (Strategy)
│   │       │           ├── event/          # Domain Events publicados pelo módulo
│   │       │           └── exception/      # Exceções de domínio (herdam DomainException)
│   │       │
│   │       ├── infra/                      # ← Infraestrutura cross-cutting (NÃO é módulo)
│   │       │   ├── health/                 # HealthController, indicators
│   │       │   ├── metrics/                # Micrometer, Prometheus config
│   │       │   ├── security/               # Spring Security config
│   │       │   └── config/                 # @Configuration global (wiring de módulos)
│   │       │
│   │       └── PaymenthubApplication.java  # @SpringBootApplication
│   │
│   └── resources/
│       ├── application.yaml
│       └── db/migration/                   # Flyway migrations (globais ou por módulo)
│
└── test/                                   # Espelha src/main
    └── java/com/v1/paymenthub/
        ├── modules/<modulo>/
        └── infra/
```

---

## Regras de Nomenclatura

| Elemento | Convenção | Exemplo |
|----------|-----------|---------|
| **Nome do módulo** | `kebab-case`, substantivo no plural | `payments`, `payment-providers`, `merchants` |
| **Package base** | `com.v1.paymenthub.modules.<modulo>` | `com.v1.paymenthub.modules.payments` |
| **Porta de entrada** | `<Verbo><Substantivo>UseCase` | `ReceivePaymentUseCase` |
| **Comando** | `<Verbo><Substantivo>Command` (record) | `ReceivePaymentCommand` |
| **Resultado** | `<Verbo><Substantivo>Result` (record) | `ReceivePaymentResult` |
| **Porta de saída persistência** | `<Agregado>Repository` | `PaymentRepository` |
| **Porta de saída mensageria** | `<Agregado>EventPublisher` | `PaymentEventPublisher` |
| **Porta de saída HTTP** | `<Destino>Notifier` ou `<Destino>Client` | `MerchantNotifier` |
| **Serviço de aplicação** | `<Caso de uso sem sufixo>Service` | `ReceivePaymentService` |
| **Entidade de domínio** | Substantivo singular | `Payment` |
| **Value Object** | Substantivo, `record` | `Money`, `PaymentId` |
| **Enum de domínio** | Substantivo singular | `PaymentStatus` |
| **Política** | `<Substantivo><Regra>Policy` | `PaymentReviewPolicy` |
| **Evento de domínio** | `<Substantivo><Particípio>Event` | `PaymentProcessedEvent` |
| **Exceção de domínio** | `<Problema>Exception` | `InvalidPaymentException` |
| **Controller** | `<Recurso>Controller` | `PaymentWebhookController` |
| **DTO HTTP** | `<Nome>Request` / `<Nome>Response` (records) | `ProviderAWebhookRequest` |
| **Payload provedor** | `Provider<X>Payload` | `ProviderAPayload` |
| **Mapper provedor→command** | `Provider<X>CommandMapper` | `ProviderACommandMapper` |
| **Rota Camel entrada** | `<Assunto><Direção>Route` | `ProviderAInboundRoute` |
| **Entidade JPA** | `<Agregado>Entity` | `PaymentEntity` |
| **Spring Data Repository** | `SpringData<Agregado>Repository` | `SpringDataPaymentRepository` |
| **Adapter saída** | `<Tecnologia><Porta>Adapter` | `JpaPaymentRepositoryAdapter` |
| **Mapper persistência** | `<Agregado>PersistenceMapper` | `PaymentPersistenceMapper` |
| **Config do módulo** | `<Modulo>Config` | `PaymentsConfig` |

---

## Regras de Dependência (Validadas por ArchUnit)

```mermaid
flowchart BT
    DOM["domain<br/>Java puro"]
    APP["application<br/>portas e serviços"]
    AIN["adapter.in<br/>web, camel, cli"]
    AOUT["adapter.out<br/>persistence, messaging, http"]
    CFG["<Modulo>Config<br/>wiring do módulo"]

    APP --> DOM
    AIN --> APP
    AOUT --> APP
    CFG -.-> AIN
    CFG -.-> AOUT
    CFG -.-> APP
```

### Tabela de Dependências Permitidas

| Origem (linha) → Destino (coluna) | `domain` | `application` | `adapter.in` | `adapter.out` | `<Modulo>Config` | Frameworks (Spring, Camel, JPA) |
|-----------------------------------|:--------:|:-------------:|:------------:|:-------------:|:----------------:|:------------------------------:|
| **domain**                        |    ✓     |      não      |     não      |     não       |       não        |              não               |
| **application**                   |    ✓     |      ✓        |     não      |     não       |       não        |              não               |
| **adapter.in**                    |    ✓     |      ✓        |     ✓        |     não       |       não        |              ✓                 |
| **adapter.out**                   |    ✓     |      ✓        |     não      |     ✓         |       não        |              ✓                 |
| **<Modulo>Config**                |    ✓     |      ✓        |     ✓        |     ✓         |       ✓          |              ✓                 |

---

## Proibições Estritas (Build Failure no ArchUnit)

1. **Nenhum import entre módulos**: `modules.pagamentos.*` **nunca** importa `modules.provedores.*`
2. **Domain não conhece frameworks**: Zero imports de `org.springframework`, `jakarta`, `org.apache.camel`, `org.mapstruct` em `domain/` e `application/`
3. **Adapters não dependem entre si**: `adapter.in` não importa `adapter.out` e vice-versa
4. **Config global não vaza em módulos**: `infra.config.*` não é importado por `modules.*`
5. **Health/Metrics/Security são infra**: Ficam em `infra/`, não em `modules/`

---

## Configuração do Módulo (`<Modulo>Config.java`)

Cada módulo tem **sua própria** classe de configuração que faz o wiring interno:

```java
package com.v1.paymenthub.modules.payments.config;

import com.v1.paymenthub.modules.payments.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.modules.payments.application.service.ReceivePaymentService;
import com.v1.paymenthub.modules.payments.application.port.out.PaymentRepository;
import com.v1.paymenthub.modules.payments.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.modules.payments.adapter.out.persistence.JpaPaymentRepositoryAdapter;
import com.v1.paymenthub.modules.payments.adapter.out.messaging.CamelPaymentEventPublisherAdapter;
import com.v1.paymenthub.modules.payments.domain.policy.PaymentReviewPolicy;
import com.v1.paymenthub.modules.payments.domain.model.Money;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.time.Clock;

@Configuration
public class PaymentsConfig {

    @Bean
    PaymentRepository paymentRepository(JpaPaymentRepositoryAdapter adapter) {
        return adapter;
    }

    @Bean
    PaymentEventPublisher paymentEventPublisher(CamelPaymentEventPublisherAdapter adapter) {
        return adapter;
    }

    @Bean
    PaymentReviewPolicy paymentReviewPolicy() {
        return new PaymentReviewPolicy(Money.of(new BigDecimal("10000.00"), "BRL"));
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ReceivePaymentUseCase receivePaymentUseCase(
            PaymentRepository repository,
            PaymentEventPublisher publisher,
            PaymentReviewPolicy reviewPolicy,
            Clock clock) {
        return new ReceivePaymentService(repository, publisher, reviewPolicy, clock);
    }
}
```

**A config global** (`infra/config/PaymentHubConfig.java`) **apenas importa** os `<Modulo>Config` via `@Import` ou component-scan por módulo.

---

## Migração do Código Existente

O código atual em `com.v1.paymenthub.*` (flat) será migrado para `modules/payments/` via demanda dedicada (`PH-10-modular-migration`). Até lá, convive como **módulo legado** sob as mesmas regras de dependência.