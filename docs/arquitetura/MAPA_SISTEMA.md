# Mapa do sistema

[← Voltar ao README](../../README.md)

Legenda dos diagramas: 🟦 core (módulo payments), 🟨 planejado (outros módulos), 🟩 infra cross-cutting, ⬜ infraestrutura externa.

> **Nota**: O diagrama abaixo reflete o **estado alvo** (modular). O código atual (PH-1 a PH-9) está em estrutura flat legada em `com.v1.paymenthub.*` e será migrado para `modules/payments/` na PH-10.

---

## Visão Geral Modular (Estado Alvo)

```mermaid
flowchart LR
    subgraph providers["Provedores de pagamento"]
        PA["Provedor A<br/>webhook HTTP"]
        PB["Provedor B<br/>CSV via SFTP"]
        PC["Provedor C<br/>mensagem em fila"]
    end

    subgraph app["Payment Hub (Spring Boot)"]
        subgraph MOD_PAY["🟦 Módulo: payments"]
            subgraph PAY_IN["adapter.in"]
                WEB["PaymentWebhookController<br/>POST /webhooks/payments"]
                R1["ProviderAInboundRoute<br/>SFTP + CSV"]
                R2["ProviderBInboundRoute<br/>fila"]
            end
            subgraph PAY_CORE["core (hexágono)"]
                UC(["ReceivePaymentUseCase"])
                SVC["ReceivePaymentService"]
                DOM["Domain<br/>Payment, Money, PaymentStatus"]
                POL["PaymentReviewPolicy"]
            end
            subgraph PAY_OUT["adapter.out"]
                JPA["JpaPaymentRepositoryAdapter<br/>+ MapStruct"]
                PUB["CamelPaymentEventPublisherAdapter"]
                MNT["MerchantNotifierAdapter<br/>(ACL → merchants)"]
            end
        end

        subgraph MOD_MER["🟨 Módulo: merchants (futuro)"]
            MER_IN["NotifyMerchantUseCase"]
            MER_DOM["Merchant, NotificationPreference"]
            MER_OUT["MerchantRepository, ExternalApiClient"]
        end

        subgraph INFRA["🟩 Infra cross-cutting"]
            HLTH["HealthController<br/>/health, /actuator"]
            METR["Micrometer + Prometheus"]
            SEC["Spring Security"]
            CFG["PaymentHubConfig<br/>@Import PaymentsConfig, MerchantsConfig"]
        end
    end

    subgraph ext["Infraestrutura Externa"]
        PG[("PostgreSQL")]
        MQ[["RabbitMQ"]]
        MAPI["API do Lojista"]
    end

    %% Entradas
    PA --> WEB
    PB --> R1
    PC --> MQ
    MQ --> R2
    
    %% Fluxo dentro de payments
    WEB --> UC
    R1 --> UC
    R2 --> UC
    UC --> SVC
    SVC --> DOM
    SVC --> POL
    SVC --> JPA
    SVC --> PUB
    SVC -.-> MNT
    
    %% Saídas
    JPA --> PG
    PUB --> MQ
    MNT -.->|ACL: MerchantNotifier → NotifyMerchantCommand| MER_IN
    MER_OUT -.-> MAPI
    
    %% Infra
    HLTH -.-> PG
    HLTH -.-> MQ
    METR -.-> PG
    METR -.-> MQ

    classDef pay fill:#dbeafe,stroke:#1e40af,color:#111;
    classDef mer fill:#fff7e0,stroke:#b7791f,color:#111,stroke-dasharray:5 4;
    classDef inf fill:#e8f5e9,stroke:#2e7d32,color:#111;
    classDef ext fill:#eeeeee,stroke:#555555,color:#111;
    class WEB,R1,R2,UC,SVC,DOM,POL,JPA,PUB,MNT pay;
    class MER_IN,MER_DOM,MER_OUT mer;
    class HLTH,METR,SEC,CFG inf;
    class PG,MQ,MAPI ext;
```

---

## Comunicação Entre Módulos (ACL + Domain Events)

