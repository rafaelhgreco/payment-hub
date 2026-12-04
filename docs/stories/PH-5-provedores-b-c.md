# PH-5 — Provedor B (SFTP + CSV) e Provedor C (fila)

[← Índice das stories](README.md) · [Anterior: PH-4](PH-4-camel-publisher.md) · [Próxima: PH-6](PH-6-qualidade.md)

| Campo | Valor |
|---|---|
| Tipo | Story |
| Épico | PH — Hub de integração de pagamentos |
| Prioridade | Alta |
| Estimativa | 8 a 10 horas |
| Pré-requisito | PH-4 concluída |
| Labels | `camel` `sftp` `csv` `rabbitmq` `acl` `error-handling` |

## 1. Contexto

Agora o hub recebe de **três formas diferentes**:

| Provedor | Transporte | Formato |
|---|---|---|
| A | Webhook HTTP | JSON `{eventId, amount, currency}` (PH-3) |
| B | Arquivo CSV depositado por SFTP | `transaction_ref,total,currency_code` |
| C | Mensagem numa fila RabbitMQ | JSON `{txId, amountCents, currency}` (valor em **centavos**) |

Cada formato tem as suas manias. Se isso vazasse para o core, ele viraria uma colcha de retalhos. A solução é a **camada anticorrupção**: um mapper por provedor traduz tudo para o mesmo `ReceivePaymentCommand`, e as três entradas terminam na **mesma porta**. Este é o motivo pelo qual o Camel existe no projeto.

## 2. Objetivo

1. Provedor B: uma rota faz *polling* do SFTP, lê o CSV, processa **linha a linha** e move o arquivo para `.done` (ou `.error`).
2. Provedor C: uma rota consome `payments.incoming`, converte o JSON e chama o caso de uso.
3. **Erro de negócio** (linha inválida, valor zero, moeda inexistente): **sem retry**. Linha rejeitada e registrada (B) ou mensagem enviada à DLQ (C).
4. **Erro de infraestrutura** (banco fora do ar): **com retry**; se esgotar, arquivo vai para `.error` (B) ou a mensagem é rejeitada para a DLQ pelo broker (C).
5. Tudo testado com Postgres e RabbitMQ reais.

## 3. Fora de escopo

- Arquivo de "linhas rejeitadas" gerado automaticamente (exercício sugerido no fim).
- Autenticação por chave SSH (usamos usuário e senha no ambiente local).
- Idempotência em nível de arquivo (`idempotentConsumer`). A idempotência por linha já vem do core.

## 4. Decisões de design

| Decisão | Motivo |
|---|---|
| Um mapper por provedor, escrito à mão | Há lógica de tradução (centavos, colunas). Mapeamento com regra é mais claro em Java do que em anotação |
| Erros de tradução viram **exceções de domínio** (`InvalidPaymentException`, `InvalidMoneyException`) | Assim a rota decide pelo **tipo** da exceção: domínio = negócio = sem retry |
| Rota de transporte **separada** da rota de processamento (B) | O processamento (`direct:provider-b-process-file`) não sabe de SFTP. Amanhã o arquivo pode chegar por HTTP. E fica testável sem servidor SFTP |
| `split(...).stopOnException()` | Erro de negócio é tratado (`handled`), então não para o arquivo. Erro de infra **para** na hora, em vez de repetir milhares de linhas contra um banco fora do ar |
| Arquivo só vai para `.done` ao final com sucesso | Se algo cair no meio, o arquivo reprocessa. Linhas já gravadas viram "duplicado" (idempotência do core) |
| JSON ilegível (C) é tratado com `doTry/doCatch` | Mensagem "envenenada" nunca vai melhorar com retry. Direto para a DLQ |
| `payments.incoming` com DLX (PH-4) | Erro de infra: após as tentativas do Spring, o broker move a mensagem para a DLQ sozinho |
| Rota SFTP condicional (`paymenthub.provider-b.enabled`) | Sem servidor SFTP, o polling ficaria logando erro a cada ciclo |
| Cabeçalhos `CamelSpringRabbitmq*` removidos antes de ir à DLQ | Evita que cabeçalhos da mensagem original interfiram no destino da nova publicação |

## 5. Critérios de aceite

