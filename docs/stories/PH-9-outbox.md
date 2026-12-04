# PH-9 — Outbox pattern

[← Índice das stories](README.md) · [Anterior: PH-8](PH-8-seguranca-observabilidade.md)

| Campo | Valor |
|---|---|
| Tipo | Story |
| Épico | PH — Hub de integração de pagamentos |
| Prioridade | Alta |
| Estimativa | 6 a 8 horas |
| Pré-requisito | PH-8 concluída |
| Labels | `outbox` `transactions` `reliability` `rabbitmq` `scheduling` |

## 1. Contexto

Desde a PH-1 existe uma limitação anotada: o caso de uso **grava no banco e depois publica no RabbitMQ**, e esses dois passos não são atômicos. Dois cenários ruins:

| Cenário | Resultado |
|---|---|
| O banco confirma, a aplicação cai **antes** de publicar | Pagamento existe, evento **nunca** sai |
| A publicação falha de forma que nem a DLQ resolve (PH-4) | O webhook devolve 500, o provedor reenvia, o reenvio vê "duplicado" (200) e o evento **nunca** sai |

Não existe transação distribuída entre PostgreSQL e RabbitMQ (e você não quer uma). O **Outbox pattern** resolve de outro jeito: em vez de publicar, o caso de uso **grava o evento numa tabela do próprio banco, na mesma transação do pagamento**. Um processo separado (*relay*) lê a tabela e publica. A atomicidade é do banco; a entrega ao broker vira "pelo menos uma vez", com tentativas.

## 2. Objetivo

1. Pagamento e evento gravados na **mesma transação**: ou ficam os dois, ou nenhum.
2. Tabela `outbox_events` criada por migration `V2`.
3. Um *relay* agendado publica eventos pendentes, marca como publicados e registra tentativas e erros.
4. Falha do broker não perde evento: ele continua pendente e é reenviado.
5. Vários relays em paralelo (várias instâncias) não publicam o mesmo evento duas vezes ao mesmo tempo.
6. Evento carrega `eventId` estável para o consumidor deduplicar.

## 3. Fora de escopo

- **CDC com Debezium** (a evolução natural, que lê o log do banco no lugar do *polling*).
- *Publisher confirms* do RabbitMQ.
- Garantia de **ordem** entre eventos de agregados diferentes.
- Consumidor dos eventos (outros sistemas).

## 4. Decisões de design

| Decisão | Motivo |
|---|---|
| Decorator **transacional** em volta do caso de uso (`TransactionTemplate`) | A transação nasce na configuração, não no core. O core continua sem `@Transactional` |
| `OutboxPaymentEventPublisher` com `Propagation.MANDATORY` | Se alguém chamar sem transação, **falha na hora**. Impede o erro silencioso de gravar o outbox fora da transação |
| `PaymentEventPublisher` (porta) passa a ser implementado pelo outbox | O serviço **não muda**: ele continua chamando `publish(event)` |
| Payload JSON gravado como `TEXT` | Mais simples que `JSONB` e basta para o relay. (`JSONB` permite consultar o conteúdo; é um bom exercício) |
| `eventId` = id da linha do outbox | Identificador estável. O consumidor guarda o que já viu e ignora reentrega |
| Relay por `@Scheduled` com `FOR UPDATE SKIP LOCKED` | Várias instâncias disputam linhas **diferentes** sem bloquear umas às outras |
| Relay para no **primeiro** erro do lote | Broker fora do ar: não adianta tentar as outras 49 e esperar 49 timeouts. Preserva também a ordem |
| `attempts` e `max-attempts` (10) | Evento "venenoso" não trava o relay para sempre: depois de 10, fica **estacionado** para análise humana |
| Rota nova **sem** dead letter channel | O relay é o dono do retry. Se a rota "engolisse" o erro (como a da PH-4), o relay marcaria como publicado um evento que nunca saiu |
| Retira `CamelPaymentEventPublisher` e a rota da DLQ de publicação (PH-4) | O papel foi assumido pelo outbox + relay. A DLQ da fila de entrada (Provedor C) **permanece** |
| Limpeza diária de publicados antigos | A tabela não pode crescer sem limite |
| `ON CONFLICT` da PH-2 mantém a transação válida | Sem isso, o conflito de duplicado "envenenaria" a transação externa do decorator |

## 5. Critérios de aceite