```mermaid
flowchart LR
    subgraph PAY["payments (publicador)"]
        PAY_SVC["ReceivePaymentService"]
        PAY_PORT_OUT["PaymentEventPublisher<br/>(PortOut)"]
        PAY_ADAP["CamelPaymentEventPublisherAdapter"]
    end

    subgraph BROKER["RabbitMQ"]
        EXC["payment.events (topic)"]
        Q_MER["queue: merchants.notify"]
        DLQ["queue: merchants.dlq"]
    end

    subgraph MER["merchants (consumidor)"]
        MER_ROUTE["PaymentEventConsumerRoute<br/>(adapter.in.camel)"]
        MER_MAP["PaymentEventMapper<br/>(ACL: Event → Command)"]
        MER_UC["NotifyMerchantUseCase"]
    end

    PAY_SVC -->|publish(event)| PAY_PORT_OUT
    PAY_PORT_OUT -->|implementa| PAY_ADAP
    PAY_ADAP -->|send| EXC
    EXC -->|route| Q_MER
    Q_MER -->|consume| MER_ROUTE
    MER_ROUTE -->|unmarshal + map| MER_MAP
    MER_MAP -->|NotifyMerchantCommand| MER_UC
    MER_ROUTE -.->|retry 3x / 5s| DLQ

    classDef pub fill:#dbeafe,stroke:#1e40af,color:#111;
    classDef sub fill:#fff3e0,stroke:#e65100,color:#111;
    classDef mq fill:#e8f5e9,stroke:#2e7d32,color:#111;
    class PAY_SVC,PAY_PORT_OUT,PAY_ADAP pub;
    class MER_ROUTE,MER_MAP,MER_UC sub;
    class EXC,Q_MER,DLQ mq;
```

---

## O Hexágono do Módulo `payments` (Detalhado)

Este desenho mostra o **fluxo da chamada** em tempo de execução dentro do módulo. Nas portas de saída a **dependência de código** aponta no sentido oposto (o adaptador implementa a interface que o core define).

```mermaid
flowchart LR
    subgraph driving["Lado que dirige (entrada)"]
        HTTP["HTTP<br/>PaymentWebhookController"]
        CSFTP["Camel<br/>ProviderAInboundRoute"]
        CQ["Camel<br/>ProviderBInboundRoute"]
        TST["Testes"]
    end

    subgraph hex["Hexágono: payments"]
        PIN(["Porta de entrada<br/>ReceivePaymentUseCase"])
        CMD["ReceivePaymentCommand"]
        RES["ReceivePaymentResult"]
        SVC["ReceivePaymentService"]
        DOM["Domínio<br/>Payment, Money,<br/>PaymentStatus, PaymentReviewPolicy"]
        PO1(["Porta de saída<br/>PaymentRepository"])
        PO2(["Porta de saída<br/>PaymentEventPublisher"])
        PO3(["Porta de saída<br/>MerchantNotifier"])
    end

    subgraph driven["Lado dirigido (saída)"]
        AJPA["JpaPaymentRepositoryAdapter<br/>(adapter.out.persistence)"]
        ACAM["CamelPaymentEventPublisherAdapter<br/>(adapter.out.messaging)"]
        AHTTP["MerchantNotifierAdapter<br/>(adapter.out.http + ACL)"]
    end

    subgraph ext["Mundo externo / Outros módulos"]
        PG[("PostgreSQL")]
        MQ[["RabbitMQ"]]
        MER["merchants Module<br/>(via NotifyMerchantUseCase)"]
    end

    HTTP --> PIN
    CSFTP --> PIN
    CQ --> PIN
    TST --> PIN
    PIN --> SVC
    SVC --> DOM
    SVC --> PO1
    SVC --> PO2
    SVC -.-> PO3
    PO1 --> AJPA
    PO2 --> ACAM
    PO3 -.-> AHTTP
    AJPA --> PG
    ACAM --> MQ
    AHTTP -.->|ACL translate| MER

    classDef core fill:#dbeafe,stroke:#1e40af,color:#111;
    classDef planned fill:#fff7e0,stroke:#b7791f,color:#111,stroke-dasharray:5 4;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    classDef extmod fill:#fce4ec,stroke:#c2185b,color:#111;
    class PIN,CMD,RES,SVC,DOM,PO1,PO2,PO3 core;
    class HTTP,CSFTP,CQ,AJPA,ACAM,AHTTP planned;
    class PG,MQ infra;
    class MER extmod;
```

---

## Regra de Dependência (Modular)

