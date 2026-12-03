# Processamento do pagamento

[← Voltar ao README](../../README.md)

Legenda dos diagramas: 🟦 core (PH-1), 🟨 planejado (borda tracejada), ⬜ infraestrutura.

## Dentro do caso de uso

O que `ReceivePaymentService.execute()` decide, passo a passo, e onde cada exceção nasce.

```mermaid
flowchart TD
    A["execute(command)"] --> B{"Existe pagamento com<br/>provider e externalId?"}
    B -->|sim| C["Result com o paymentId existente<br/>e duplicate = true"]
    B -->|não| D["Money.of(amount, currency)"]
    D -.->|moeda desconhecida ou casas decimais demais| X1["InvalidMoneyException"]
    D --> E["Payment.receive(...)<br/>status RECEIVED"]
    E -.->|valor zero ou negativo, campo vazio| X2["InvalidPaymentException"]
    E --> F{"PaymentReviewPolicy:<br/>requer revisão?"}
    F -->|"maior que o limite ou moeda diferente"| G["payment.sendToReview()<br/>status UNDER_REVIEW"]
    F -->|não| H["payment.confirm()<br/>status CONFIRMED"]
    G --> I["repository.save(payment)"]
    H --> I
    I --> J["publisher.publish(PaymentProcessedEvent)"]
    J --> K["Result com paymentId, status<br/>e duplicate = false"]

    classDef core fill:#dbeafe,stroke:#1e40af,color:#111;
    classDef err fill:#fde2e2,stroke:#b91c1c,color:#111;
    class A,B,C,D,E,F,G,H,I,J,K core;
    class X1,X2 err;
```

Regra de revisão atual: valor **estritamente maior** que 10.000,00 BRL vai para revisão. Valor igual ao limite é confirmado. Moeda diferente da do limite vai para revisão (decisão conservadora).

## Ciclo de vida do pagamento

`UNDER_REVIEW` ainda pode virar `CONFIRMED` ou `FAILED`. `CONFIRMED` e `FAILED` são estados finais. Transição inválida lança `IllegalPaymentTransitionException`.

```mermaid
stateDiagram-v2
    [*] --> RECEIVED: Payment.receive()
    RECEIVED --> CONFIRMED: confirm()
    RECEIVED --> UNDER_REVIEW: sendToReview()
    RECEIVED --> FAILED: fail()
    UNDER_REVIEW --> CONFIRMED: confirm()
    UNDER_REVIEW --> FAILED: fail()
    CONFIRMED --> [*]
    FAILED --> [*]
```

## Tratamento de erros

Erro de regra de negócio não melhora com nova tentativa. Erro de infraestrutura pode melhorar. Por isso as rotas Camel tratam os dois de forma diferente (desenho alvo, PH-4).

```mermaid
flowchart TD
    A["Exceção na rota Camel"] --> B{"Tipo da exceção"}
    B -->|"DomainException<br/>(regra de negócio)"| C["Sem retry<br/>reenviar não resolve"]
    B -->|"Falha de infraestrutura<br/>(banco, broker, rede)"| D["Retry com backoff<br/>ex.: 3 tentativas, 2s, 4s, 8s"]
    D -->|sucesso| OK["Segue o fluxo normal"]
    D -->|tentativas esgotadas| E
    C --> E["Publica em payments.dlq<br/>com os dados do erro"]
    E --> F["Análise e reprocessamento manual"]

    classDef planned fill:#fff7e0,stroke:#b7791f,color:#111,stroke-dasharray:5 4;
    class A,B,C,D,OK,E,F planned;
```

Na borda HTTP, as mesmas exceções viram status (tabela da [API REST](../integracoes/API_REST.md)).