```gherkin
Cenário: Atomicidade
  Dado que o gravar do evento no outbox falha
  Quando o caso de uso é executado
  Então o pagamento também não existe no banco (rollback)

Cenário: Gravação conjunta
  Quando um pagamento novo é processado
  Então existe 1 linha em payments e 1 linha pendente em outbox_events com o mesmo paymentId

Cenário: Publicação pelo relay
  Dado um evento pendente
  Quando o relay roda
  Então a mensagem chega em payments.processed com o eventId e a linha fica com published_at preenchido

Cenário: Broker fora do ar
  Dado que o envio ao broker falha
  Então o evento continua pendente com attempts incrementado e last_error preenchido
  E é reenviado no ciclo seguinte

Cenário: Evento estacionado
  Dado um evento com attempts igual a max-attempts
  Então o relay não o seleciona mais

Cenário: Duplicado não gera evento
  Quando o mesmo webhook chega duas vezes
  Então há apenas 1 linha no outbox

Cenário: Sem concorrência duplicada
  Dado dois relays rodando ao mesmo tempo
  Então nenhuma linha é publicada pelos dois simultaneamente

Cenário: Uso fora de transação
  Quando OutboxPaymentEventPublisher é chamado sem transação ativa
  Então a chamada falha imediatamente
```

## 6. Mapa: como tudo se conecta

```mermaid
flowchart TD
    CTRL["Controller / rotas Camel"] --> MET["MetricsReceivePaymentUseCase"]
    MET --> TX["TransactionalReceivePaymentUseCase<br/>(abre a transação)"]
    TX --> SVC["ReceivePaymentService (core)"]
    SVC -->|"save"| REPO["JpaPaymentRepositoryAdapter"]
    SVC -->|"publish"| OUT["OutboxPaymentEventPublisher<br/>(MANDATORY)"]
    REPO --> DB[("PostgreSQL")]
    OUT --> DB
    DB -.- NOTE["payments e outbox_events<br/>na mesma transação"]

    REL["OutboxRelay<br/>@Scheduled + SKIP LOCKED"] -->|"lê pendentes"| DB
    REL --> SND["CamelOutboxMessageSender"]
    SND --> RT["rota publish-outbox-event"]
    RT --> EX{{"exchange payments"}}
    EX --> Q[("payments.processed")]
    REL -->|"marca publicado / conta tentativa"| DB

    classDef core fill:#e6f4ea,stroke:#2f855a,color:#111;
    classDef adapter fill:#e8f0fe,stroke:#3b5bdb,color:#111;
    classDef cfg fill:#f3e8ff,stroke:#7e3fbf,color:#111;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class SVC core;
    class REPO,OUT,REL,SND,RT adapter;
    class MET,TX cfg;
    class DB,EX,Q,NOTE infra;
```

### Sequência: gravar e publicar depois

```mermaid
sequenceDiagram
    participant C as Controller
    participant T as Decorator transacional
    participant S as ReceivePaymentService
    participant DB as PostgreSQL
    participant R as OutboxRelay
    participant MQ as RabbitMQ

    C->>T: execute(command)
    T->>DB: BEGIN
    T->>S: execute(command)
    S->>DB: INSERT payments (ON CONFLICT DO NOTHING)
    S->>DB: INSERT outbox_events (published_at = null)
    T->>DB: COMMIT
    T-->>C: resultado

    loop a cada poll-interval
        R->>DB: BEGIN e SELECT pendentes FOR UPDATE SKIP LOCKED
        R->>MQ: publica payload JSON
        alt sucesso
            R->>DB: UPDATE published_at = agora
        else falha
            R->>DB: UPDATE attempts = attempts + 1, last_error
        end
        R->>DB: COMMIT
    end
```

### Ciclo de vida de uma linha do outbox

```mermaid
stateDiagram-v2
    [*] --> Pendente: gravada junto com o pagamento
    Pendente --> Publicado: relay enviou com sucesso
    Pendente --> Pendente: falha, attempts + 1
    Pendente --> Estacionado: attempts alcançou max-attempts
    Estacionado --> Pendente: operador zera attempts
    Publicado --> [*]: limpeza diária
```

## 7. Subtasks

### PH-9.1 — Migration `V2__create_outbox.sql`

<!-- file: src/main/resources/db/migration/V2__create_outbox.sql -->
```sql
CREATE TABLE outbox_events (
    id            UUID         NOT NULL,
    aggregate_id  UUID         NOT NULL,
    event_type    VARCHAR(100) NOT NULL,
    payload       TEXT         NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL,
    published_at  TIMESTAMPTZ,
    attempts      INTEGER      NOT NULL DEFAULT 0,
    last_error    TEXT,

    CONSTRAINT pk_outbox_events PRIMARY KEY (id)
);

-- Índice parcial: só as linhas pendentes. Fica pequeno mesmo com milhões de eventos já publicados.
CREATE INDEX idx_outbox_events_pending
    ON outbox_events (created_at)
    WHERE published_at IS NULL;
```

**O que está acontecendo**

