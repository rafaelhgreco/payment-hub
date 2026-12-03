# Fluxos de entrada

[← Voltar ao README](../../README.md)

Legenda dos diagramas: 🟦 core (PH-1), 🟨 planejado (borda tracejada), ⬜ infraestrutura.

## Fluxo 1: webhook HTTP

Caminho de um webhook do Provedor A, do request ao response. Aqui o Camel só aparece na saída, publicando o evento.

```mermaid
sequenceDiagram
    autonumber
    participant P as Provedor A
    participant C as WebhookController<br/>(adapter.in.web)
    participant U as ReceivePaymentService<br/>(application)
    participant R as JpaPaymentRepositoryAdapter<br/>(adapter.out.persistence)
    participant DB as PostgreSQL
    participant E as CamelPaymentEventPublisherAdapter<br/>(adapter.out.messaging)
    participant MQ as RabbitMQ

    P->>C: POST /webhooks/provider-a (JSON)
    C->>C: valida payload (Bean Validation) e assinatura
    C->>C: mapper converte para ReceivePaymentCommand
    C->>U: execute(command) via ReceivePaymentUseCase
    U->>R: findByProviderAndExternalId
    R->>DB: SELECT por provider e external_id
    DB-->>R: zero ou uma linha
    R-->>U: Optional de Payment

    alt já existe (duplicado)
        U-->>C: Result com duplicate = true
    else novo
        U->>U: Money.of, Payment.receive, política de revisão
        U->>U: confirm ou sendToReview
        U->>R: save(payment)
        R->>DB: INSERT em payments
        U->>E: publish(PaymentProcessedEvent)
        E->>MQ: routing key payment.processed
        U-->>C: Result com duplicate = false e status
    end

    C-->>P: 200 OK com paymentId, status e duplicate
```

## Fluxo 2: entradas Camel (SFTP e fila)

As duas rotas terminam no mesmo ponto: um `bean` que chama a porta de entrada. O que muda é só o transporte e o mapper de cada provedor.

```mermaid
flowchart TD
    subgraph sftp["Rota do Provedor B: arquivo CSV"]
        S1["from sftp:... (polling)"] --> S2["unmarshal CSV"]
        S2 --> S3["split: uma linha, um pagamento"]
        S3 --> S4["mapper ProviderB para ReceivePaymentCommand"]
    end

    subgraph fila["Rota do Provedor C: fila"]
        Q1["from spring-rabbitmq:payments?queues=payments.incoming"] --> Q2["unmarshal JSON (Jackson 3)"]
        Q2 --> Q3["mapper ProviderC para ReceivePaymentCommand"]
    end

    S4 --> UC["bean: ReceivePaymentUseCase.execute()"]
    Q3 --> UC
    UC --> OK["sucesso: arquivo movido para .done ou ack da mensagem"]
    UC -.->|exceção| ERR["onException: retry e DLQ (ver tratamento de erros)"]

    classDef planned fill:#fff7e0,stroke:#b7791f,color:#111,stroke-dasharray:5 4;
    class S1,S2,S3,S4,Q1,Q2,Q3,UC,OK,ERR planned;
```

A idempotência de negócio vive no core. O Camel pode somar um `idempotentConsumer` para evitar reprocessar o mesmo arquivo, mas ele não substitui a regra do caso de uso.

Detalhes em [Tratamento de erros](PROCESSAMENTO.md#tratamento-de-erros).
