# Padrões de código e nomenclatura

[← Voltar ao README](../../README.md)

Legenda de status: ✅ pronto, 🚧 em andamento, 🔜 ainda não existe no código.

## Princípios gerais

| Regra | Detalhe |
|---|---|
| Idioma | Código, commits, branches e nomes de teste em **inglês**. Documentação em português |
| Linguagem ubíqua | Um termo, um nome, em todas as camadas (tabela abaixo) |
| Comentários | Só quando explicam o **porquê**. O código deve explicar o **o quê** |
| Formatação | 4 espaços, linhas até 120 colunas, sem `import` com curinga, sem `import` não usado |
| Ordem dos membros | Constantes, campos, construtores, métodos públicos, métodos privados |
| Ferramenta | Formatação automática (Spotless ou Checkstyle) planejada para a PH-6 |

**Glossário do domínio**

| Termo de negócio | Nome no código |
|---|---|
| Pagamento | `Payment` |
| Provedor | `provider` |
| Identificador no provedor | `externalId` |
| Valor e moeda | `Money` (`amount`, `currency`) |
| Revisão manual | `UNDER_REVIEW`, `sendToReview()` |
| Evento processado | `PaymentProcessedEvent` |

## Pacotes

- Minúsculos, sem underline e no singular (`policy`, não `policies`).
- A raiz é `com.v1.paymenthub`.
- A camada vem antes da tecnologia: `adapter.out.persistence`, nunca `jpa.adapter`.
- Os testes espelham os pacotes de `src/main`.

## Classes e interfaces

`PascalCase`, substantivos, sufixo que diz o papel.

| Elemento | Convenção | Exemplos |
|---|---|---|
| Porta de entrada | `<Verbo><Substantivo>UseCase` | `ReceivePaymentUseCase` |
| Comando | `<Verbo><Substantivo>Command` (record) | `ReceivePaymentCommand` |
| Resultado | `<Verbo><Substantivo>Result` (record) | `ReceivePaymentResult` |
| Porta de saída de persistência | `<Agregado>Repository` | `PaymentRepository` |
| Porta de saída de mensageria | `<Agregado>EventPublisher` | `PaymentEventPublisher` |
| Porta de saída de HTTP externo | `<Destino>Notifier` ou `<Destino>Client` | `MerchantNotifier` 🔜 |
| Serviço de aplicação | `<Caso de uso sem o sufixo>Service` | `ReceivePaymentService` |
| Entidade de domínio | Substantivo | `Payment` |
| Value object | Substantivo, `record` | `Money`, `PaymentId` |
| Enum de domínio | Substantivo | `PaymentStatus` |
| Política | `<Substantivo><Regra>Policy` | `PaymentReviewPolicy` |
| Evento | `<Substantivo><Particípio passado>Event` | `PaymentProcessedEvent` |
| Exceção de domínio | `<Problema>Exception`, herda `DomainException` | `InvalidMoneyException` |
| Controller | `<Recurso>Controller` | `WebhookController` 🔜 |
| DTO HTTP | `<Nome>Request`, `<Nome>Response` (records) | `ProviderAWebhookRequest` 🔜 |
| Payload de provedor | `Provider<X>Payload` | `ProviderAPayload` 🔜 |
| Mapper provedor para comando | `Provider<X>CommandMapper` | `ProviderACommandMapper` 🔜 |
| Rota Camel | `<Assunto><Direção>Route` | `ProviderAInboundRoute`, `PaymentEventPublishRoute` 🔜 |
| Entidade JPA | `<Agregado>Entity` | `PaymentEntity` 🔜 |
| Repositório Spring Data | `SpringData<Agregado>Repository` | `SpringDataPaymentRepository` 🔜 |
| Adapter de saída | `<Tecnologia><Porta>Adapter` | `JpaPaymentRepositoryAdapter`, `CamelPaymentEventPublisherAdapter` 🔜 |
| Mapper de persistência | `<Agregado>PersistenceMapper` | `PaymentPersistenceMapper` 🔜 |
| Configuração | `<Assunto>Config` | `PaymentConfig` 🔜 |

## Métodos, variáveis e constantes

| Elemento | Convenção | Exemplos |
|---|---|---|
| Método | `camelCase`, começa com verbo | `execute`, `sendToReview`, `findByProviderAndExternalId` |
| Fábrica estática | `of` (valida e cria), `from` (converte), `receive` e `restore` (ciclo de vida), `newId` | `Money.of`, `PaymentProcessedEvent.from`, `Payment.receive` |
| Mudança de estado | Verbo de intenção, nunca `setX` | `payment.confirm(now)` |
| Booleano | Prefixo `is`, `has`, `can`, `requires` | `isPositive`, `canTransitionTo`, `requiresReview` |
| Variável e campo | `camelCase`, substantivo | `reviewPolicy`, `externalId` |
| Constante | `UPPER_SNAKE_CASE` | `NOW`, `CLOCK` |
| Getter em classe comum | `getX` (necessário para o MapStruct) | `getStatus()` |
| Acessor em `record` | O nome do campo | `money.amount()` |

## Regras de código por camada

**Domínio e aplicação**

- Nada de Spring, Jakarta ou Camel.
- Estado só muda por métodos de intenção. Sem setters públicos.
- Construtor privado e fábricas estáticas que validam. Ninguém cria objeto inválido.
- Value objects são `record` imutáveis. Campos são `final` sempre que possível.
- Dinheiro é `BigDecimal` com `Currency`. Nunca `double` ou `float`. Comparar com `compareTo`, não `equals`.
- Falhas de entrada rápidas com `Objects.requireNonNull` e exceções tipadas.
- Portas devolvem `Optional` quando o resultado pode não existir. Nunca `null`.
- Injeção por construtor, com campos `final`. Sem injeção em campo.
- `Clock` injetado. Nada de `Instant.now()` solto.
- Exceções de negócio herdam `DomainException`.

**Adaptadores**

- Lombok é permitido (`@RequiredArgsConstructor`, `@Slf4j`, `@Getter`). Evitar `@Data` em entidade JPA.
- MapStruct para conversões. Um mapper por fronteira.
- Controllers e rotas não contêm regra de negócio. Só traduzem e delegam à porta de entrada.
- O `Exchange` do Camel não sai da classe da rota.
- Toda rota Camel tem `routeId` e tratamento de erro explícito.

**Logs**

- SLF4J. Logar `provider`, `externalId` e `paymentId`, nunca dados sensíveis.
