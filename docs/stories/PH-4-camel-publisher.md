# PH-4 — Camel: publisher de eventos no RabbitMQ, retry e DLQ

[← Índice das stories](README.md) · [Anterior: PH-3](PH-3-entrada-http.md) · [Próxima: PH-5](PH-5-provedores-b-c.md)

| Campo | Valor |
|---|---|
| Tipo | Story |
| Épico | PH — Hub de integração de pagamentos |
| Prioridade | Alta |
| Estimativa | 6 a 8 horas |
| Pré-requisito | PH-3 concluída, RabbitMQ do `docker compose` no ar |
| Labels | `camel` `rabbitmq` `messaging` `retry` `dlq` `jackson3` |

## 1. Contexto

Quando um pagamento é processado, outros sistemas precisam saber. O hub publica um **evento neutro** (`payment.processed`) numa exchange do RabbitMQ. É aqui que o Apache Camel entra de verdade: rota, serialização JSON, tentativas repetidas com espera crescente (retry com backoff) e uma **fila de mensagens mortas** (DLQ) para o que não deu certo.

O core **não muda**. Ele continua chamando `PaymentEventPublisher.publish(event)`. Só trocamos a implementação provisória (`LoggingPaymentEventPublisher`) por uma que usa Camel.

## 2. Objetivo

1. Declarar a topologia do RabbitMQ (exchanges, filas, bindings, DLQ) por código.
2. Publicar `PaymentProcessedEvent` como JSON em `payments` com routing key `payment.processed`.
3. Em falha: tentar de novo com backoff exponencial e, esgotadas as tentativas, enviar a mensagem para `payments.dlq` com o motivo.
4. Provar tudo com um RabbitMQ real em container.

## 3. Fora de escopo

- Consumo de filas e arquivos (PH-5).
- Garantia de que "salvou no banco" e "publicou" acontecem juntos (PH-9, outbox).
- Publisher confirms do broker. Sem eles, "enviado" significa "entregue ao cliente AMQP", não "confirmado pelo broker".

## 4. Decisões de design

| Decisão | Motivo |
|---|---|
| Topologia declarada por **Spring AMQP** (`Declarables`), não pelo Camel | Um único dono da topologia. Se Camel e Spring declararem a mesma fila com argumentos diferentes, o RabbitMQ rejeita (`PRECONDITION_FAILED`) |
| Consumidores Camel usam `autoDeclare=false` (PH-5) | Mesma razão |
| Payload próprio (`PaymentProcessedPayload`), não o `PaymentProcessedEvent` | O contrato publicado para outros sistemas não pode mudar só porque o domínio mudou |
| Dinheiro e datas como **string** no JSON (`"150.00"`, ISO-8601) | Evita perda de precisão e depender de configuração de serialização |
| `eventId` no payload | Quem consome pode deduplicar (entrega pode repetir) |
| Rota `direct:publish-payment-event` com `deadLetterChannel` | A rota é a única dona de retry e DLQ; o adaptador só chama |
| `useOriginalMessage()` | O DLQ recebe o payload original, não um estado intermediário da rota |
| A rota da DLQ **não** tem error handler próprio | Se publicar na DLQ também falhar, o erro **sobe** para quem chamou. Falhar alto é melhor que perder a mensagem calado |
| Jackson 3 via `camel-jackson3-starter`, reaproveitando o `JsonMapper` do Spring | Boot 4 usa Jackson 3. **Nunca** misture `camel-jackson-starter` e `camel-jackson3-starter` (falha na subida) |

## 5. Critérios de aceite

```gherkin
Cenário: Topologia é criada
  Quando a aplicação conecta ao RabbitMQ
  Então existem as exchanges payments, payments.in e payments.dlx
  E as filas payments.processed, payments.incoming e payments.dlq com seus bindings

Cenário: Evento publicado
  Dado um pagamento confirmado de 150.00 BRL do provider-a
  Quando o evento é publicado
  Então uma mensagem JSON chega em payments.processed
  E traz provider, status, amount "150.00" e um eventId

Cenário: Webhook gera um único evento
  Quando o Provedor A envia um evento novo e depois o repete
  Então payments.processed recebe 1 mensagem (o duplicado não publica)

Cenário: Falha temporária é repetida
  Dado que o envio ao broker falha
  Então a rota tenta novamente com espera crescente antes de desistir

Cenário: Falha persistente vai para a DLQ
  Dado que todas as tentativas falharam
  Então a mensagem original chega em payments.dlq com o cabeçalho x-failure-reason

Cenário: O core continua puro
  Então nada em domain ou application foi alterado nesta story
```