As setas mostram **quem importa quem**. Tudo aponta para o domínio **dentro do mesmo módulo**. **Nenhuma seta entre módulos.**

```mermaid
flowchart BT
    subgraph PAY["modules.payments"]
        PAY_DOM["domain<br/>Java puro"]
        PAY_APP["application<br/>portas e serviços"]
        PAY_AIN["adapter.in<br/>web, camel"]
        PAY_AOUT["adapter.out<br/>persistence, messaging, http"]
        PAY_CFG["PaymentsConfig<br/>wiring do módulo"]
    end

    subgraph MER["modules.merchants (futuro)"]
        MER_DOM["domain"]
        MER_APP["application"]
        MER_AIN["adapter.in"]
        MER_AOUT["adapter.out"]
        MER_CFG["MerchantsConfig"]
    end

    subgraph INFRA["infra"]
        INFRA_CFG["PaymentHubConfig"]
        INFRA_HLTH["health, metrics, security"]
    end

    subgraph SK["sharedkernel (read-only)"]
        SK_MODEL["Money, PaymentId"]
        SK_ENUM["Currency, ProviderType, PaymentStatus"]
    end

    PAY_APP --> PAY_DOM
    PAY_AIN --> PAY_APP
    PAY_AOUT --> PAY_APP
    PAY_CFG -.-> PAY_AIN
    PAY_CFG -.-> PAY_AOUT
    PAY_CFG -.-> PAY_APP
    PAY_DOM --> SK_MODEL
    PAY_DOM --> SK_ENUM

    MER_APP --> MER_DOM
    MER_AIN --> MER_APP
    MER_AOUT --> MER_APP
    MER_CFG -.-> MER_AIN
    MER_CFG -.-> MER_AOUT
    MER_CFG -.-> MER_APP
    MER_DOM --> SK_MODEL
    MER_DOM --> SK_ENUM

    INFRA_CFG -.-> PAY_CFG
    INFRA_CFG -.-> MER_CFG
    INFRA_HLTH -.-> PAY_AOUT
    INFRA_HLTH -.-> MER_AOUT

    classDef pay fill:#dbeafe,stroke:#1e40af,color:#111;
    classDef mer fill:#fff7e0,stroke:#b7791f,color:#111,stroke-dasharray:5 4;
    classDef inf fill:#e8f5e9,stroke:#2e7d32,color:#111;
    classDef sk fill:#f3e5f5,stroke:#7b1fa2,color:#111;
    class PAY_DOM,PAY_APP,PAY_AIN,PAY_AOUT,PAY_CFG pay;
    class MER_DOM,MER_APP,MER_AIN,MER_AOUT,MER_CFG mer;
    class INFRA_CFG,INFRA_HLTH inf;
    class SK_MODEL,SK_ENUM sk;
```

### Tabela de Dependências (Modular)

| Quem (linha) importa... | `payments.domain` | `payments.application` | `payments.adapter` | `merchants.*` | `infra.*` | `sharedkernel` | Frameworks |
|---|:---:|:---:|:---:|:---:|:---:|:---:|:---:|
| `payments.domain` | ✓ | não | não | **não** | não | ✓ (ro) | não |
| `payments.application` | ✓ | ✓ | não | **não** | não | ✓ (ro) | não |
| `payments.adapter.in` | ✓ | ✓ | ✓ | **não** | não | ✓ | ✓ |
| `payments.adapter.out` | ✓ | ✓ | ✓ | **não** | não | ✓ | ✓ |
| `payments.PaymentsConfig` | ✓ | ✓ | ✓ | **não** | não | ✓ | ✓ |
| `merchants.*` | **não** | **não** | **não** | ✓ (interno) | não | ✓ (ro) | ✓ |
| `infra.*` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |

> **Proibido (ArchUnit build failure)**: Qualquer `modules.A.*` importando `modules.B.*`.

---

## Onde cada tecnologia vive (Atualizado)