```gherkin
Cenário: Provedor B processa um arquivo
  Dado um CSV com b-1 (150.00 BRL), b-bad (valor "abc"), b-2 (20000.00 BRL) e b-zero (0 BRL)
  Quando o arquivo é processado
  Então b-1 fica CONFIRMED e b-2 fica UNDER_REVIEW
  E b-bad e b-zero não são gravados e o processamento do arquivo continua até o fim

Cenário: Reprocessar o mesmo arquivo é seguro
  Quando o mesmo arquivo é processado de novo
  Então não surgem linhas novas no banco

Cenário: Arquivo é movido ao final
  Dado o polling SFTP habilitado
  Quando um .csv chega em incoming
  Então ele é processado e movido para incoming/.done
  E em falha de infraestrutura é movido para incoming/.error

Cenário: Provedor C com mensagem válida
  Dado a mensagem {"txId":"c-1","amountCents":15000,"currency":"BRL"} em payments.incoming
  Então existe pagamento provider-c / c-1 com 150.00 BRL CONFIRMED
  E um evento é publicado em payments.processed

Cenário: Provedor C com JSON ilegível
  Quando a mensagem não é JSON
  Então ela chega em payments.dlq e nada é gravado

Cenário: Provedor C com regra de negócio violada
  Quando amountCents é 0
  Então a mensagem chega em payments.dlq com x-failure-reason e nada é gravado

Cenário: O core continua puro
  Então domain e application não mudaram e cada provedor tem seu mapper
```

## 6. Mapa: como tudo se conecta

```mermaid
flowchart TD
    subgraph B["Provedor B"]
        SFTP[("servidor SFTP<br/>incoming/*.csv")] --> RB1["ProviderBSftpRoute<br/>(polling)"]
        RB1 --> RB2["ProviderBProcessingRoute<br/>unmarshal CSV, split por linha"]
        RB2 --> MB["ProviderBCommandMapper"]
    end

    subgraph C["Provedor C"]
        QIN[("payments.incoming")] --> RC["ProviderCQueueRoute<br/>unmarshal JSON"]
        RC --> MC["ProviderCCommandMapper"]
    end

    MB -->|ReceivePaymentCommand| UC[["ReceivePaymentUseCase"]]
    MC -->|ReceivePaymentCommand| UC
    WEB["Controller do Provedor A (PH-3)"] -->|ReceivePaymentCommand| UC
    UC --> CORE["core: ReceivePaymentService"]

    RB2 -.->|"erro de negócio"| LOGB["linha rejeitada (log)"]
    RB1 -.->|"erro de infra"| ERRB["arquivo para .error"]
    RC -.->|"JSON ruim ou negócio"| DLQ[("payments.dlq")]
    QIN -.->|"infra: rejeitada após retries"| DLQ

    classDef core fill:#e6f4ea,stroke:#2f855a,color:#111;
    classDef adapter fill:#e8f0fe,stroke:#3b5bdb,color:#111;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class UC,CORE core;
    class RB1,RB2,MB,RC,MC,WEB adapter;
    class SFTP,QIN,DLQ,LOGB,ERRB infra;
```

### Erro de negócio versus erro de infraestrutura

```mermaid
flowchart TD
    E["Exceção na rota"] --> Q{"É DomainException?"}
    Q -->|"Sim: dado inválido"| N["Sem retry<br/>B: loga e segue para a próxima linha<br/>C: manda para a DLQ com o motivo"]
    Q -->|"Não: banco, rede, broker"| I["Com retry e backoff"]
    I --> F{"Esgotou?"}
    F -->|"B"| FB["Arquivo vai para .error<br/>(reprocessável)"]
    F -->|"C"| FC["Rejeitada sem requeue<br/>broker envia para a DLQ"]

    classDef biz fill:#fff7e0,stroke:#b7791f,color:#111;
    classDef infra fill:#fde8e8,stroke:#c53030,color:#111;
    class N biz;
    class I,F,FB,FC infra;
```

## 7. Subtasks

### PH-5.1 — Dependências e configuração

No `pom.xml`:

```xml
<!-- Componente sftp: (SFTP faz parte do componente FTP do Camel) -->
<dependency>
    <groupId>org.apache.camel.springboot</groupId>
    <artifactId>camel-ftp-starter</artifactId>
</dependency>
<!-- Parse de CSV -->
<dependency>
    <groupId>org.apache.camel.springboot</groupId>
    <artifactId>camel-csv-starter</artifactId>
</dependency>
```

No `application.yml`:

```yaml
paymenthub:
  provider-b:
    enabled: false          # ligue com --paymenthub.provider-b.enabled=true
    sftp:
      host: localhost
      port: 2222
      username: ${SFTP_USER:providerb}
      password: ${SFTP_PASSWORD:providerb}
      directory: incoming
      poll-delay-ms: 5000
      strict-host-key-checking: "no"   # SOMENTE para ambiente local
  provider-c:
    enabled: true
```

Acrescente ao `.env.example` (e ao seu `.env`):

```
SFTP_USER=providerb
SFTP_PASSWORD=providerb
```

E ao `docker-compose.yml`, dentro de `services:` (e `sftp-data` em `volumes:`):

```yaml
  sftp:
    image: atmoz/sftp:alpine
    container_name: payment-hub-sftp
    profiles: ["sftp"]
    ports:
      - "2222:22"
    # formato: usuario:senha:::pasta-a-criar (a pasta fica gravável pelo usuário)
    command: ${SFTP_USER:-providerb}:${SFTP_PASSWORD:-providerb}:::incoming
    volumes:
      - sftp-data:/home/${SFTP_USER:-providerb}/incoming

volumes:
  sftp-data:
```