- **`published_at IS NULL` = pendente.** Uma coluna só carrega o estado, sem enum.
- **Índice parcial** (`WHERE published_at IS NULL`): o relay só procura pendentes, então o índice só cobre esses. Quando a linha é publicada, ela **sai** do índice. A consulta continua rápida com a tabela crescendo.
- **`aggregate_id`**: a que pagamento o evento pertence. Ajuda na investigação (`select * from outbox_events where aggregate_id = ...`).
- **`attempts` e `last_error`**: observabilidade da própria fila.
- Lembrete da PH-2: **nunca edite uma migration já aplicada**. Esta é a `V2`.

---

### PH-9.2 — Entidade e repositório do outbox

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/outbox/OutboxEventEntity.java -->
```java
package com.v1.paymenthub.adapter.out.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEventEntity {

    private static final int MAX_ERROR_LENGTH = 1000;

    @Id
    private UUID id;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    public static OutboxEventEntity pending(UUID id, UUID aggregateId, String eventType, String payload, Instant now) {
        OutboxEventEntity entity = new OutboxEventEntity();
        entity.id = id;
        entity.aggregateId = aggregateId;
        entity.eventType = eventType;
        entity.payload = payload;
        entity.createdAt = now;
        return entity;
    }

    public void markPublished(Instant now) {
        this.publishedAt = now;
        this.lastError = null;
    }

    public void markFailed(String error) {
        this.attempts++;
        this.lastError = error == null ? "unknown error"
                : error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH));
    }
}
```

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/outbox/SpringDataOutboxRepository.java -->
```java
package com.v1.paymenthub.adapter.out.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

interface SpringDataOutboxRepository extends JpaRepository<OutboxEventEntity, UUID> {

    @Query(value = """
            SELECT * FROM outbox_events
             WHERE published_at IS NULL AND attempts < :maxAttempts
             ORDER BY created_at
             LIMIT :limit
             FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEventEntity> lockPending(@Param("limit") int limit, @Param("maxAttempts") int maxAttempts);

    @Modifying
    @Query("DELETE FROM OutboxEventEntity e WHERE e.publishedAt IS NOT NULL AND e.publishedAt < :before")
    int deletePublishedBefore(@Param("before") Instant before);
}
```

**O que está acontecendo**

- **A entidade tem comportamento** (`markPublished`, `markFailed`), não só campos. O estado do outbox muda por métodos com nome de negócio, sem `setX` solto.
- **`FOR UPDATE SKIP LOCKED`** é o centro do relay concorrente:
  - `FOR UPDATE`: trava as linhas selecionadas até o fim da transação.
  - `SKIP LOCKED`: se outra transação já travou uma linha, **pule** em vez de esperar.
  - Resultado: dois relays pegam lotes **diferentes**, sem se bloquear e sem publicar o mesmo evento ao mesmo tempo.
- **`attempts < :maxAttempts`**: linhas estacionadas deixam de ser selecionadas.
- **`ORDER BY created_at ... LIMIT`**: lotes pequenos e em ordem de criação.
- **JPQL na exclusão** (`DELETE FROM OutboxEventEntity e ...`): usa o **nome da entidade e dos campos Java**, não da tabela. SQL nativo é só onde o PostgreSQL exige.
- **`markFailed` trunca o erro** (1000 caracteres): mensagens de exceção podem ser enormes.
- A consulta nativa devolve **entidades gerenciadas**: ao alterar `markPublished`/`markFailed` dentro da transação, o JPA grava a mudança no `COMMIT` (*dirty checking*), sem `save`.

---

### PH-9.3 — Publisher que grava no outbox

Apague `CamelPaymentEventPublisher` (PH-4) e crie:

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/outbox/OutboxPaymentEventPublisher.java -->
```java
package com.v1.paymenthub.adapter.out.outbox;

import com.v1.paymenthub.adapter.out.messaging.PaymentProcessedPayload;
import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.domain.event.PaymentProcessedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.UUID;

@Component
public class OutboxPaymentEventPublisher implements PaymentEventPublisher {

    public static final String EVENT_TYPE = "payment.processed";

    private final SpringDataOutboxRepository repository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OutboxPaymentEventPublisher(SpringDataOutboxRepository repository, ObjectMapper objectMapper, Clock clock) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(PaymentProcessedEvent event) {
        UUID eventId = UUID.randomUUID();
        String json = objectMapper.writeValueAsString(PaymentProcessedPayload.from(event, eventId));
        repository.save(OutboxEventEntity.pending(
                eventId, event.paymentId().value(), EVENT_TYPE, json, clock.instant()));
    }
}
```

**O que está acontecendo**

