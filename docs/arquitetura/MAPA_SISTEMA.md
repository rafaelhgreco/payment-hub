# Mapa do sistema

[← Voltar ao README](../../README.md)

Legenda dos diagramas: 🟦 core (PH-1), 🟨 planejado (borda tracejada), ⬜ infraestrutura.

## Visão geral

Os três provedores entram por canais diferentes, passam por adaptadores de entrada e chegam ao core pela mesma porta. O core fala com PostgreSQL, RabbitMQ e a API do lojista só por portas de saída.

```mermaid
flowchart LR
    subgraph providers["Provedores de pagamento"]
        PA["Provedor A<br/>webhook HTTP"]
        PB["Provedor B<br/>CSV via SFTP"]
        PC["Provedor C<br/>mensagem em fila"]
    end

    subgraph app["Payment Hub (Spring Boot)"]
        subgraph inad["Adaptadores de entrada"]
            WEB["REST controller<br/>POST /webhooks/provider"]
            R1["Rota Camel<br/>SFTP + CSV"]
            R2["Rota Camel<br/>fila"]
        end
        subgraph core["Core (hexágono)"]
            UC(["ReceivePaymentUseCase"])
            SVC["ReceivePaymentService"]
            DOM["Domínio<br/>Payment, Money, PaymentStatus"]
        end
        subgraph outad["Adaptadores de saída"]
            JPA["JPA + MapStruct"]
            PUB["Publisher Camel"]
            HTTPC["Cliente HTTP"]
        end
    end

    subgraph infra["Infraestrutura"]
        PG[("PostgreSQL")]
        MQ[["RabbitMQ"]]
        MAPI["API do lojista"]
    end

    PA --> WEB
    PB --> R1
    PC --> MQ
    MQ --> R2
    WEB --> UC
    R1 --> UC
    R2 --> UC
    UC --> SVC
    SVC --> DOM
    SVC --> JPA
    SVC --> PUB
    SVC -.-> HTTPC
    JPA --> PG
    PUB --> MQ
    HTTPC -.-> MAPI

    classDef core fill:#dbeafe,stroke:#1e40af,color:#111;
    classDef planned fill:#fff7e0,stroke:#b7791f,color:#111,stroke-dasharray:5 4;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class UC,SVC,DOM core;
    class WEB,R1,R2,JPA,PUB,HTTPC planned;
    class PG,MQ,MAPI infra;
```

## O hexágono: portas e adaptadores

Este desenho mostra o **fluxo da chamada** em tempo de execução. Atenção: nas portas de saída a **dependência de código** aponta no sentido oposto. O adaptador implementa a interface que o core define (ver [Regra de dependência](#regra-de-dependência)).

```mermaid
flowchart LR
    subgraph driving["Lado que dirige (entrada)"]
        HTTP["HTTP<br/>WebhookController"]
        CSFTP["Camel<br/>rota SFTP"]
        CQ["Camel<br/>rota fila"]
        TST["Testes"]
    end

    subgraph hex["Hexágono"]
        PIN(["Porta de entrada<br/>ReceivePaymentUseCase"])
        SVC["ReceivePaymentService"]
        DOM["Domínio<br/>Payment, Money,<br/>PaymentStatus, PaymentReviewPolicy"]
        PO1(["Porta de saída<br/>PaymentRepository"])
        PO2(["Porta de saída<br/>PaymentEventPublisher"])
        PO3(["Porta de saída<br/>MerchantNotifier"])
    end

    subgraph driven["Lado dirigido (saída)"]
        AJPA["Adapter JPA"]
        ACAM["Adapter Camel"]
        AHTTP["Adapter HTTP"]
    end

    subgraph ext["Mundo externo"]
        PG[("PostgreSQL")]
        MQ[["RabbitMQ"]]
        API["API do lojista"]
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
    AHTTP -.-> API

    classDef core fill:#dbeafe,stroke:#1e40af,color:#111;
    classDef planned fill:#fff7e0,stroke:#b7791f,color:#111,stroke-dasharray:5 4;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class PIN,SVC,DOM,PO1,PO2 core;
    class PO3,HTTP,CSFTP,CQ,AJPA,ACAM,AHTTP planned;
    class PG,MQ,API infra;
```

## Regra de dependência

As setas mostram **quem importa quem**. Tudo aponta para o domínio.

```mermaid
flowchart BT
    DOM["domain<br/>Java puro"]
    APP["application<br/>portas e serviços"]
    AIN["adapter.in<br/>web, camel"]
    AOUT["adapter.out<br/>persistence, messaging, http"]
    CFG["config<br/>wiring dos beans"]

    APP --> DOM
    AIN --> APP
    AOUT --> APP
    CFG -.-> AIN
    CFG -.-> AOUT
    CFG -.-> APP
```

| Quem (linha) importa... | `domain` | `application` | `adapter.in` | `adapter.out` | Frameworks |
|---|---|---|---|---|---|
| `domain` | | não | não | não | não |
| `application` | sim | | não | não | não |
| `adapter.in` | sim | sim | | não | sim |
| `adapter.out` | sim | sim | não | | sim |
| `config` | sim | sim | sim | sim | sim |

Adaptadores nunca dependem uns dos outros. Se a rota Camel de entrada precisar de algo da persistência, ela passa pelo core.

## Onde cada tecnologia vive

| Tecnologia | Papel | Pacote | Conversa com o core por | Não aparece em |
|---|---|---|---|---|
| HTTP (Spring MVC) | Recebe webhooks | `adapter.in.web` | `ReceivePaymentUseCase` | `domain`, `application` |
| Apache Camel (entrada) | Rotas de SFTP e fila que viram comando | `adapter.in.camel` | `ReceivePaymentUseCase` | `domain`, `application` |
| Apache Camel (saída) | Publica eventos, retry e DLQ | `adapter.out.messaging` | `PaymentEventPublisher` | `domain`, `application` |
| JPA e Hibernate | Persistência | `adapter.out.persistence` | `PaymentRepository` | `domain`, `application` |
| MapStruct | Entidade para domínio e payload para comando | adaptadores | | `domain`, `application` |
| Bean Validation | Validação de borda dos payloads | `adapter.in` | | `domain` (invariantes são validadas em código) |
| Flyway | Evolução do schema | `src/main/resources/db/migration` | | |
| PostgreSQL | Banco de dados | infraestrutura | via JPA | |
| RabbitMQ | Broker | infraestrutura | via Camel (`spring-rabbitmq:`) | |

## Mapa de classes do core

As classes da PH-1 e como se conectam. Os fakes de teste implementam as portas de saída. Na PH-2 e na PH-4 as implementações reais (JPA e Camel) entram no lugar deles.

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
    class UCI,CMD,RES,SVC,REPO,PUB,PAY,MON,PID,STA,POL,EVT,EXC core;
    class FAKES,CALLER fake;
```