(Se o seu `docker-compose.yml` já tem um bloco `volumes:`, apenas acrescente `sftp-data:` nele.)

**O que está acontecendo**

- **`camel-ftp-starter` traz o `sftp:`**: o SFTP (sobre SSH) faz parte do componente FTP. Não existe um `camel-sftp-starter`.
- **`profiles: ["sftp"]`**: o container só sobe quando você pede (`docker compose --profile sftp up -d sftp`), como o SonarQube.
- **`strict-host-key-checking: "no"`** desliga a verificação da identidade do servidor. **Só** é aceitável no seu laptop. Em produção você fixa o `known_hosts` e usa chave SSH.
- **A senha no YAML** é só o valor padrão local. Em ambiente real, venha de variável de ambiente ou cofre de segredos, nunca do Git.

---

### PH-5.2 — Mapper do Provedor B (CSV)

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/camel/ProviderBCommandMapper.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.domain.exception.InvalidMoneyException;
import com.v1.paymenthub.domain.exception.InvalidPaymentException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;

@Component
public class ProviderBCommandMapper {

    public static final String PROVIDER = "provider-b";

    public ReceivePaymentCommand toCommand(Map<String, String> row) {
        String reference = required(row, "transaction_ref");
        String total = required(row, "total");
        String currency = required(row, "currency_code");

        BigDecimal amount;
        try {
            amount = new BigDecimal(total);
        } catch (NumberFormatException e) {
            throw new InvalidMoneyException("Invalid amount: " + total);
        }
        return new ReceivePaymentCommand(PROVIDER, reference, amount, currency);
    }

    private static String required(Map<String, String> row, String column) {
        String value = row.get(column);
        if (value == null || value.isBlank()) {
            throw new InvalidPaymentException("Missing column: " + column);
        }
        return value.trim();
    }
}
```

**O que está acontecendo**

- **Esta é a camada anticorrupção do Provedor B**: conhece as colunas dele (`transaction_ref`, `total`, `currency_code`) e devolve o vocabulário do hub.
- **Entrada `Map<String, String>`**: com `useMaps`, o Camel entrega cada linha do CSV como um mapa `coluna → valor`.
- **Falha de tradução vira exceção de domínio**: coluna ausente = `InvalidPaymentException`; número ilegível = `InvalidMoneyException`. Assim a rota trata como **erro de negócio** (sem retry), pelo **tipo**.
- **`new BigDecimal(String)`**: nunca `new BigDecimal(double)`. A conversão exata do texto preserva `150.00`.
- **`@Component`** é aceitável aqui: é um adaptador. O core não conhece esta classe.

---

### PH-5.3 — Rotas do Provedor B

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/camel/ProviderBProcessingRoute.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.domain.exception.DomainException;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.dataformat.csv.CsvDataFormat;
import org.springframework.stereotype.Component;

@Component
public class ProviderBProcessingRoute extends RouteBuilder {

    public static final String ENDPOINT = "direct:provider-b-process-file";

    private final ProviderBCommandMapper mapper;
    private final ReceivePaymentUseCase useCase;

    public ProviderBProcessingRoute(ProviderBCommandMapper mapper, ReceivePaymentUseCase useCase) {
        this.mapper = mapper;
        this.useCase = useCase;
    }

    @Override
    public void configure() {
        CsvDataFormat csv = new CsvDataFormat();
        csv.setUseMaps(true);

        // Erro de negócio: sem retry, registra e segue para a próxima linha
        onException(DomainException.class)
                .maximumRedeliveries(0)
                .handled(true)
                .log(LoggingLevel.WARN,
                        "provider-b file=${header.CamelFileName} line=${exchangeProperty.CamelSplitIndex} rejected: ${exception.message}");

        // Erro de infraestrutura: retry com espera crescente; se esgotar, a exceção sobe
        errorHandler(defaultErrorHandler()
                .maximumRedeliveries(3)
                .redeliveryDelay(500)
                .useExponentialBackOff()
                .backOffMultiplier(2.0)
                .retryAttemptedLogLevel(LoggingLevel.WARN));

        from(ENDPOINT)
                .routeId("provider-b-process-file")
                .log("provider-b processing file=${header.CamelFileName}")
                .unmarshal(csv)
                .split(body()).stopOnException()
                    .bean(mapper, "toCommand")
                    .bean(useCase, "execute")
                .end()
                .log("provider-b finished file=${header.CamelFileName}");
    }
}
```

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/camel/ProviderBSftpRoute.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

import org.apache.camel.builder.RouteBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "paymenthub.provider-b", name = "enabled", havingValue = "true")
public class ProviderBSftpRoute extends RouteBuilder {