- **O serviço do core não mudou**: ele chama `publisher.publish(event)`. Antes isso ia ao Camel; agora **grava uma linha**. É a prova de que a porta de saída isolou o mecanismo.
- **`Propagation.MANDATORY`**: "exijo uma transação já aberta; se não houver, lance exceção". Impede o erro silencioso de gravar o evento em uma transação separada (e perder a atomicidade).
- **O `eventId` é gerado aqui e vai no JSON**: o consumidor usa para deduplicar, e é o id da linha.
- **`tools.jackson.databind.ObjectMapper`**: o tipo do Jackson 3 (Boot 4). `writeValueAsString` não declara exceção verificada no Jackson 3 (as exceções agora são não verificadas). Se preferir, injete `JsonMapper`.
- **Reaproveita `PaymentProcessedPayload` (PH-4)**: o contrato publicado é o mesmo; só mudou **quando** e **como** ele sai.
- **`repository.save`** com id definido por nós faz um `SELECT` antes do `INSERT` (o JPA verifica se a entidade existe). Um custo pequeno que aceitamos por simplicidade.

---

### PH-9.4 — Decorator transacional

<!-- file: src/main/java/com/v1/paymenthub/config/TransactionalReceivePaymentUseCase.java -->
```java
package com.v1.paymenthub.config;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

public class TransactionalReceivePaymentUseCase implements ReceivePaymentUseCase {

    private final ReceivePaymentUseCase delegate;
    private final TransactionTemplate transaction;

    public TransactionalReceivePaymentUseCase(ReceivePaymentUseCase delegate, TransactionTemplate transaction) {
        this.delegate = delegate;
        this.transaction = transaction;
    }

    @Override
    public ReceivePaymentResult execute(ReceivePaymentCommand command) {
        return Objects.requireNonNull(transaction.execute(status -> delegate.execute(command)));
    }
}
```

Atualize a `UseCaseConfig` (agora com as duas camadas):

```java
    @Bean
    ReceivePaymentUseCase receivePaymentUseCase(PaymentRepository repository,
                                                PaymentEventPublisher publisher,
                                                PaymentReviewPolicy reviewPolicy,
                                                Clock clock,
                                                TransactionTemplate transactionTemplate,
                                                MeterRegistry meterRegistry) {
        ReceivePaymentUseCase core = new ReceivePaymentService(repository, publisher, reviewPolicy, clock);
        ReceivePaymentUseCase transactional = new TransactionalReceivePaymentUseCase(core, transactionTemplate);
        return new MetricsReceivePaymentUseCase(transactional, meterRegistry);
    }
```

**O que está acontecendo**

- **`TransactionTemplate.execute(...)`** abre a transação, roda o bloco e faz `COMMIT`. Se o bloco lançar `RuntimeException`, faz `ROLLBACK` e relança. É o `@Transactional` escrito "à mão", e funciona sobre um objeto que **não** é bean (o core).
- **Por que não `@Transactional` no serviço do core?** Seria importar Spring para dentro do `application`. O decorator mantém o core puro: a transação é uma preocupação **da borda de composição**.
- **A ordem das camadas importa**: `Metrics( Transactional( Service ) )`. A métrica mede o tempo **inclusive** o commit.
- **Dentro dessa transação ocorrem juntos**: `repository.save(payment)` (que **entra** na transação por ser `REQUIRED`) e `publisher.publish(event)`. Rollback desfaz os dois.
- **O caso do duplicado simultâneo continua funcionando**: o `insertIfAbsent` da PH-2 não gera erro SQL ao perder a corrida; o serviço captura `DuplicatePaymentException`, consulta o vencedor **dentro da mesma transação** (que segue válida) e responde `duplicate = true`, sem gravar no outbox.
- **A leitura do vencedor** enxerga o registro do outro? Com o isolamento padrão do PostgreSQL (`READ COMMITTED`), cada consulta vê o que já foi confirmado. O conflito só termina depois que a outra transação confirma, então o `SELECT` seguinte o encontra.

---

### PH-9.5 — Relay (agendado)

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/outbox/OutboxMessageSender.java -->
```java
package com.v1.paymenthub.adapter.out.outbox;

/** Envia o payload JSON de um evento ao broker. Lança exceção se não conseguir. */
public interface OutboxMessageSender {

    void send(String json);
}
```

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/messaging/CamelOutboxMessageSender.java -->
```java
package com.v1.paymenthub.adapter.out.messaging;

import com.v1.paymenthub.adapter.out.outbox.OutboxMessageSender;
import org.apache.camel.ProducerTemplate;
import org.springframework.stereotype.Component;

@Component
public class CamelOutboxMessageSender implements OutboxMessageSender {

    private final ProducerTemplate producerTemplate;

    public CamelOutboxMessageSender(ProducerTemplate producerTemplate) {
        this.producerTemplate = producerTemplate;
    }

    @Override
    public void send(String json) {
        producerTemplate.sendBody(OutboxPublishRoute.ENDPOINT, json);
    }
}
```