## 6. Mapa: como tudo se conecta

```mermaid
flowchart LR
    SVC["ReceivePaymentService<br/>(core)"] --> PORT[["PaymentEventPublisher"]]
    PORT -.-> AD["CamelPaymentEventPublisher"]
    AD -->|"sendBody"| R1["rota publish-payment-event"]
    R1 -->|"marshal JSON"| EX{{"exchange payments<br/>(topic)"}}
    EX -->|"payment.processed"| QP[("payments.processed")]
    R1 -.->|"falha após retries"| R2["rota payment-event-dead-letter"]
    R2 --> DLX{{"exchange payments.dlx"}}
    DLX --> DLQ[("payments.dlq")]

    classDef core fill:#e6f4ea,stroke:#2f855a,color:#111;
    classDef adapter fill:#e8f0fe,stroke:#3b5bdb,color:#111;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class SVC,PORT core;
    class AD,R1,R2 adapter;
    class EX,QP,DLX,DLQ infra;
```

### Topologia completa (declarada nesta story, usada também na PH-5)

```mermaid
flowchart LR
    PC["Provedor C"] -->|"key: incoming"| EXIN{{"payments.in<br/>(direct)"}}
    EXIN --> QIN[("payments.incoming<br/>x-dead-letter-exchange=payments.dlx<br/>x-dead-letter-routing-key=payments.dlq")]
    HUB["Hub"] -->|"key: payment.processed"| EXP{{"payments<br/>(topic)"}}
    EXP --> QPR[("payments.processed")]
    QIN -.->|"rejeitada sem requeue"| DLX{{"payments.dlx<br/>(direct)"}}
    HUB -.->|"falha"| DLX
    DLX -->|"key: payments.dlq"| QDLQ[("payments.dlq")]

    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class EXIN,QIN,EXP,QPR,DLX,QDLQ infra;
```

### Retry e DLQ na rota de publicação

```mermaid
sequenceDiagram
    participant A as CamelPaymentEventPublisher
    participant R as Rota publish-payment-event
    participant B as RabbitMQ
    participant D as Rota payment-event-dead-letter

    A->>R: sendBody(payload)
    R->>B: publica (tentativa 1)
    B--xR: erro de conexão
    Note over R: espera 500 ms
    R->>B: publica (tentativa 2)
    B--xR: erro
    Note over R: espera 1000 ms
    R->>B: publica (tentativa 3)
    B--xR: erro
    R->>D: mensagem original + exceção
    D->>B: publica em payments.dlx (key payments.dlq)
    B-->>D: ok
    D-->>R: ok
    R-->>A: retorna normalmente (tratada)
```

## 7. Subtasks

### PH-4.1 — Dependências

No `pom.xml`, em `<dependencies>`:

```xml
<!-- Conexão com RabbitMQ (ConnectionFactory configurada por spring.rabbitmq.*) -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-amqp</artifactId>
</dependency>

<!-- Camel: componente spring-rabbitmq: e JSON com Jackson 3 -->
<dependency>
    <groupId>org.apache.camel.springboot</groupId>
    <artifactId>camel-spring-rabbitmq-starter</artifactId>
</dependency>
<dependency>
    <groupId>org.apache.camel.springboot</groupId>
    <artifactId>camel-jackson3-starter</artifactId>
</dependency>

<!-- Testes -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-amqp-test</artifactId>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>org.testcontainers</groupId>
    <artifactId>testcontainers-rabbitmq</artifactId>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>org.apache.camel</groupId>
    <artifactId>camel-test-spring-junit6</artifactId>
    <scope>test</scope>
</dependency>
```

Sem `<version>`: o `camel-spring-boot-bom` (Camel) e o parent do Spring Boot (resto) já gerenciam.