    @Override
    public void configure() {
        from("sftp://{{paymenthub.provider-b.sftp.host}}:{{paymenthub.provider-b.sftp.port}}"
                + "/{{paymenthub.provider-b.sftp.directory}}"
                + "?username={{paymenthub.provider-b.sftp.username}}"
                + "&password=RAW({{paymenthub.provider-b.sftp.password}})"
                + "&delay={{paymenthub.provider-b.sftp.poll-delay-ms}}"
                + "&include=.*\\.csv"
                + "&readLock=changed"
                + "&move=.done"
                + "&moveFailed=.error"
                + "&strictHostKeyChecking={{paymenthub.provider-b.sftp.strict-host-key-checking}}"
                + "&useUserKnownHostsFile=false")
                .routeId("provider-b-sftp-poll")
                .to(ProviderBProcessingRoute.ENDPOINT);
    }
}
```

**O que está acontecendo**

- **Duas rotas, duas responsabilidades**: `ProviderBSftpRoute` só **busca o arquivo** (transporte). `ProviderBProcessingRoute` **entende o arquivo** (CSV → comandos). A segunda não sabe que existe SFTP.
- **O endpoint SFTP**, opção por opção:
  - `{{...}}`: placeholders resolvidos a partir do `application.yml`.
  - `password=RAW(...)`: o `RAW` impede que caracteres especiais da senha quebrem a URI.
  - `delay`: intervalo de *polling* em ms.
  - `include=.*\.csv`: ignora tudo que não for `.csv`.
  - `readLock=changed`: só lê o arquivo quando o tamanho para de mudar, evitando pegar um upload pela metade.
  - `move=.done` / `moveFailed=.error`: depois de processar com sucesso, o arquivo vai para a subpasta `.done`; se a rota falhar, para `.error`.
- **`unmarshal(csv)` com `useMaps`**: transforma o texto em `List<Map<String,String>>` usando a **primeira linha como cabeçalho**.
- **`split(body())`**: o Camel processa **cada linha** como uma mensagem separada. `CamelSplitIndex` é o índice (0, 1, 2...) usado no log.
- **`.bean(mapper, "toCommand")`**: chama o método do mapper com o corpo atual (a linha) e **substitui** o corpo pelo resultado (o comando).
- **`.bean(useCase, "execute")`**: o Camel faz *bean binding*: o corpo é um `ReceivePaymentCommand`, então encontra o método `execute(ReceivePaymentCommand)`. A rota chama a **porta de entrada**, o mesmo ponto onde o controller do Provedor A chega.
- **`onException(DomainException.class).handled(true)`**: exceção de negócio é "engolida" (com log) e o `split` **continua** na próxima linha. Mesmo tipo de exceção que o controller traduz em 422.
- **`defaultErrorHandler` com backoff**: qualquer outra exceção (banco fora do ar) é repetida. Esgotadas as tentativas, `stopOnException` interrompe o arquivo e o `moveFailed` o leva para `.error`.
- **`@ConditionalOnProperty`**: a rota SFTP só existe com `enabled=true`.
- **Idempotência**: reprocessar um arquivo da `.error` é seguro, porque as linhas já gravadas voltam como duplicadas no core.
- **O log da linha rejeitada traz só índice e motivo**, não o conteúdo, para não vazar dado financeiro.

---

### PH-5.4 — DTO e mapper do Provedor C

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/camel/ProviderCMessage.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

public record ProviderCMessage(String txId, Long amountCents, String currency) {
}
```

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/camel/ProviderCCommandMapper.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.domain.exception.InvalidMoneyException;
import com.v1.paymenthub.domain.exception.InvalidPaymentException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Currency;

@Component
public class ProviderCCommandMapper {

    public static final String PROVIDER = "provider-c";

    public ReceivePaymentCommand toCommand(ProviderCMessage message) {
        if (message == null || message.txId() == null || message.txId().isBlank()) {
            throw new InvalidPaymentException("Missing txId");
        }
        if (message.amountCents() == null) {
            throw new InvalidPaymentException("Missing amountCents");
        }
        if (message.currency() == null || message.currency().isBlank()) {
            throw new InvalidPaymentException("Missing currency");
        }
        int fractionDigits = fractionDigitsOf(message.currency());
        BigDecimal amount = BigDecimal.valueOf(message.amountCents(), fractionDigits);
        return new ReceivePaymentCommand(PROVIDER, message.txId().trim(), amount, message.currency());
    }