Substitua o conteúdo de `PaymentEventPublishRoute` (PH-4) por esta rota, **sem** dead letter (apague o arquivo antigo e o `PaymentEventDeadLetterIT`):

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/messaging/OutboxPublishRoute.java -->
```java
package com.v1.paymenthub.adapter.out.messaging;

import org.apache.camel.builder.RouteBuilder;
import org.springframework.stereotype.Component;

import static com.v1.paymenthub.config.MessagingNames.EXCHANGE_EVENTS;
import static com.v1.paymenthub.config.MessagingNames.ROUTING_KEY_PROCESSED;

@Component
public class OutboxPublishRoute extends RouteBuilder {

    public static final String ENDPOINT = "direct:publish-outbox-event";

    @Override
    public void configure() {
        // Sem retry nem dead letter aqui: o relay do outbox é o dono das tentativas.
        // Se esta rota "tratasse" a falha, o relay marcaria como publicado um evento que nunca saiu.
        from(ENDPOINT)
                .routeId("publish-outbox-event")
                .errorHandler(noErrorHandler())
                .to("spring-rabbitmq:" + EXCHANGE_EVENTS + "?routingKey=" + ROUTING_KEY_PROCESSED);
    }
}
```

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/outbox/OutboxRelay.java -->
```java
package com.v1.paymenthub.adapter.out.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "paymenthub.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private final SpringDataOutboxRepository repository;
    private final OutboxMessageSender sender;
    private final Clock clock;
    private final int batchSize;
    private final int maxAttempts;
    private final Duration retention;

    public OutboxRelay(SpringDataOutboxRepository repository,
                       OutboxMessageSender sender,
                       Clock clock,
                       @Value("${paymenthub.outbox.batch-size:50}") int batchSize,
                       @Value("${paymenthub.outbox.max-attempts:10}") int maxAttempts,
                       @Value("${paymenthub.outbox.retention:7d}") Duration retention) {
        this.repository = repository;
        this.sender = sender;
        this.clock = clock;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
        this.retention = retention;
    }

    @Scheduled(fixedDelayString = "${paymenthub.outbox.poll-interval-ms:1000}")
    @Transactional
    public void publishPending() {
        List<OutboxEventEntity> batch = repository.lockPending(batchSize, maxAttempts);
        for (OutboxEventEntity event : batch) {
            try {
                sender.send(event.getPayload());
                event.markPublished(clock.instant());
            } catch (RuntimeException e) {
                event.markFailed(e.getMessage());
                log.warn("Outbox event {} failed (attempt {}): {}", event.getId(), event.getAttempts(), e.getMessage());
                if (event.getAttempts() >= maxAttempts) {
                    log.error("Outbox event {} parked after {} attempts", event.getId(), event.getAttempts());
                }
                break;
            }
        }
    }

    @Scheduled(cron = "${paymenthub.outbox.cleanup-cron:0 0 3 * * *}")
    @Transactional
    public void deletePublishedOlderThanRetention() {
        int deleted = repository.deletePublishedBefore(clock.instant().minus(retention));
        if (deleted > 0) {
            log.info("Outbox cleanup removed {} published events", deleted);
        }
    }
}
```

<!-- file: src/main/java/com/v1/paymenthub/config/SchedulingConfig.java -->
```java
package com.v1.paymenthub.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class SchedulingConfig {
}
```

Acrescente ao `application.yml`:

```yaml
spring:
  rabbitmq:
    connection-timeout: 5s     # não esperar 60 s por um broker inalcançável

paymenthub:
  outbox:
    enabled: true
    poll-interval-ms: 1000
    batch-size: 50
    max-attempts: 10
    retention: 7d
    cleanup-cron: "0 0 3 * * *"
```

**O que está acontecendo**

- **`@Scheduled(fixedDelayString = ...)`**: executa o método, **espera** o intervalo **depois que terminou** e executa de novo. Diferente de `fixedRate`, nunca sobrepõe execuções na mesma instância.
- **`@EnableScheduling`** liga o mecanismo (sem ele, `@Scheduled` é ignorado em silêncio).
- **`@Transactional` no método agendado**: o `lockPending` com `FOR UPDATE` **exige** transação, e as alterações nas entidades (`markPublished`, `markFailed`) são gravadas no `COMMIT`.
- **O `catch (RuntimeException)` fica dentro do laço, e a transação ainda faz commit**: o `markFailed` (tentativa contada, erro registrado) **precisa** ser gravado. Por isso a exceção não sobe.
- **`break` no primeiro erro**: protege contra N timeouts seguidos e preserva a ordem.
- **Estacionamento sem código extra**: a consulta filtra `attempts < maxAttempts`. A linha estacionada fica visível para o operador (`select * from outbox_events where published_at is null and attempts >= 10`). Para reprocessar, `update outbox_events set attempts = 0 where id = ...`.
- **O `ObjectMapper`, `Clock` e `ProducerTemplate` são injetados**, então o relay é testável com um `OutboxMessageSender` falso.
- **O relay é "pelo menos uma vez"**: se a mensagem sair, mas o `COMMIT` falhar logo depois, o evento será reenviado. Por isso o `eventId` existe: **o consumidor precisa ser idempotente**.
- **`spring.rabbitmq.connection-timeout`**: sem um limite razoável, um broker inalcançável prende o relay por muito tempo.
- **Limpeza**: um `@Scheduled` com `cron` (segundos minuto hora dia mês dia-da-semana). Diariamente às 03:00, remove os publicados com mais de 7 dias.
- **Configuração de teste**: crie `src/test/resources/application.properties` com `paymenthub.outbox.poll-interval-ms=200`. Este arquivo **soma** ao `application.yml` principal, ao contrário de um `application.yml` de teste, que o **substituiria**.