> **A confirmar:** `spring-boot-starter-amqp-test`. Se o Maven não encontrar, remova (o starter de teste é opcional aqui) e rode `mvn dependency:tree` para conferir o que veio. Confirme também os nomes no [start.spring.io](https://start.spring.io).

Verifique que **só um** starter Jackson do Camel está presente:

```bash
mvn dependency:tree | grep -i "camel.*jackson"
# deve aparecer apenas camel-jackson3 (nunca camel-jackson sem o 3)
```

---

### PH-4.2 — Configuração

Acrescente ao `application.yml`:

```yaml
camel:
  springboot:
    name: payment-hub
  dataformat:
    jackson:
      # reaproveita o JsonMapper (Jackson 3) do Spring em vez de criar outro
      auto-discover-object-mapper: true

paymenthub:
  messaging:
    publish:
      max-redeliveries: 3
      redelivery-delay-ms: 500
```

O `spring-boot-docker-compose` descobre o RabbitMQ do seu `docker-compose.yml` e configura `spring.rabbitmq.*` sozinho. Para configurar na mão:

```yaml
spring:
  rabbitmq:
    host: localhost
    port: 5672
    username: ${RABBITMQ_USER:paymenthub}
    password: ${RABBITMQ_PASSWORD:paymenthub}
```

**O que está acontecendo**

- **`auto-discover-object-mapper: true`**: o Boot 4 não cria mais o `ObjectMapper` de Jackson 2. O Camel precisa de um mapper e, com esta opção, usa o `JsonMapper` do Spring (exige exatamente um bean Jackson 3 no contexto). Assim `spring.jackson.*` vale para HTTP **e** para o Camel.
- **`paymenthub.messaging.publish.*`**: parâmetros de retry fora do código, para o teste usar espera curta.

---

### PH-4.3 — Nomes da topologia

<!-- file: src/main/java/com/v1/paymenthub/config/MessagingNames.java -->
```java
package com.v1.paymenthub.config;

public final class MessagingNames {

    public static final String EXCHANGE_EVENTS = "payments";
    public static final String EXCHANGE_INCOMING = "payments.in";
    public static final String EXCHANGE_DEAD_LETTER = "payments.dlx";

    public static final String QUEUE_PROCESSED = "payments.processed";
    public static final String QUEUE_INCOMING = "payments.incoming";
    public static final String QUEUE_DEAD_LETTER = "payments.dlq";

    public static final String ROUTING_KEY_PROCESSED = "payment.processed";
    public static final String ROUTING_KEY_INCOMING = "incoming";
    public static final String ROUTING_KEY_DEAD_LETTER = "payments.dlq";

    private MessagingNames() {
    }
}
```

**O que está acontecendo**

- **Constantes em um lugar só**: um erro de digitação num nome de fila vira falha silenciosa (mensagem some). Com constante, o compilador pega.
- **Construtor privado + `final`**: classe utilitária que ninguém instancia nem estende.
- **Fica em `config`**, porque tanto o adaptador de saída (publica) quanto o de entrada (consome, PH-5) precisam dos nomes, e adaptadores não devem depender um do outro.

---

### PH-4.4 — Topologia no código

<!-- file: src/main/java/com/v1/paymenthub/config/RabbitTopologyConfig.java -->
```java
package com.v1.paymenthub.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.v1.paymenthub.config.MessagingNames.*;

@Configuration
public class RabbitTopologyConfig {

    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(EXCHANGE_EVENTS, true, false);
    }

    @Bean
    DirectExchange incomingExchange() {
        return new DirectExchange(EXCHANGE_INCOMING, true, false);
    }

    @Bean
    DirectExchange deadLetterExchange() {
        return new DirectExchange(EXCHANGE_DEAD_LETTER, true, false);
    }

    @Bean
    Queue processedQueue() {
        return QueueBuilder.durable(QUEUE_PROCESSED).build();
    }

    @Bean
    Queue incomingQueue() {
        return QueueBuilder.durable(QUEUE_INCOMING)
                .deadLetterExchange(EXCHANGE_DEAD_LETTER)
                .deadLetterRoutingKey(ROUTING_KEY_DEAD_LETTER)
                .build();
    }

    @Bean
    Queue deadLetterQueue() {
        return QueueBuilder.durable(QUEUE_DEAD_LETTER).build();
    }

    @Bean
    Binding processedBinding() {
        return BindingBuilder.bind(processedQueue()).to(eventsExchange()).with(ROUTING_KEY_PROCESSED);
    }

    @Bean
    Binding incomingBinding() {
        return BindingBuilder.bind(incomingQueue()).to(incomingExchange()).with(ROUTING_KEY_INCOMING);
    }

    @Bean
    Binding deadLetterBinding() {
        return BindingBuilder.bind(deadLetterQueue()).to(deadLetterExchange()).with(ROUTING_KEY_DEAD_LETTER);
    }
}
```

**O que está acontecendo**

- **Exchange, fila e binding**: a *exchange* recebe a mensagem e olha a *routing key*; o *binding* diz "mensagens com esta chave vão para esta fila". Publicar numa exchange sem binding compatível **descarta a mensagem sem erro**.
- **`TopicExchange`** em `payments`: permite, no futuro, bindings como `payment.*`. **`DirectExchange`** nas demais: chave exata.
- **`durable = true`**: sobrevive a reinício do broker. Filas `durable` guardam mensagens persistentes.
- **A fila de entrada carrega os argumentos de DLQ** (`x-dead-letter-exchange`, `x-dead-letter-routing-key`): quando uma mensagem dela é **rejeitada sem voltar para a fila**, o próprio RabbitMQ a encaminha para `payments.dlx` → `payments.dlq`.
- **Quem declara?** O `RabbitAdmin` (criado pelo Spring Boot) declara todos esses beans quando abre a primeira conexão.
- **Imports `static ...MessagingNames.*`** deixam o código curto. Use com parcimônia: aqui só traz constantes.

---

### PH-4.5 — Payload do evento publicado

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/messaging/PaymentProcessedPayload.java -->
```java
package com.v1.paymenthub.adapter.out.messaging;

import com.v1.paymenthub.domain.event.PaymentProcessedEvent;

import java.util.UUID;

public record PaymentProcessedPayload(
        String eventId,
        String paymentId,
        String provider,
        String externalId,
        String amount,
        String currency,
        String status,
        String occurredAt) {

    public static PaymentProcessedPayload from(PaymentProcessedEvent event) {
        return from(event, UUID.randomUUID());
    }

    public static PaymentProcessedPayload from(PaymentProcessedEvent event, UUID eventId) {
        return new PaymentProcessedPayload(
                eventId.toString(),
                event.paymentId().value().toString(),
                event.provider(),
                event.externalId(),
                event.money().amount().toPlainString(),
                event.money().currency().getCurrencyCode(),
                event.status().name(),
                event.occurredAt().toString());
    }
}
```

**O que está acontecendo**

- **Contrato público versus modelo interno**: o `PaymentProcessedEvent` é do domínio e pode mudar. Este `record` é o que outros times leem. Se os dois divergirem, você muda **este mapeamento**, não o consumidor.
- **Tudo é `String`**: `amount` como `"150.00"` mantém a precisão (número JSON vira `double` em muitos consumidores) e `occurredAt` em ISO-8601 (`2026-01-01T10:00:00Z`) não depende da configuração de datas do Jackson.
- **`toPlainString()`**: `BigDecimal` pode virar notação científica (`1E+2`) em `toString()`. `toPlainString()` nunca.
- **`eventId`**: identifica este evento. Consumidores guardam os ids que já viram para ignorar reentregas. Na PH-9 ele será o id da linha do outbox.
- **Dois `from`**: o simples gera um id novo; o outro aceita um id definido por quem chama.

---

### PH-4.6 — As rotas Camel

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/messaging/PaymentEventPublishRoute.java -->
```java
package com.v1.paymenthub.adapter.out.messaging;

import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import static com.v1.paymenthub.config.MessagingNames.*;

@Component
public class PaymentEventPublishRoute extends RouteBuilder {

    public static final String ENDPOINT = "direct:publish-payment-event";
    public static final String DEAD_LETTER_ENDPOINT = "direct:payment-event-dead-letter";

    private final int maxRedeliveries;
    private final long redeliveryDelayMs;

    public PaymentEventPublishRoute(
            @Value("${paymenthub.messaging.publish.max-redeliveries:3}") int maxRedeliveries,
            @Value("${paymenthub.messaging.publish.redelivery-delay-ms:500}") long redeliveryDelayMs) {
        this.maxRedeliveries = maxRedeliveries;
        this.redeliveryDelayMs = redeliveryDelayMs;
    }

    @Override
    public void configure() {
        errorHandler(deadLetterChannel(DEAD_LETTER_ENDPOINT)
                .maximumRedeliveries(maxRedeliveries)
                .redeliveryDelay(redeliveryDelayMs)
                .useExponentialBackOff()
                .backOffMultiplier(2.0)
                .maximumRedeliveryDelay(10_000)
                .retryAttemptedLogLevel(LoggingLevel.WARN)
                .useOriginalMessage());

        from(ENDPOINT)
                .routeId("publish-payment-event")
                .marshal().json(JsonLibrary.Jackson)
                .to("spring-rabbitmq:" + EXCHANGE_EVENTS + "?routingKey=" + ROUTING_KEY_PROCESSED);

        from(DEAD_LETTER_ENDPOINT)
                .routeId("payment-event-dead-letter")
                .errorHandler(noErrorHandler())
                .setHeader("x-failure-reason", simple("${exception.message}"))
                .marshal().json(JsonLibrary.Jackson)
                .to("spring-rabbitmq:" + EXCHANGE_DEAD_LETTER + "?routingKey=" + ROUTING_KEY_DEAD_LETTER)
                .log(LoggingLevel.ERROR, "payment event sent to DLQ: ${header.x-failure-reason}");
    }
}
```

**O que está acontecendo**

- **`extends RouteBuilder` + `@Component`**: o Camel Spring Boot descobre sozinho os beans `RouteBuilder` e registra as rotas. `configure()` é onde se descreve o fluxo, na DSL do Camel.
- **`from("direct:...")`**: `direct:` é uma "ligação por chamada de método" entre o código Java e a rota, sincrona e em memória. É a **porta de entrada** da rota para quem está no mesmo processo.
- **`.marshal().json(JsonLibrary.Jackson)`**: transforma o `record` em JSON. Com o starter Jackson 3, `JsonLibrary.Jackson` usa Jackson 3 (a documentação do Camel confirma que a DSL não muda).
- **`.to("spring-rabbitmq:payments?routingKey=payment.processed")`**: publica na exchange `payments` com a routing key. O nome depois de `spring-rabbitmq:` é a **exchange**.
- **`deadLetterChannel(...)`**: o error handler "mande para a DLQ quando esgotar as tentativas". As opções:
  - `maximumRedeliveries(3)`: 3 novas tentativas (4 no total).
  - `redeliveryDelay(500)` + `useExponentialBackOff()` + `backOffMultiplier(2.0)`: espera 500 ms, 1 s, 2 s... (limitado por `maximumRedeliveryDelay`). Esperar mais a cada falha dá tempo ao broker de se recuperar sem martelá-lo.
  - `useOriginalMessage()`: a DLQ recebe o payload **original** (antes do `marshal`), e não um estado a meio caminho.
- **Depois de ir para a DLQ, a exceção é considerada "tratada"** (`handled`, padrão do dead letter channel): o chamador **não** recebe erro. A mensagem está segura na `payments.dlq` para análise.
- **A rota da DLQ usa `noErrorHandler()`**: sem isso, uma falha **dentro** da DLQ dispararia o dead letter channel de novo, num laço. Sem handler, o erro sobe ao chamador. É a decisão consciente de "falhar alto".
- **`${exception.message}`** (linguagem Simple do Camel) lê a exceção que causou o desvio e a guarda no cabeçalho `x-failure-reason`, útil para quem for investigar a DLQ.

---

### PH-4.7 — Adaptador de saída

Apague o `LoggingPaymentEventPublisher` (PH-3) e crie:

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/messaging/CamelPaymentEventPublisher.java -->
```java
package com.v1.paymenthub.adapter.out.messaging;

import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.domain.event.PaymentProcessedEvent;
import org.apache.camel.ProducerTemplate;
import org.springframework.stereotype.Component;

@Component
public class CamelPaymentEventPublisher implements PaymentEventPublisher {

    private final ProducerTemplate producerTemplate;

    public CamelPaymentEventPublisher(ProducerTemplate producerTemplate) {
        this.producerTemplate = producerTemplate;
    }

    @Override
    public void publish(PaymentProcessedEvent event) {
        producerTemplate.sendBody(PaymentEventPublishRoute.ENDPOINT, PaymentProcessedPayload.from(event));
    }
}
```

**O que está acontecendo**

- **`ProducerTemplate`** é o "controle remoto" do Camel para código Java: `sendBody(endpoint, body)` entrega uma mensagem a uma rota.
- **O adaptador é o único lugar que conhece o Camel na saída**. O serviço continua chamando a porta e nem sabe que existe RabbitMQ.
- **Tradução na borda**: evento do domínio → payload público, com uma linha.
- **O que acontece em falha**: com retry + DLQ funcionando, `sendBody` volta normalmente (a mensagem foi para a DLQ). Se **até a DLQ falhar**, o Camel lança `CamelExecutionException` e ela chega ao caso de uso. Veja a limitação conhecida na seção 10.

---

### PH-4.8 — Testcontainers do RabbitMQ

<!-- file: src/test/java/com/v1/paymenthub/support/RabbitContainerConfig.java -->
```java
package com.v1.paymenthub.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class RabbitContainerConfig {

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbit() {
        return new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management"));
    }
}
```

Atualize os testes que sobem o contexto completo: no `ProviderAWebhookIT` (PH-3) troque o `@Import` por

```java
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
```

(O `JpaPaymentRepositoryAdapterIT` da PH-2 continua só com Postgres.)

---

### PH-4.9 — Teste do publisher com RabbitMQ real

<!-- file: src/test/java/com/v1/paymenthub/adapter/out/messaging/PaymentEventFlowIT.java -->
```java
package com.v1.paymenthub.adapter.out.messaging;

import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.domain.event.PaymentProcessedEvent;
import com.v1.paymenthub.domain.model.Money;
import com.v1.paymenthub.domain.model.Payment;
import com.v1.paymenthub.support.RabbitContainerConfig;
import com.v1.paymenthub.support.TestContainersConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static com.v1.paymenthub.config.MessagingNames.QUEUE_PROCESSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
class PaymentEventFlowIT {

    @Autowired
    PaymentEventPublisher publisher;

    @Autowired
    RabbitTemplate rabbit;

    @Autowired
    AmqpAdmin amqpAdmin;

    @Autowired
    MockMvc mockMvc;

    @BeforeEach
    void purge() {
        amqpAdmin.purgeQueue(QUEUE_PROCESSED);
    }

    private static String text(Message message) {
        return new String(message.getBody(), StandardCharsets.UTF_8);
    }

    @Test
    void shouldPublishEventAsJsonToProcessedQueue() {
        Payment payment = Payment.receive("provider-a", "evt-pub", Money.of(new BigDecimal("150.00"), "BRL"),
                Instant.parse("2026-01-01T10:00:00Z"));
        payment.confirm(Instant.parse("2026-01-01T10:00:01Z"));

        publisher.publish(PaymentProcessedEvent.from(payment));

        Message message = rabbit.receive(QUEUE_PROCESSED, 5_000);
        assertThat(message).isNotNull();
        assertThat(text(message))
                .contains("\"provider\":\"provider-a\"")
                .contains("\"externalId\":\"evt-pub\"")
                .contains("\"amount\":\"150.00\"")
                .contains("\"currency\":\"BRL\"")
                .contains("\"status\":\"CONFIRMED\"")
                .contains("\"eventId\":\"");
    }

    @Test
    void shouldPublishExactlyOneEventForNewWebhookAndNoneForDuplicate() throws Exception {
        String body = """
                {"eventId":"evt-flow","amount":75.50,"currency":"BRL"}""";

        mockMvc.perform(post("/api/v1/webhooks/provider-a").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        Message first = rabbit.receive(QUEUE_PROCESSED, 5_000);
        assertThat(first).isNotNull();
        assertThat(text(first)).contains("\"externalId\":\"evt-flow\"");

        mockMvc.perform(post("/api/v1/webhooks/provider-a").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        assertThat(rabbit.receive(QUEUE_PROCESSED, 1_000)).isNull();
    }
}
```

**O que está acontecendo**

- **Teste de ponta a ponta de verdade**: webhook HTTP → core → banco → Camel → RabbitMQ real → leitura da fila. Se qualquer elo quebrar (nome de fila, binding, JSON), o teste falha.
- **`RabbitTemplate.receive(queue, timeoutMs)`** lê uma mensagem **da fila** esperando até o timeout. Retorna `null` se nada chegar. Com `null` esperado no segundo caso, 1 s de espera basta para provar que o duplicado **não** publicou.
- **`purgeQueue` no `@BeforeEach`**: o contexto (e o broker) é compartilhado entre testes da classe; sem limpar, mensagens de um teste aparecem em outro. A primeira chamada também abre a conexão, o que dispara a declaração da topologia.
- **Assertivas por `contains` no texto JSON**: simples e legíveis. Se preferir, use o `JsonMapper` para ler o JSON e comparar campo a campo.
- **Este teste prova a topologia** (exchange, binding e fila existem) sem um teste separado.

---

### PH-4.10 — Teste da DLQ (simulando o broker fora do ar)

Para forçar a falha **sem derrubar o container**, usamos o recurso `AdviceWith` do Camel: ele "reescreve" uma rota no teste, trocando o envio ao RabbitMQ por uma exceção.

<!-- file: src/test/java/com/v1/paymenthub/adapter/out/messaging/PaymentEventDeadLetterIT.java -->
```java
package com.v1.paymenthub.adapter.out.messaging;

import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.domain.event.PaymentProcessedEvent;
import com.v1.paymenthub.domain.model.Money;
import com.v1.paymenthub.domain.model.Payment;
import com.v1.paymenthub.support.RabbitContainerConfig;
import com.v1.paymenthub.support.TestContainersConfig;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.model.ToDefinition;
import org.apache.camel.test.spring.junit6.CamelSpringBootTest;
import org.apache.camel.test.spring.junit6.UseAdviceWith;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static com.v1.paymenthub.config.MessagingNames.QUEUE_DEAD_LETTER;
import static com.v1.paymenthub.config.MessagingNames.QUEUE_PROCESSED;
import static org.assertj.core.api.Assertions.assertThat;

@CamelSpringBootTest
@SpringBootTest(properties = {
        "paymenthub.messaging.publish.max-redeliveries=2",
        "paymenthub.messaging.publish.redelivery-delay-ms=50"
})
@UseAdviceWith
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
class PaymentEventDeadLetterIT {

    @Autowired
    CamelContext camelContext;

    @Autowired
    PaymentEventPublisher publisher;

    @Autowired
    RabbitTemplate rabbit;

    @Autowired
    AmqpAdmin amqpAdmin;

    @Test
    void shouldSendOriginalPayloadToDlqWhenPublishKeepsFailing() throws Exception {
        AdviceWith.adviceWith(camelContext, "publish-payment-event", route ->
                route.weaveByType(ToDefinition.class)
                        .replace()
                        .throwException(new IllegalStateException("broker unavailable")));
        camelContext.start();
        amqpAdmin.purgeQueue(QUEUE_PROCESSED);
        amqpAdmin.purgeQueue(QUEUE_DEAD_LETTER);

        Payment payment = Payment.receive("provider-a", "evt-dlq", Money.of(new BigDecimal("10.00"), "BRL"),
                Instant.parse("2026-01-01T10:00:00Z"));
        payment.confirm(Instant.parse("2026-01-01T10:00:01Z"));

        publisher.publish(PaymentProcessedEvent.from(payment));

        Message dead = rabbit.receive(QUEUE_DEAD_LETTER, 5_000);
        assertThat(dead).isNotNull();
        assertThat(new String(dead.getBody(), StandardCharsets.UTF_8)).contains("\"externalId\":\"evt-dlq\"");
        assertThat(rabbit.receive(QUEUE_PROCESSED, 500)).isNull();
    }
}
```

**O que está acontecendo**

- **`@UseAdviceWith`**: diz ao Camel "não inicie o contexto sozinho; eu vou alterar rotas antes". Por isso o teste chama `camelContext.start()` depois do `adviceWith`.
- **`AdviceWith.adviceWith(context, "publish-payment-event", ...)`**: acha a rota pelo `routeId` e troca o único `.to(...)` (o envio ao RabbitMQ) por `throwException`. A rota agora **sempre falha**, como se o broker tivesse caído.
- **Consequência esperada**: o dead letter channel tenta 1 + 2 vezes (espera de 50 ms, dobrando), desiste e chama a rota `payment-event-dead-letter`, que **não está alterada** e publica de verdade na `payments.dlq`. O teste lê a mensagem de lá.
- **`@DirtiesContext(AFTER_CLASS)`**: o `adviceWith` modifica as rotas do contexto. Marcar como "sujo" faz o Spring **descartar** esse contexto no fim da classe, para o próximo teste não herdar rotas quebradas.
- **Por isso `maximumRedeliveries` e `redeliveryDelay` são propriedades**: o teste roda em milissegundos em vez de esperar os 500 ms + 1 s + 2 s de produção.
- **A confirmar**: o pacote `org.apache.camel.test.spring.junit6` das anotações `CamelSpringBootTest` (confirmado na documentação) e `UseAdviceWith` (por simetria com o `junit5`). Se o import de `UseAdviceWith` não resolver, use o autocomplete do IntelliJ.

---

### PH-4.11 — Verificação manual no painel do RabbitMQ

```bash
docker compose up -d
mvn spring-boot:run
curl -i -X POST http://localhost:8080/api/v1/webhooks/provider-a \
  -H 'Content-Type: application/json' \
  -d '{"eventId":"evt-manual","amount":150.00,"currency":"BRL"}'
```

Abra `http://localhost:15672` (usuário e senha do seu `.env`): em **Exchanges** veja `payments`, `payments.in`, `payments.dlx`; em **Queues** veja `payments.processed` com 1 mensagem (**Get messages** mostra o JSON), `payments.incoming` e `payments.dlq`.

Para ver o retry e a DLQ de verdade: `docker compose stop rabbitmq`, envie outro webhook e observe nos logs as tentativas com `WARN`; depois `docker compose start rabbitmq` e consulte a `payments.dlq`. (Sem o broker, a DLQ também falha: o webhook devolve **500**. Veja a seção 10.)

---

## 8. Definition of Done

- [ ] `mvn verify` verde (`PaymentEventFlowIT` e `PaymentEventDeadLetterIT` com Docker rodando)
- [ ] `mvn dependency:tree` mostra só `camel-jackson3*`
- [ ] Painel do RabbitMQ mostra as 3 exchanges e 3 filas com os bindings da seção 6
- [ ] `LoggingPaymentEventPublisher` removido
- [ ] Nenhuma classe de `domain`/`application` mudou nesta story
- [ ] Nenhum tipo do Camel (`Exchange`, `ProducerTemplate`) fora de `adapter`
- [ ] Commit: `feat(messaging): publish payment events via camel with retry and dlq`
- [ ] Você consegue explicar a diferença entre exchange, fila, binding e routing key

## 9. Glossário Java e Camel desta story

| Conceito | Onde apareceu |
|---|---|
| Rota (`from ... to`) e `RouteBuilder` | `PaymentEventPublishRoute` |
| `direct:` (ligação síncrona em memória) | entrada da rota |
| `ProducerTemplate` | adaptador de saída |
| `marshal` / DataFormat (Jackson 3) | rota |
| Error handler: `deadLetterChannel`, redelivery, backoff | rota |
| `handled` (exceção tratada) | dead letter channel |
| Linguagem Simple (`${exception.message}`) | cabeçalho de falha |
| Exchange, fila, binding, routing key, DLX | topologia |
| `Declarables` pelo Spring AMQP (`@Bean Queue/Exchange/Binding`) | `RabbitTopologyConfig` |
| `@Value` com valor padrão | parâmetros de retry |
| `AdviceWith` / `@UseAdviceWith` | teste de falha |
| `@DirtiesContext` | isolamento de contexto |
| Classe utilitária (`final` + construtor privado) | `MessagingNames` |

## 10. Armadilhas comuns

1. **Misturar `camel-jackson-starter` e `camel-jackson3-starter`**: a aplicação não sobe (`BeanDefinitionOverrideException`). Confira com `mvn dependency:tree`. Algumas bibliotecas trazem Jackson 2 de carona.
2. **Mudar argumentos de uma fila já criada** (ex.: adicionar DLX depois): o RabbitMQ responde `PRECONDITION_FAILED`. Em desenvolvimento, apague a fila no painel (ou `docker compose down -v`). Em produção, crie uma fila nova e migre.
3. **Publicar numa exchange sem binding compatível**: a mensagem **desaparece sem erro**. Se nada chega, confira a *routing key* e o binding.
4. **Duas fontes de topologia** (Spring e Camel com `autoDeclare`): conflito de argumentos. Aqui só o Spring declara.
5. **Cabeçalhos herdados**: ao republicar uma mensagem que veio de outra fila (PH-5), cabeçalhos `CamelSpringRabbitmq*` podem influenciar o destino. A PH-5 limpa esses cabeçalhos antes de enviar à DLQ.
6. **`double` ou `BigDecimal` direto no JSON**: consumidores em outras linguagens perdem precisão. Por isso `amount` é `"150.00"`.
7. **Esperar que `sendBody` "garanta entrega"**: sem *publisher confirms*, só se sabe que a mensagem saiu do cliente.
8. **Esquecer `@DirtiesContext` ao usar `AdviceWith`**: o teste seguinte roda com a rota quebrada e falha por motivo misterioso.
9. **Limitação conhecida (PH-9):** o caso de uso **salva no banco e depois publica**. Se a publicação falhar de forma que **nem a DLQ** funcione, o webhook devolve 500, o provedor reenvia, o reenvio vê "duplicado" (200) e **o evento nunca é publicado**. O outbox (PH-9) elimina esse buraco.
10. **Logar o payload completo**: valores de pagamento em log são dado sensível. Logue identificadores.

## 11. Próxima story

**PH-5 — Provedor B (SFTP + CSV) e Provedor C (fila):** duas rotas Camel de **entrada** que traduzem os formatos de cada provedor e chamam a mesma porta `ReceivePaymentUseCase`. Inclui container SFTP no `docker-compose`, tratamento diferente para erro de negócio (rejeita sem retry) e erro de infraestrutura (retry), e testes com Postgres e RabbitMQ reais.