    private static int fractionDigitsOf(String currencyCode) {
        try {
            return Currency.getInstance(currencyCode).getDefaultFractionDigits();
        } catch (IllegalArgumentException e) {
            throw new InvalidMoneyException("Unknown currency code: " + currencyCode);
        }
    }
}
```

**O que está acontecendo**

- **O Provedor C manda o valor em centavos** (`15000`). O mapper converte para `150.00`. Essa é exatamente a "mania" que a camada anticorrupção esconde do core.
- **`BigDecimal.valueOf(long, int scale)`**: `valueOf(15000, 2)` = `150.00`. O número de casas vem da **moeda** (`BRL` = 2, `JPY` = 0), então o mapper funciona para qualquer moeda.
- **`Long` (objeto) e não `long`**: o objeto aceita `null`, o que permite detectar campo ausente.
- **O record é a forma do JSON do provedor** (não é o comando). O Jackson preenche o record; o mapper o traduz.

---

### PH-5.5 — Rota do Provedor C

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/camel/ProviderCQueueRoute.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.domain.exception.DomainException;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import static com.v1.paymenthub.config.MessagingNames.*;

@Component
@ConditionalOnProperty(prefix = "paymenthub.provider-c", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ProviderCQueueRoute extends RouteBuilder {

    private static final String DEAD_LETTER = "direct:provider-c-dead-letter";

    private final ProviderCCommandMapper mapper;
    private final ReceivePaymentUseCase useCase;

    public ProviderCQueueRoute(ProviderCCommandMapper mapper, ReceivePaymentUseCase useCase) {
        this.mapper = mapper;
        this.useCase = useCase;
    }

    @Override
    public void configure() {
        // Erro de negócio: não adianta repetir. Envia a mensagem original à DLQ e confirma (ack) a original.
        onException(DomainException.class)
                .maximumRedeliveries(0)
                .useOriginalMessage()
                .handled(true)
                .to(DEAD_LETTER);

        from("spring-rabbitmq:" + EXCHANGE_INCOMING
                + "?queues=" + QUEUE_INCOMING
                + "&routingKey=" + ROUTING_KEY_INCOMING
                + "&autoDeclare=false"
                + "&concurrentConsumers=2"
                + "&prefetchCount=20"
                + "&maximumRetryAttempts=5"
                + "&retryDelay=1000"
                + "&rejectAndDontRequeue=true")
                .routeId("provider-c-queue-consumer")
                .doTry()
                    .unmarshal().json(JsonLibrary.Jackson, ProviderCMessage.class)
                .doCatch(Exception.class)
                    .to(DEAD_LETTER)
                    .stop()
                .end()
                .bean(mapper, "toCommand")
                .bean(useCase, "execute")
                .log(LoggingLevel.DEBUG, "provider-c processed");

        from(DEAD_LETTER)
                .routeId("provider-c-dead-letter")
                .errorHandler(noErrorHandler())
                .removeHeaders("CamelSpringRabbitmq*")
                .setHeader("x-failure-reason", simple("${exception.message}"))
                .to("spring-rabbitmq:" + EXCHANGE_DEAD_LETTER + "?routingKey=" + ROUTING_KEY_DEAD_LETTER)
                .log(LoggingLevel.WARN, "provider-c message sent to DLQ: ${header.x-failure-reason}");
    }
}
```

**O que está acontecendo**

- **Consumidor**: `from("spring-rabbitmq:payments.in?queues=payments.incoming&...")` escuta a fila. Cada mensagem vira um *Exchange* do Camel e percorre a rota.
- **Opções do consumidor**:
  - `autoDeclare=false`: quem declara a fila é o `RabbitTopologyConfig`.
  - `concurrentConsumers=2`: 2 threads consumindo.
  - `prefetchCount=20`: quantas mensagens o broker entrega adiantadas a cada consumidor.
  - `maximumRetryAttempts=5` e `retryDelay=1000`: tentativas do próprio consumidor.
  - `rejectAndDontRequeue=true`: depois das tentativas, a mensagem é rejeitada **sem voltar** para a fila. Como a fila tem DLX (PH-4), o **broker a manda para a `payments.dlq`**.
- **Dois caminhos de falha, de propósito**:
  1. **Erro de infraestrutura** (banco fora): a exceção sobe para o consumidor, que tenta de novo e, esgotado, rejeita. O RabbitMQ faz o resto.
  2. **Erro de negócio** (`DomainException`) ou **JSON ilegível**: repetir não resolve. A rota envia **explicitamente** à DLQ com o motivo e **confirma** a mensagem original (`handled(true)`), sem gastar as 5 tentativas.
- **`doTry/doCatch` só em volta do `unmarshal`**: qualquer falha ao ler o JSON (sintaxe, tipo) é "mensagem envenenada". Com `.stop()`, a rota para após enviar à DLQ. Isso evita depender do nome exato da exceção do Jackson 3.
- **`useOriginalMessage()`**: no erro de negócio, o corpo já foi transformado em comando. Com esta opção, a DLQ recebe a **mensagem original** (o JSON bruto), que é o que um humano precisa para investigar.
- **`removeHeaders("CamelSpringRabbitmq*")`**: a mensagem consumida carrega cabeçalhos do Camel com a exchange e a routing key de origem. Sem removê-los, eles podem influenciar para onde a nova publicação vai (e criar um laço entre as filas). Remover é seguro e barato.
- **`rejectAndDontRequeue=false` seria um erro grave**: a mensagem voltaria à fila para sempre (*poison message loop*).
- **A rota de entrada chama a mesma porta** `ReceivePaymentUseCase` que o controller e a rota do B. Idempotência, regra de revisão e evento de saída vêm todos do core.