---

### PH-9.6 — Ajustar os testes antigos

- **`PaymentEventDeadLetterIT`** (PH-4): apague. O comportamento de falha agora é do relay (PH-9.7).
- **`PaymentEventFlowIT`** (PH-4):
  - apague o teste `shouldPublishEventAsJsonToProcessedQueue` (chamava `publisher.publish` direto, e o `MANDATORY` agora exige transação);
  - no teste do webhook, a mensagem passa a chegar **pelo relay**, de forma assíncrona. O `rabbit.receive(QUEUE_PROCESSED, 5_000)` já espera até 5 s, e com o intervalo de 200 ms do teste isso basta.
- Os demais `*IT` continuam como estão.

---

### PH-9.7 — Testes do outbox

<!-- file: src/test/java/com/v1/paymenthub/adapter/out/outbox/OutboxAtomicityIT.java -->
```java
package com.v1.paymenthub.adapter.out.outbox;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.support.RabbitContainerConfig;
import com.v1.paymenthub.support.TestContainersConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@SpringBootTest(properties = "paymenthub.outbox.enabled=false")
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
class OutboxAtomicityIT {

    @Autowired
    ReceivePaymentUseCase useCase;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoSpyBean
    PaymentEventPublisher publisher;

    private ReceivePaymentCommand command(String externalId) {
        return new ReceivePaymentCommand("provider-a", externalId, new BigDecimal("42.00"), "BRL");
    }

    private Integer payments(String externalId) {
        return jdbc.queryForObject("SELECT count(*) FROM payments WHERE external_id = ?", Integer.class, externalId);
    }

    private Integer pendingOutbox(String externalId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM outbox_events o JOIN payments p ON p.id = o.aggregate_id
                 WHERE p.external_id = ? AND o.published_at IS NULL""", Integer.class, externalId);
    }

    @Test
    void shouldStorePaymentAndPendingOutboxEventTogether() {
        useCase.execute(command("ob-1"));

        assertThat(payments("ob-1")).isEqualTo(1);
        assertThat(pendingOutbox("ob-1")).isEqualTo(1);
    }

    @Test
    void shouldRollBackPaymentWhenOutboxWriteFails() {
        doThrow(new IllegalStateException("outbox unavailable")).when(publisher).publish(any());

        assertThatThrownBy(() -> useCase.execute(command("ob-2")))
                .isInstanceOf(IllegalStateException.class);

        assertThat(payments("ob-2")).isZero();
    }

    @Test
    void shouldNotWriteOutboxTwiceForDuplicateEvent() {
        useCase.execute(command("ob-3"));
        useCase.execute(command("ob-3"));

        assertThat(payments("ob-3")).isEqualTo(1);
        assertThat(pendingOutbox("ob-3")).isEqualTo(1);
    }
}
```

<!-- file: src/test/java/com/v1/paymenthub/adapter/out/outbox/OutboxPublisherTransactionIT.java -->
```java
package com.v1.paymenthub.adapter.out.outbox;

import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.domain.event.PaymentProcessedEvent;
import com.v1.paymenthub.domain.model.Money;
import com.v1.paymenthub.domain.model.PaymentId;
import com.v1.paymenthub.domain.model.PaymentStatus;
import com.v1.paymenthub.support.RabbitContainerConfig;
import com.v1.paymenthub.support.TestContainersConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.IllegalTransactionStateException;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "paymenthub.outbox.enabled=false")
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
class OutboxPublisherTransactionIT {

    @Autowired
    PaymentEventPublisher publisher;

    @Test
    void shouldRefuseToPublishOutsideATransaction() {
        PaymentProcessedEvent event = new PaymentProcessedEvent(
                PaymentId.newId(), "provider-a", "ob-4",
                Money.of(new BigDecimal("1.00"), "BRL"), PaymentStatus.CONFIRMED,
                Instant.parse("2026-01-01T10:00:00Z"));

        assertThatThrownBy(() -> publisher.publish(event))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
```

