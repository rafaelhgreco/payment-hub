# Mensageria: Camel e RabbitMQ

[← Voltar ao README](../../README.md)

Legenda dos diagramas: 🟦 core (PH-1), 🟨 planejado (borda tracejada), ⬜ infraestrutura.

## Convenções

| Elemento | Convenção | Exemplo |
|---|---|---|
| `routeId` | `kebab-case`, `<assunto>-<direção>` | `provider-a-inbound` |
| Endpoint interno | `direct:<kebab-case>` | `direct:process-payment` |
| Endpoint RabbitMQ | `spring-rabbitmq:<exchange>?queues=<fila>&routingKey=<chave>` | |
| Fila e exchange | minúsculas, separadas por ponto | `payments.incoming`, `payments.dlq` |
| Routing key | `<assunto>.<evento>` | `payment.processed` |
| Responsabilidade da rota | Transporte, formato, retry, roteamento. Nunca regra de negócio | |
| Fronteira | A rota termina chamando a porta de entrada com um `Command` | |

## Topologia do RabbitMQ

Nomes propostos. A fila `payments.incoming` alimenta a rota do Provedor C. Os eventos do hub saem pela exchange `payments` com a routing key `payment.processed`. Falhas vão para `payments.dlq`.

```mermaid
flowchart LR
    PC["Provedor C"] -->|publica| QI[("payments.incoming")]
    QI --> RC["Rota Camel<br/>consumer"]
    RC --> CORE["Core<br/>ReceivePaymentUseCase"]
    CORE --> PUB["Publisher Camel"]
    PUB -->|"routing key<br/>payment.processed"| EX{{"exchange payments"}}
    EX --> QP[("payments.processed")]
    QP --> DS["Consumidores<br/>downstream"]
    RC -.->|falha| DLQ[("payments.dlq")]
    PUB -.->|falha| DLQ

    classDef planned fill:#fff7e0,stroke:#b7791f,color:#111,stroke-dasharray:5 4;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class RC,PUB,CORE planned;
    class QI,EX,QP,DLQ infra;
```