---

### PH-5.6 — Testes unitários dos mappers

<!-- file: src/test/java/com/v1/paymenthub/adapter/in/camel/ProviderCCommandMapperTest.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.domain.exception.InvalidMoneyException;
import com.v1.paymenthub.domain.exception.InvalidPaymentException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProviderCCommandMapperTest {

    private final ProviderCCommandMapper mapper = new ProviderCCommandMapper();

    @Test
    void shouldConvertCentsToDecimalUsingCurrencyFractionDigits() {
        ReceivePaymentCommand command = mapper.toCommand(new ProviderCMessage("c-1", 15000L, "BRL"));

        assertThat(command.provider()).isEqualTo("provider-c");
        assertThat(command.externalId()).isEqualTo("c-1");
        assertThat(command.amount()).isEqualByComparingTo("150.00");
        assertThat(command.currency()).isEqualTo("BRL");
    }

    @Test
    void shouldNotScaleAmountForCurrenciesWithoutFractionDigits() {
        ReceivePaymentCommand command = mapper.toCommand(new ProviderCMessage("c-2", 500L, "JPY"));

        assertThat(command.amount()).isEqualByComparingTo("500");
    }

    @Test
    void shouldRejectMissingFieldsAsDomainErrors() {
        assertThatThrownBy(() -> mapper.toCommand(new ProviderCMessage(null, 100L, "BRL")))
                .isInstanceOf(InvalidPaymentException.class);
        assertThatThrownBy(() -> mapper.toCommand(new ProviderCMessage("c-3", null, "BRL")))
                .isInstanceOf(InvalidPaymentException.class);
    }

    @Test
    void shouldRejectUnknownCurrency() {
        assertThatThrownBy(() -> mapper.toCommand(new ProviderCMessage("c-4", 100L, "XXX1")))
                .isInstanceOf(InvalidMoneyException.class);
    }
}
```

<!-- file: src/test/java/com/v1/paymenthub/adapter/in/camel/ProviderBCommandMapperTest.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.domain.exception.InvalidMoneyException;
import com.v1.paymenthub.domain.exception.InvalidPaymentException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProviderBCommandMapperTest {

    private final ProviderBCommandMapper mapper = new ProviderBCommandMapper();

    @Test
    void shouldMapCsvRowToCommand() {
        ReceivePaymentCommand command = mapper.toCommand(
                Map.of("transaction_ref", " b-1 ", "total", "150.00", "currency_code", "BRL"));

        assertThat(command.provider()).isEqualTo("provider-b");
        assertThat(command.externalId()).isEqualTo("b-1");
        assertThat(command.amount()).isEqualByComparingTo("150.00");
    }

    @Test
    void shouldRejectNonNumericAmount() {
        assertThatThrownBy(() -> mapper.toCommand(
                Map.of("transaction_ref", "b-2", "total", "abc", "currency_code", "BRL")))
                .isInstanceOf(InvalidMoneyException.class);
    }

    @Test
    void shouldRejectMissingColumn() {
        assertThatThrownBy(() -> mapper.toCommand(Map.of("transaction_ref", "b-3", "total", "10.00")))
                .isInstanceOf(InvalidPaymentException.class);
    }
}
```

---

### PH-5.7 — Teste do Provedor B (sem servidor SFTP)

Como o processamento é uma rota `direct:` separada do transporte, testamos o CSV de ponta a ponta **sem SFTP**.

<!-- file: src/test/java/com/v1/paymenthub/adapter/in/camel/ProviderBProcessingIT.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

import com.v1.paymenthub.support.RabbitContainerConfig;
import com.v1.paymenthub.support.TestContainersConfig;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
class ProviderBProcessingIT {

    private static final String CSV = """
            transaction_ref,total,currency_code
            b-1,150.00,BRL
            b-bad,abc,BRL
            b-2,20000.00,BRL
            b-zero,0,BRL
            """;

    @Autowired
    ProducerTemplate template;

    @Autowired
    JdbcTemplate jdbc;