<!-- file: src/test/java/com/v1/paymenthub/adapter/out/outbox/OutboxRelayIT.java -->
```java
package com.v1.paymenthub.adapter.out.outbox;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.support.RabbitContainerConfig;
import com.v1.paymenthub.support.TestContainersConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static com.v1.paymenthub.config.MessagingNames.QUEUE_PROCESSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
class OutboxRelayIT {

    @Autowired
    ReceivePaymentUseCase useCase;

    @Autowired
    RabbitTemplate rabbit;

    @Autowired
    AmqpAdmin amqpAdmin;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void purge() {
        amqpAdmin.purgeQueue(QUEUE_PROCESSED);
    }

    @Test
    void shouldPublishPendingEventAndMarkItPublished() {
        useCase.execute(new ReceivePaymentCommand("provider-a", "relay-1", new BigDecimal("15.00"), "BRL"));

        Message message = rabbit.receive(QUEUE_PROCESSED, 10_000);

        assertThat(message).isNotNull();
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        assertThat(body).contains("\"externalId\":\"relay-1\"").contains("\"eventId\":\"");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM outbox_events o JOIN payments p ON p.id = o.aggregate_id
                 WHERE p.external_id = 'relay-1' AND o.published_at IS NOT NULL""", Integer.class)).isEqualTo(1));
    }
}
```

<!-- file: src/test/java/com/v1/paymenthub/adapter/out/outbox/OutboxRelayFailureIT.java -->
```java
package com.v1.paymenthub.adapter.out.outbox;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.support.RabbitContainerConfig;
import com.v1.paymenthub.support.TestContainersConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = {"paymenthub.outbox.max-attempts=3", "paymenthub.outbox.poll-interval-ms=100"})
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
class OutboxRelayFailureIT {

    @Autowired
    ReceivePaymentUseCase useCase;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    OutboxMessageSender sender;

    @Test
    void shouldKeepEventPendingCountAttemptsAndParkAfterMaxAttempts() {
        doThrow(new IllegalStateException("broker down")).when(sender).send(anyString());

        useCase.execute(new ReceivePaymentCommand("provider-a", "relay-fail", new BigDecimal("9.00"), "BRL"));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Map<String, Object> row = jdbc.queryForMap("""
                    SELECT o.attempts, o.published_at, o.last_error
                      FROM outbox_events o JOIN payments p ON p.id = o.aggregate_id
                     WHERE p.external_id = 'relay-fail'""");
            assertThat(row.get("published_at")).isNull();
            assertThat(((Number) row.get("attempts")).intValue()).isEqualTo(3);
            assertThat((String) row.get("last_error")).contains("broker down");
        });

        // Estacionado: depois de max-attempts o relay para de tentar (a contagem fica em 3).
        verify(sender, after(500).times(3)).send(anyString());
    }
}
```

**O que está acontecendo**

- **`OutboxAtomicityIT` com `outbox.enabled=false`**: desliga o relay, para o teste enxergar a linha **pendente** sem o relay publicá-la no meio da asserção.
- **`@MockitoSpyBean`**: embrulha o bean **real** e permite sobrescrever só algum comportamento. No teste de rollback, o `publish` lança exceção **depois** de o serviço já ter chamado `repository.save`. A asserção `payments = 0` prova que o **rollback desfez o pagamento**. Esta é a propriedade central do outbox.
- **Duplicado**: o segundo `execute` não cria pagamento nem outbox: 1 e 1.
- **`OutboxPublisherTransactionIT` é uma classe à parte de propósito**: sem o spy, o `publisher` é o bean real, e chamá-lo fora de qualquer transação lança `IllegalTransactionStateException` (o `MANDATORY` em ação).
- **`OutboxRelayIT`**: ponta a ponta com RabbitMQ real. A mensagem chega **depois**, de forma assíncrona, com `eventId`, e a linha ganha `published_at`.
- **`OutboxRelayFailureIT`**: `@MockitoBean` substitui o `OutboxMessageSender` por um mock que sempre falha. O relay incrementa `attempts` até **3** (o `max-attempts` do teste), mantém `published_at` nulo e registra `last_error`. A verificação final com `after(500).times(3)` prova que, **depois de estacionado**, ele **para** de tentar.
- **Cada classe de teste tem propriedades diferentes**, então cada uma ganha **seu próprio contexto e seu próprio banco** (o Testcontainers está declarado como bean do contexto). Isso isola os testes, ao custo de subir containers de novo.

---

## 8. Definition of Done

