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

---

## Módulos (NOVO — Obrigatório para PH-10+)

### Estrutura de Package

```
com.v1.paymenthub.modules.<modulo-kebab-case>.<layer>.<technology>
```

| Regra | Detalhe |
|---|---|
| **Nome do módulo** | `kebab-case`, plural, substantivo de negócio: `payments`, `payment-providers`, `merchants` |
| **Package base** | `com.v1.paymenthub.modules.<modulo>` |
| **Camadas dentro do módulo** | `domain`, `application`, `adapter.in`, `adapter.out`, `config` |
| **Sub-packages de adapter** | Por tecnologia: `web`, `camel`, `cli` (in); `persistence`, `messaging`, `http` (out) |
| **Testes** | Espelham `src/main` em `src/test` |

### Nomenclatura Específica de Módulo

| Elemento | Convenção | Exemplos |
|---|---|---|
| **Config do módulo** | `<ModuloPascal>Config` | `PaymentsConfig`, `MerchantsConfig` |
| **Arquitetura test** | `<ModuloPascal>ArchitectureTest` | `PaymentsArchitectureTest` |
| **Flyway migration** | `V<versao>__<modulo>_<descricao>.sql` | `V2__payments_create_tables.sql` |

---

## Pacotes (Legado — até PH-9)

- Minúsculos, sem underline e no singular (`policy`, não `policies`).
- A raiz é `com.v1.paymenthub`.
- A camada vem antes da tecnologia: `adapter.out.persistence`, nunca `jpa.adapter`.
- Os testes espelham os pacotes de `src/main`.

> **Nota**: Código legado em `com.v1.paymenthub.*` (flat) será migrado para `modules/` na PH-10. Novos módulos **devem** seguir a estrutura modular acima.

---

## Classes e interfaces

`PascalCase`, substantivos, sufixo que diz o papel.

| Elemento | Convenção | Exemplos |
|---|---|---|
| Porta de entrada | `<Verbo><Substantivo>UseCase` | `ReceivePaymentUseCase` |
| Comando | `<Verbo><Substantivo>Command` (record) | `ReceivePaymentCommand` |
| Resultado | `<Verbo><Substantivo>Result` (record) | `ReceivePaymentResult` |
| Porta de saída de persistência | `<Agregado>Repository` | `PaymentRepository` |
| Porta de saída de mensageria | `<Agregado>EventPublisher` | `PaymentEventPublisher` |
| Porta de saída de HTTP externo | `<Destino>Notifier` ou `<Destino>Client` | `MerchantNotifier` |
| Serviço de aplicação | `<Caso de uso sem o sufixo>Service` | `ReceivePaymentService` |
| Entidade de domínio | Substantivo | `Payment` |
| Value object | Substantivo, `record` | `Money`, `PaymentId` |
| Enum de domínio | Substantivo | `PaymentStatus` |
| Política | `<Substantivo><Regra>Policy` | `PaymentReviewPolicy` |
| Evento | `<Substantivo><Particípio passado>Event` | `PaymentProcessedEvent` |
| Exceção de domínio | `<Problema>Exception`, herda `DomainException` | `InvalidMoneyException` |
| Controller | `<Recurso>Controller` | `PaymentWebhookController` |
| DTO HTTP | `<Nome>Request`, `<Nome>Response` (records) | `ProviderAWebhookRequest` |
| Payload de provedor | `Provider<X>Payload` | `ProviderAPayload` |
| Mapper provedor para comando | `Provider<X>CommandMapper` | `ProviderACommandMapper` |
| Rota Camel | `<Assunto><Direção>Route` | `ProviderAInboundRoute`, `PaymentEventPublishRoute` |
| Entidade JPA | `<Agregado>Entity` | `PaymentEntity` |
| Repositório Spring Data | `SpringData<Agregado>Repository` | `SpringDataPaymentRepository` |
| Adapter de saída | `<Tecnologia><Porta>Adapter` | `JpaPaymentRepositoryAdapter`, `CamelPaymentEventPublisherAdapter` |
| Mapper de persistência | `<Agregado>PersistenceMapper` | `PaymentPersistenceMapper` |
| Configuração | `<Assunto>Config` | `PaymentsConfig` |

---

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

---

## Regras de código por camada

### Domínio e aplicação (válido para **todos os módulos**)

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

### Adaptadores (válido para **todos os módulos**)

- Lombok é permitido (`@RequiredArgsConstructor`, `@Slf4j`, `@Getter`). Evitar `@Data` em entidade JPA.
- MapStruct para conversões. Um mapper por fronteira.
- Controllers e rotas não contêm regra de negócio. Só traduzem e delegam à porta de entrada.
- O `Exchange` do Camel não sai da classe da rota.
- Toda rota Camel tem `routeId` e tratamento de erro explícito.

### Anti-Corruption Layer (ACL) — **Obrigatório em adapters.out.http e adapters.in.camel (consumo)**

- Um mapper dedicado por fronteira: traduz **modelo do módulo** → **modelo externo/outro módulo**.
- Fica em `adapter.out.http/<Destino>Mapper.java` ou `adapter.in.camel/<Event>Mapper.java`.
- **Nunca** vaza modelo de domínio (entidades, VOs) para fora do módulo.
- **Nunca** importa modelo de domínio de outro módulo.

### Configuração do Módulo

- Cada módulo tem **exatamente uma** `<Modulo>Config.java` com `@Configuration`.
- Faz **apenas** o wiring interno do módulo (domain → application → adapters).
- **Não** importa beans de outros módulos.
- Config global (`infra.config.PaymentHubConfig`) faz `@Import` dos `<Modulo>Config`.

### Infraestrutura Cross-Cutting (`infra/`)

- Health, Metrics, Security, Config global — **não são módulos**.
- Não têm `domain/`, `application/`, `adapter/`.
- Podem usar Spring, Micrometer, Security livremente.
- Não importam `modules.*` (exceto `PaymentHubConfig` que importa `<Modulo>Config`).

### Logs

- SLF4J. Logar `provider`, `externalId` e `paymentId`, nunca dados sensíveis.
- Em ACL mappers: logar `eventId`, `version`, `correlationId` para rastreabilidade.

---

## Regras de Dependência (ArchUnit — Build Failure)

### Dentro do Módulo

```java
// domain não conhece application, adapter, frameworks
noClasses().that().resideInAPackage("..modules.<modulo>.domain..")
    .should().dependOnClassesThat().resideInAnyPackage(
        "..modules.<modulo>.application..", "..modules.<modulo>.adapter..",
        "org.springframework..", "jakarta..", "org.apache.camel..",
        "org.mapstruct..", "lombok..");

// application não conhece adapter, frameworks
noClasses().that().resideInAPackage("..modules.<modulo>.application..")
    .should().dependOnClassesThat().resideInAnyPackage(
        "..modules.<modulo>.adapter..", "org.springframework..",
        "jakarta..", "org.apache.camel..");
```

### Entre Módulos

```java
// NENHUM módulo importa outro módulo
noClasses().that().resideInAPackage("..modules.<A>..")
    .should().dependOnClassesThat().resideInAPackage("..modules.<B>..");
```

### Shared Kernel

```java
// sharedkernel não depende de nada do projeto
noClasses().that().resideInAPackage("..sharedkernel..")
    .should().dependOnClassesThat().resideInAnyPackage(
        "..modules..", "..infra..");
```

### Infra

```java
// infra pode acessar modules apenas via config (import)
noClasses().that().resideInAPackage("..infra..")
    .should().dependOnClassesThat().resideInAPackage("..modules..domain..")
    .andShould().notBeInSamePackage("..infra.config.."); // só config importa
```