    private Map<String, String> providerBStatuses() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT external_id, status FROM payments WHERE provider = 'provider-b'");
        Map<String, String> result = new HashMap<>();
        rows.forEach(row -> result.put((String) row.get("external_id"), (String) row.get("status")));
        return result;
    }

    @Test
    void shouldProcessValidLinesRejectInvalidOnesAndBeIdempotentOnReprocessing() {
        template.sendBodyAndHeader(ProviderBProcessingRoute.ENDPOINT, CSV, "CamelFileName", "pagamentos-001.csv");

        assertThat(providerBStatuses())
                .containsOnlyKeys("b-1", "b-2")
                .containsEntry("b-1", "CONFIRMED")
                .containsEntry("b-2", "UNDER_REVIEW");

        template.sendBodyAndHeader(ProviderBProcessingRoute.ENDPOINT, CSV, "CamelFileName", "pagamentos-001.csv");

        assertThat(providerBStatuses()).hasSize(2);
    }
}
```

**O que está acontecendo**

- **O arquivo de teste tem 4 linhas com 4 destinos diferentes**: confirmada, valor ilegível (rejeitada pelo mapper), acima do limite (revisão) e valor zero (rejeitada pelo domínio). O processamento **não para** nas rejeitadas.
- **`sendBodyAndHeader`** entrega o CSV como texto e simula o cabeçalho `CamelFileName` que o consumidor SFTP colocaria (usado nos logs).
- **A segunda chamada com o mesmo arquivo** prova a idempotência: nada novo no banco. É a propriedade que torna seguro reprocessar da pasta `.error`.
- **O que este teste não cobre**: o transporte SFTP em si. Isso é validado manualmente (PH-5.9).

---

### PH-5.8 — Teste do Provedor C com RabbitMQ real

<!-- file: src/test/java/com/v1/paymenthub/adapter/in/camel/ProviderCQueueIT.java -->
```java
package com.v1.paymenthub.adapter.in.camel;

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

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static com.v1.paymenthub.config.MessagingNames.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
class ProviderCQueueIT {

    @Autowired
    RabbitTemplate rabbit;

    @Autowired
    AmqpAdmin amqpAdmin;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void purge() {
        amqpAdmin.purgeQueue(QUEUE_PROCESSED);
        amqpAdmin.purgeQueue(QUEUE_DEAD_LETTER);
    }

    private void sendToProviderC(String json) {
        rabbit.convertAndSend(EXCHANGE_INCOMING, ROUTING_KEY_INCOMING, json);
    }

    private Integer countRows(String externalId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM payments WHERE provider = 'provider-c' AND external_id = ?",
                Integer.class, externalId);
    }

    @Test
    void shouldProcessValidMessageAndPublishEvent() {
        sendToProviderC("""
                {"txId":"c-ok","amountCents":15000,"currency":"BRL"}""");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(countRows("c-ok")).isEqualTo(1));

        String status = jdbc.queryForObject(
                "SELECT status FROM payments WHERE provider = 'provider-c' AND external_id = 'c-ok'", String.class);
        assertThat(status).isEqualTo("CONFIRMED");
        Message event = rabbit.receive(QUEUE_PROCESSED, 5_000);
        assertThat(event).isNotNull();
        assertThat(new String(event.getBody(), StandardCharsets.UTF_8)).contains("\"externalId\":\"c-ok\"");
    }

    @Test
    void shouldSendUnreadableJsonToDlq() {
        sendToProviderC("isto-nao-e-json");

        Message dead = rabbit.receive(QUEUE_DEAD_LETTER, 10_000);

        assertThat(dead).isNotNull();
        assertThat(new String(dead.getBody(), StandardCharsets.UTF_8)).isEqualTo("isto-nao-e-json");
    }

    @Test
    void shouldSendBusinessRuleViolationToDlqWithReasonAndSaveNothing() {
        sendToProviderC("""
                {"txId":"c-zero","amountCents":0,"currency":"BRL"}""");

        Message dead = rabbit.receive(QUEUE_DEAD_LETTER, 10_000);

        assertThat(dead).isNotNull();
        assertThat(new String(dead.getBody(), StandardCharsets.UTF_8)).contains("\"txId\":\"c-zero\"");
        assertThat(dead.getMessageProperties().getHeaders()).containsKey("x-failure-reason");
        assertThat(countRows("c-zero")).isZero();
    }
}
```

**O que está acontecendo**

- **`rabbit.convertAndSend(exchange, routingKey, texto)`** publica o JSON em `payments.in` com a chave `incoming`, **exatamente** como o Provedor C faria. O binding da PH-4 leva a mensagem a `payments.incoming`, e a rota Camel a consome.
- **`Awaitility`** (vem no `spring-boot-starter-test`) repete a verificação até passar ou estourar o tempo. Como o consumo é **assíncrono**, `Thread.sleep` seria frágil: espera demais ou de menos.
- **No caso do JSON ilegível, o corpo na DLQ é idêntico ao enviado**: prova que a DLQ preserva a mensagem original para investigação.
- **No caso de regra de negócio**, a mensagem tem `x-failure-reason` e **nada foi gravado**.
- **Se o Awaitility não for encontrado**, adicione `org.awaitility:awaitility` (escopo `test`, versão gerenciada pelo Boot) ao `pom.xml`.

---

### PH-5.9 — Teste manual do SFTP

```bash
docker compose --profile sftp up -d sftp
mvn spring-boot:run -Dspring-boot.run.arguments=--paymenthub.provider-b.enabled=true