- [ ] `mvn verify` verde, com `OutboxAtomicityIT`, `OutboxPublisherTransactionIT`, `OutboxRelayIT` e `OutboxRelayFailureIT`
- [ ] Rollback provado: a falha no outbox deixa **zero** pagamentos
- [ ] Teste manual: `docker compose stop rabbitmq`, envie um webhook assinado (201), veja a linha pendente com `attempts` subindo no log do relay, `docker compose start rabbitmq` e veja a mensagem chegar sozinha em `payments.processed`
- [ ] Consulta `select count(*) from outbox_events where published_at is null` volta a 0 depois
- [ ] `CamelPaymentEventPublisher`, `PaymentEventPublishRoute` e `PaymentEventDeadLetterIT` removidos
- [ ] `domain`/`application` **sem** `@Transactional` nem Spring (o `ArchitectureTest` garante)
- [ ] [Arquitetura](../arquitetura/ARQUITETURA.md#limitações-conhecidas) atualizada: limitação "save + publish não atômico" marcada como resolvida
- [ ] Commit: `feat(outbox): transactional outbox with scheduled relay`
- [ ] Você consegue explicar por que o consumidor precisa ser idempotente mesmo com o outbox

## 9. Glossário desta story

| Conceito | Onde apareceu |
|---|---|
| Transação local, ACID, atomicidade | pagamento e outbox juntos |
| Por que não 2PC entre banco e broker | seção 1 |
| `TransactionTemplate` | decorator transacional |
| `Propagation.MANDATORY` e `REQUIRED` | publisher e adaptador |
| `SELECT ... FOR UPDATE SKIP LOCKED` | fila no banco com concorrência |
| Índice parcial | `idx_outbox_events_pending` |
| `@Scheduled`, `fixedDelay`, `cron` | relay e limpeza |
| *Dirty checking* do JPA | `markPublished` sem `save` |
| Entrega "pelo menos uma vez" e idempotência do consumidor | `eventId` |
| JPQL versus SQL nativo | limpeza versus `lockPending` |
| `@MockitoSpyBean` / `@MockitoBean` | testes de falha |

## 10. Armadilhas comuns

1. **Publicar no broker dentro da transação** "para ficar simples": se o `COMMIT` falhar depois do envio, o evento sai de algo que não existe. O outbox existe para evitar isso.
2. **Rota de publicação com dead letter "engolindo" o erro**: o relay marca como publicado algo que não saiu. A rota do relay **precisa** deixar a exceção subir.
3. **Esquecer `@EnableScheduling`**: o relay nunca roda e **nenhum erro aparece**.
4. **Relay sem transação ou sem `FOR UPDATE SKIP LOCKED`**: duas instâncias publicam o mesmo evento, ou se bloqueiam.
5. **Consumidor não idempotente**: o outbox entrega **pelo menos uma vez**, então repetições existem. Deduplique pelo `eventId`.
6. **Esperar ordem global**: com várias instâncias do relay, a ordem entre eventos distintos não é garantida (a de um mesmo pagamento é, porque só há um evento por pagamento nesta story).
7. **Transação longa no relay**: o lote é publicado **dentro** da transação (as linhas ficam travadas durante os envios). Lote grande + broker lento = transação longa. Mantenha o lote pequeno e o `connection-timeout` curto.
8. **Tabela crescendo para sempre**: sem a limpeza, o outbox vira o maior objeto do banco.
9. **Linhas estacionadas esquecidas**: crie um alerta/painel (`count(*)` de `attempts >= max-attempts`) para alguém olhar. Uma métrica Micrometer (gauge) é o próximo passo natural.
10. **Chamar o publisher de outbox fora de transação**: o `MANDATORY` existe para falhar alto. Não troque por `REQUIRED` para "fazer o erro sumir".
11. **Sem *publisher confirms***: mesmo com o outbox, "enviado" ainda significa "entregue ao cliente AMQP". Para garantia forte, habilite confirms (evolução).
12. **Mudar o formato do payload sem versionar**: eventos antigos pendentes no outbox têm o formato antigo. Acrescente um campo `version` no payload antes de a primeira mudança incompatível.

## 11. Próximos passos (depois da PH-9)

A espinha dorsal está completa: **entrada multicanal, core puro, persistência, publicação confiável, qualidade, CI, segurança e observabilidade**. Evoluções que fazem sentido, em ordem de custo-benefício:

1. **Consumidor idempotente** dos eventos (um segundo serviço pequeno) para fechar o ciclo do "pelo menos uma vez".
2. **Gauge de linhas estacionadas** do outbox e alerta no Grafana.
3. **Transição de status** (`UNDER_REVIEW` → `CONFIRMED`/`FAILED`) por API de operação, com a operação de *update* na porta e um evento novo.
4. **Debezium (CDC)** no lugar do *polling* do relay.
5. **Cache com Redis** (o perfil `cache` do compose já existe) para consultas de leitura.
6. **Testes de contrato** (por exemplo, Spring Cloud Contract ou Pact) para os payloads do Provedor A e do evento publicado.
7. **Testes de carga** (k6 ou Gatling) mirando a corrida e o relay.