| Tecnologia | Papel | Módulo / Package | Conversa com o core por | Não aparece em |
|---|---|---|---|---|
| HTTP (Spring MVC) | Recebe webhooks | `modules.payments.adapter.in.web` | `ReceivePaymentUseCase` | `domain`, `application` |
| Apache Camel (entrada) | Rotas SFTP/fila → Command | `modules.payments.adapter.in.camel` | `ReceivePaymentUseCase` | `domain`, `application` |
| Apache Camel (saída) | Publica eventos, retry, DLQ | `modules.payments.adapter.out.messaging` | `PaymentEventPublisher` | `domain`, `application` |
| JPA e Hibernate | Persistência | `modules.payments.adapter.out.persistence` | `PaymentRepository` | `domain`, `application` |
| MapStruct | Entidade ↔ Domínio, Payload → Command | adaptadores (in/out) | — | `domain`, `application` |
| Bean Validation | Validação de borda (payloads) | `adapter.in` | — | `domain` |
| Flyway | Evolução do schema | `src/main/resources/db/migration` | — | — |
| PostgreSQL | Banco de dados | infraestrutura | via JPA | — |
| RabbitMQ | Broker | infraestrutura | via Camel (`spring-rabbitmq:`) | — |
| Spring Security | Autenticação/Autorização | `infra/security` | — | `modules.*` |
| Micrometer/Prometheus | Métricas | `infra/metrics` | — | `modules.*` |

---

## Mapa de Classes do Core (Módulo `payments`)

As classes da PH-1 e como se conectam. Os fakes de teste implementam as portas de saída. Na PH-2 e PH-4 as implementações reais (JPA e Camel) entram no lugar deles.

```mermaid
flowchart TD
    CALLER["Quem chama<br/>(testes hoje, adapters depois)"]

    subgraph application
        UCI(["ReceivePaymentUseCase<br/>porta de entrada"])
        CMD["ReceivePaymentCommand"]
        RES["ReceivePaymentResult"]
        SVC["ReceivePaymentService"]
        REPO(["PaymentRepository<br/>porta de saída"])
        PUB(["PaymentEventPublisher<br/>porta de saída"])
        MNT(["MerchantNotifier<br/>porta de saída"])
    end

    subgraph domain
        PAY["Payment"]
        MON["Money"]
        PID["PaymentId"]
        STA["PaymentStatus"]
        POL["PaymentReviewPolicy"]
        EVT["PaymentProcessedEvent"]
        EXC["DomainException<br/>e filhas"]
    end

    FAKES["Fakes de teste<br/>InMemoryPaymentRepository<br/>RecordingPaymentEventPublisher"]

    CALLER --> UCI
    CALLER -.-> CMD
    SVC -.->|implementa| UCI
    SVC --> REPO
    SVC --> PUB
    SVC -.-> MNT
    SVC --> PAY
    SVC --> POL
    SVC --> EVT
    SVC -.-> RES
    PAY --> MON
    PAY --> PID
    PAY --> STA
    PAY -.-> EXC
    MON -.-> EXC
    FAKES -.->|implementam| REPO
    FAKES -.->|implementam| PUB

    classDef core fill:#dbeafe,stroke:#1e40af,color:#111;
    classDef fake fill:#eeeeee,stroke:#555555,color:#111;
    class UCI,CMD,RES,SVC,REPO,PUB,MNT,PAY,MON,PID,STA,POL,EVT,EXC core;
    class FAKES,CALLER fake;
```

---

## Migração do Código Legado (PH-10)

| Atual (Flat) | Destino (Modular) | Status |
|---|---|---|
| `com.v1.paymenthub.domain.*` | `com.v1.paymenthub.modules.payments.domain.*` | 🔜 PH-10 |
| `com.v1.paymenthub.application.*` | `com.v1.paymenthub.modules.payments.application.*` | 🔜 PH-10 |
| `com.v1.paymenthub.adapter.in.web.HealthController` | `com.v1.paymenthub.infra.health.HealthController` | 🔜 PH-10 |
| `com.v1.paymenthub.adapter.in.web.*` (webhooks) | `com.v1.paymenthub.modules.payments.adapter.in.web.*` | 🔜 PH-10 |
| `com.v1.paymenthub.adapter.out.*` | `com.v1.paymenthub.modules.payments.adapter.out.*` | 🔜 PH-10 |
| `com.v1.paymenthub.config.AppConfig` | `com.v1.paymenthub.modules.payments.config.PaymentsConfig` + `infra.config.PaymentHubConfig` | 🔜 PH-10 |
| `com.v1.paymenthub.sharedkernel.*` (novo) | `com.v1.paymenthub.sharedkernel.*` | 🔜 PH-10 |