printf 'transaction_ref,total,currency_code\nb-1,150.00,BRL\nb-2,20000.00,BRL\nb-3,0,BRL\n' > pagamentos-001.csv
sftp -P 2222 providerb@localhost
# sftp> cd incoming
# sftp> put pagamentos-001.csv
# sftp> ls -la          (depois de ~5 s o arquivo some e aparece em .done/)
# sftp> ls -la .done
```

Confira no banco e no log:

```bash
docker exec -it payment-hub-postgres psql -U paymenthub \
  -c "select provider, external_id, amount, status from payments where provider='provider-b';"
```

Esperado: `b-1` CONFIRMED, `b-2` UNDER_REVIEW, `b-3` ausente (com um `WARN rejected` no log da aplicação).

Para exercitar o `moveFailed`: com o arquivo em `incoming`, pare o Postgres (`docker compose stop postgres`) antes do próximo ciclo de polling, observe as tentativas com `WARN`, e veja o arquivo ir para `.error`. Suba o Postgres e mova o arquivo de volta para `incoming` para reprocessar.

---

## 8. Definition of Done

- [ ] `mvn verify` verde (mappers, `ProviderBProcessingIT`, `ProviderCQueueIT`)
- [ ] Teste manual do SFTP com `.done` e linha rejeitada no log
- [ ] Cada provedor tem **seu** mapper; nenhum formato de provedor aparece no core
- [ ] `ReceivePaymentCommand` é construído **só** por mappers (B, C e o do A)
- [ ] Erros de negócio **nunca** passam por retry; erros de infra **sempre** passam
- [ ] `domain` e `application` não mudaram
- [ ] Commit: `feat(camel): provider b sftp csv and provider c queue entry routes`
- [ ] Você consegue explicar por que o JSON ilegível vai direto para a DLQ e a falha de banco não

## 9. Glossário Camel desta story

| Conceito | Onde apareceu |
|---|---|
| Consumidor de fila (`from("spring-rabbitmq:...")`) | `ProviderCQueueRoute` |
| Consumidor de arquivo remoto (`from("sftp:...")`) e polling | `ProviderBSftpRoute` |
| `readLock`, `move`, `moveFailed` | opções do SFTP |
| `unmarshal` com CSV (`useMaps`) e JSON | rotas de entrada |
| `split(...).stopOnException()` | processamento por linha |
| `bean(objeto, "método")` e *bean binding* | chamada ao mapper e ao caso de uso |
| `onException(...).handled(true)` | erro de negócio |
| `useOriginalMessage()` | DLQ com a mensagem bruta |
| `doTry` / `doCatch` / `stop()` | mensagem envenenada |
| `removeHeaders` | limpeza antes de republicar |
| Placeholders `{{propriedade}}` | URI do SFTP |
| `@ConditionalOnProperty` | rota SFTP opcional |

## 10. Armadilhas comuns

1. **Retry em erro de negócio**: uma linha inválida repetida 5 vezes só atrasa tudo. Classifique pelo **tipo** da exceção.
2. **`rejectAndDontRequeue=false`** (ou reenfileirar sempre): a mensagem ruim volta ao topo da fila para sempre.
3. **Esquecer o DLX na fila `payments.incoming`**: rejeitar sem DLX **apaga** a mensagem. Confira os argumentos no painel (`DLX` e `DLK` aparecem na lista de filas).
4. **Lógica de provedor dentro da rota**: a rota só orquestra. Conversão de centavos, nomes de coluna, formatos de data ficam no mapper.
5. **Upload parcial do CSV sendo lido**: sem `readLock=changed` o Camel pode pegar o arquivo no meio do envio.
6. **Mover para `.done` antes de terminar**: se o processo cair, o arquivo se perde. Aqui o `move` só acontece ao final da rota com sucesso.
7. **`strictHostKeyChecking=no` fora do ambiente local**: abre a porta para ataque de intermediário (MITM).
8. **Senha ou chave no Git**: use variáveis de ambiente (`.env` está no `.gitignore`).
9. **Cabeçalhos `CamelSpringRabbitmq*` herdados** ao republicar: podem redirecionar a mensagem. Remova antes de enviar à DLQ.
10. **Teste com `Thread.sleep`**: use Awaitility.
11. **Reprocessar arquivo achando que duplica**: não duplica. A idempotência é do core, e é por isso que reprocessar é seguro.

## 11. Próxima story

**PH-6 — Qualidade:** testes de arquitetura com ArchUnit (a regra de dependência passa a ser verificada pelo build), cobertura com JaCoCo e meta mínima, formatação com Spotless e análise estática com o SonarQube local.

**Exercício opcional da PH-5:** crie uma rota `direct:provider-b-rejected-line` que acumula as linhas rejeitadas e grava um arquivo `<nome>.rejected.csv` ao lado do `.done`, para o provedor poder corrigir e reenviar.
