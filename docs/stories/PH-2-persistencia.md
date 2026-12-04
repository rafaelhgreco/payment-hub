# PH-2 — Persistência: Flyway, JPA e Testcontainers

[← Índice das stories](README.md) · [Anterior: PH-1](PH-1-dominio-pagamentos.md) · [Próxima: PH-3](PH-3-entrada-http.md)

| Campo | Valor |
|---|---|
| Tipo | Story |
| Épico | PH — Hub de integração de pagamentos |
| Prioridade | Alta |
| Estimativa | 5 a 7 horas |
| Pré-requisito | PH-1 concluída, `docker compose up -d` com Postgres rodando |
| Labels | `persistence` `flyway` `jpa` `mapstruct` `testcontainers` |

## 1. Contexto

Hoje o core grava pagamentos em um fake em memória. Esta story troca o fake por um **adaptador de saída** que persiste no PostgreSQL, sem mexer em regra de negócio. É a primeira vez que o desenho hexagonal é testado de verdade: se a PH-1 foi bem feita, só a **borda** muda.

Também fechamos a limitação anotada na PH-1: dois eventos iguais chegando ao mesmo tempo podem passar pelo `find` antes do `save`. A garantia final fica no banco, com `UNIQUE (provider, external_id)`.

## 2. Objetivo

Existir uma implementação de `PaymentRepository` que:

1. grava e lê pagamentos no PostgreSQL;
2. tem o schema criado por migration Flyway (nunca pelo Hibernate);
3. converte entre `Payment` (domínio) e `PaymentEntity` (JPA) sem vazar JPA para o core;
4. trata a corrida de duplicados: o segundo insert simultâneo vira "duplicado", não erro 500.

## 3. Fora de escopo

- HTTP (PH-3), mensageria (PH-4).
- Atualização de status de um pagamento já gravado. O caso de uso só insere. Quando uma story precisar de update, nasce uma operação própria na porta.
- Transação cobrindo `save` + publicação (PH-9).

## 4. Decisões de design

| Decisão | Motivo |
|---|---|
| Entidade JPA **separada** do `Payment` | O domínio não pode ter construtor vazio, setters ou anotações JPA |
| `ddl-auto=validate` | Hibernate só confere se o schema bate com a entidade. Quem cria o schema é o Flyway |
| `currency` como `VARCHAR(3)` e não `CHAR(3)` | Com `validate`, o Hibernate espera `varchar` e reclama de `bpchar`. Um `CHECK` garante os 3 caracteres |
| Insert com `ON CONFLICT DO NOTHING` | Duplicado simultâneo **não gera erro SQL**, então a transação não fica "abortada" (importante na PH-9) |
| `DuplicatePaymentException` na porta de saída | O adaptador avisa o serviço "alguém chegou antes" sem expor `DataIntegrityViolationException` |
| `open-in-view=false` | Evita consulta preguiçosa escondida na camada web |
| `TestContainersConfig` compartilhado nos testes | Um Postgres real por execução de testes, reaproveitado entre as classes |

## 5. Critérios de aceite

```gherkin
Cenário: Migration cria o schema
  Dado um Postgres vazio
  Quando a aplicação sobe
  Então a tabela payments existe com a constraint uk_payments_provider_external_id
  E o Hibernate valida a entidade contra o schema sem erro

Cenário: Salvar e ler de volta
  Dado um Payment de 150.00 BRL
  Quando é salvo e lido por (provider, externalId)
  Então todos os campos voltam iguais, inclusive o valor 150.00

Cenário: Busca de pagamento inexistente
  Quando busco um (provider, externalId) que não existe
  Então o resultado é Optional vazio

Cenário: Duplicado lança exceção de porta
  Dado que (provider-a, evt-1) já está gravado
  Quando outro Payment com a mesma chave é salvo
  Então DuplicatePaymentException é lançada e há 1 linha no banco

Cenário: Serviço trata a corrida
  Dado que o find não achou nada mas o save acusa duplicado
  Quando o caso de uso é executado
  Então o resultado é duplicate = true com o paymentId do vencedor
  E nenhum evento é publicado

Cenário: O core continua puro
  Então domain e application seguem sem imports de Spring, Jakarta ou Camel
```

## 6. Mapa: como tudo se conecta

```mermaid
flowchart LR
    SVC["ReceivePaymentService<br/>(core)"] -->|usa| PORT[["PaymentRepository<br/>(porta de saída)"]]
    AD["JpaPaymentRepositoryAdapter"] -.->|implementa| PORT
    AD --> MAP["PaymentPersistenceMapper<br/>(MapStruct)"]
    AD --> SD["SpringDataPaymentRepository"]
    MAP <--> ENT["PaymentEntity"]
    SD --> ENT
    SD --> DB[("PostgreSQL<br/>payments")]
    FLY["Flyway<br/>V1__create_payments.sql"] -->|cria schema| DB

    classDef core fill:#e6f4ea,stroke:#2f855a,color:#111;
    classDef adapter fill:#e8f0fe,stroke:#3b5bdb,color:#111;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class SVC,PORT core;
    class AD,MAP,SD,ENT adapter;
    class DB,FLY infra;
```

### Fluxo do `save`

```mermaid
sequenceDiagram
    participant S as ReceivePaymentService
    participant A as JpaPaymentRepositoryAdapter
    participant M as Mapper
    participant R as SpringDataPaymentRepository
    participant DB as PostgreSQL

    S->>A: save(payment)
    A->>M: toEntity(payment)
    M-->>A: PaymentEntity
    A->>R: insertIfAbsent(entity)
    R->>DB: INSERT ... ON CONFLICT DO NOTHING
    DB-->>R: linhas afetadas (1 ou 0)
    alt 0 linhas
        A-->>S: lança DuplicatePaymentException
        S->>A: findByProviderAndExternalId(...)
        A-->>S: pagamento vencedor
        S-->>S: resultado duplicate = true
    else 1 linha
        A-->>S: ok
    end
```

## 7. Subtasks

### PH-2.1 — Configurar a aplicação

Se existir `src/main/resources/application.properties`, renomeie para `application.yml`.

<!-- file: src/main/resources/application.yml -->
```yaml
spring:
  application:
    name: payment-hub
  jpa:
    open-in-view: false
    hibernate:
      ddl-auto: validate
    properties:
      hibernate:
        jdbc:
          time_zone: UTC
  flyway:
    enabled: true
    locations: classpath:db/migration

paymenthub:
  review:
    threshold: 10000.00
    currency: BRL
```

**O que está acontecendo**

- **`ddl-auto: validate`**: na subida, o Hibernate compara as entidades com o schema real e falha se algo não bater. É uma rede de segurança contra "esqueci a migration".
- **`flyway.locations`**: pasta onde ficam os `V<n>__descricao.sql`. É o valor padrão, está explícito para você ver.
- **Sem URL de banco**: o `spring-boot-docker-compose` (já no `pom.xml`) lê o seu `docker-compose.yml`, sobe/encontra o Postgres e injeta a conexão. Se preferir configurar na mão (ou rodar sem Docker Compose integrado), use:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/${POSTGRES_DB:paymenthub}
    username: ${POSTGRES_USER:paymenthub}
    password: ${POSTGRES_PASSWORD:paymenthub}
```

- **`paymenthub.review.*`** será lido na PH-3, quando ligarmos o serviço ao Spring.

---

### PH-2.2 — Migration `V1__create_payments.sql`

<!-- file: src/main/resources/db/migration/V1__create_payments.sql -->
```sql
CREATE TABLE payments (
    id           UUID           NOT NULL,
    provider     VARCHAR(50)    NOT NULL,
    external_id  VARCHAR(100)   NOT NULL,
    amount       NUMERIC(19, 4) NOT NULL,
    currency     VARCHAR(3)     NOT NULL,
    status       VARCHAR(20)    NOT NULL,
    received_at  TIMESTAMPTZ    NOT NULL,
    updated_at   TIMESTAMPTZ    NOT NULL,

    CONSTRAINT pk_payments PRIMARY KEY (id),
    CONSTRAINT uk_payments_provider_external_id UNIQUE (provider, external_id),
    CONSTRAINT ck_payments_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_payments_currency_length CHECK (char_length(currency) = 3),
    CONSTRAINT ck_payments_status CHECK (status IN ('RECEIVED', 'UNDER_REVIEW', 'CONFIRMED', 'FAILED'))
);

CREATE INDEX idx_payments_status ON payments (status);
```

**O que está acontecendo**

- **`NUMERIC(19, 4)`**: tipo exato de casas decimais. Nunca `FLOAT`/`DOUBLE` para dinheiro. Guardamos 4 casas para caber moedas com mais casas; o `Money` normaliza a escala quando lê de volta (150.0000 vira 150.00 em BRL).
- **`TIMESTAMPTZ`**: instante absoluto, casa com `java.time.Instant`.
- **`uk_payments_provider_external_id`**: é a idempotência garantida pelo banco. Não importa quantas instâncias da aplicação existam: só um insert vence.
- **`CHECK`**: o banco também se defende, caso alguém grave por fora da aplicação.
- **Nomes de constraint explícitos** (`pk_`, `uk_`, `ck_`, `idx_`): mensagens de erro e consultas ficam legíveis, e dá para referenciar a constraint no `ON CONFLICT`.
- **Migration publicada é imutável.** Se errou depois de aplicar, crie `V2__...`. Alterar o `V1` quebra o checksum do Flyway.

> Ajuste na documentação: o [modelo de dados](../dados/BANCO_DE_DADOS.md#modelo-de-dados) mostra `char currency`. Troque para `varchar(3)`.

---

### PH-2.3 — `PaymentEntity`

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/persistence/PaymentEntity.java -->
```java
package com.v1.paymenthub.adapter.out.persistence;

import com.v1.paymenthub.domain.model.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 50)
    private String provider;

    @Column(name = "external_id", nullable = false, length = 100)
    private String externalId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
```

**O que está acontecendo**

- **Esta é a classe "feia" de propósito**: construtor sem argumentos e setters são exigências do JPA. Por isso ela vive no adaptador e **nunca** aparece no core.
- **Lombok aqui, sim**: `@Getter`/`@Setter` economizam código repetitivo na borda. No domínio escrevemos à mão para você ver o Java.
- **`@NoArgsConstructor(access = PROTECTED)`**: o JPA consegue instanciar, mas o código da aplicação não deveria fazer `new PaymentEntity()`. O MapStruct gera o mapper no **mesmo pacote**, então enxerga o construtor protegido (se der erro, veja a armadilha 3).
- **`@Enumerated(EnumType.STRING)`**: grava o **nome** (`CONFIRMED`). O padrão é gravar a posição (0, 1, 2...), o que quebra silenciosamente se alguém reordenar o enum.
- **A entidade importa `PaymentStatus` do domínio**: tudo bem, o adaptador depende do domínio (seta para dentro). O contrário é que seria proibido.

---

### PH-2.4 — Repositório Spring Data

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/persistence/SpringDataPaymentRepository.java -->
```java
package com.v1.paymenthub.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface SpringDataPaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    Optional<PaymentEntity> findByProviderAndExternalId(String provider, String externalId);

    @Modifying
    @Query(value = """
            INSERT INTO payments (id, provider, external_id, amount, currency, status, received_at, updated_at)
            VALUES (:#{#p.id}, :#{#p.provider}, :#{#p.externalId}, :#{#p.amount}, :#{#p.currency},
                    :#{#p.status.name()}, :#{#p.receivedAt}, :#{#p.updatedAt})
            ON CONFLICT ON CONSTRAINT uk_payments_provider_external_id DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("p") PaymentEntity p);
}
```

**O que está acontecendo**

- **`interface ... extends JpaRepository`**: você escreve só a interface. O Spring Data gera a implementação em tempo de execução.
- **`findByProviderAndExternalId`**: o Spring Data **deriva a consulta pelo nome do método** (`WHERE provider = ? AND external_id = ?`).
- **Interface sem `public`**: é detalhe do adaptador. Só `JpaPaymentRepositoryAdapter` (mesmo pacote) a usa.
- **`insertIfAbsent`**: SQL nativo porque `ON CONFLICT` é recurso do PostgreSQL. Retorna o **número de linhas inseridas**: 1 (inseriu) ou 0 (já existia).
- **`:#{#p.id}`**: expressão SpEL que lê campos do parâmetro `p` (a entidade). Evita uma lista de 8 parâmetros.
- **Por que não `save()` e capturar a violação de UNIQUE?** No PostgreSQL, depois de um erro SQL a transação inteira fica abortada ("current transaction is aborted") e qualquer consulta seguinte falha. Com `ON CONFLICT DO NOTHING` não há erro, a transação continua válida e o serviço ainda consegue consultar o vencedor. Isso será crítico na PH-9.

---

### PH-2.5 — Mapper MapStruct

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/persistence/PaymentPersistenceMapper.java -->
```java
package com.v1.paymenthub.adapter.out.persistence;

import com.v1.paymenthub.domain.model.Money;
import com.v1.paymenthub.domain.model.Payment;
import com.v1.paymenthub.domain.model.PaymentId;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface PaymentPersistenceMapper {

    @Mapping(source = "id.value", target = "id")
    @Mapping(source = "money.amount", target = "amount")
    @Mapping(source = "money.currency.currencyCode", target = "currency")
    PaymentEntity toEntity(Payment payment);

    default Payment toDomain(PaymentEntity entity) {
        return Payment.restore(
                new PaymentId(entity.getId()),
                entity.getProvider(),
                entity.getExternalId(),
                Money.of(entity.getAmount(), entity.getCurrency()),
                entity.getStatus(),
                entity.getReceivedAt(),
                entity.getUpdatedAt());
    }
}
```

**O que está acontecendo**

- **MapStruct gera o código na compilação** (olhe `target/generated-sources/annotations/.../PaymentPersistenceMapperImpl.java`). Não há reflexão em tempo de execução, e erro de mapeamento vira **erro de compilação**.
- **`componentModel = "spring"`**: a classe gerada vira um `@Component`, injetável por construtor.
- **`@Mapping(source = "id.value", ...)`**: navega `payment.getId().value()` (o `record` `PaymentId`). O mesmo vale para `money.amount` e `money.currency.currencyCode`.
- **Campos com o mesmo nome** (`provider`, `externalId`, `status`, `receivedAt`, `updatedAt`) mapeiam sozinhos.
- **`toDomain` escrito à mão (`default`)**: o `Payment` não tem construtor público nem setters, só a fábrica `restore`. Quando o destino é um objeto de domínio rico, mapear na mão é mais claro e passa pelas validações (`Money.of` valida a moeda).
- **`restore` e não `receive`**: `receive` cria um pagamento novo (status `RECEIVED`, novo id). `restore` reconstrói um que já existe, preservando id, status e datas.
- **Lombok + MapStruct**: o `pom.xml` já tem o `lombok-mapstruct-binding`, que garante que o Lombok gere os setters **antes** do MapStruct rodar.

---

### PH-2.6 — Exceção de porta e adaptador

A exceção pertence à **porta** (é parte do contrato "se já existe, avise assim"), por isso vive em `application`.

<!-- file: src/main/java/com/v1/paymenthub/application/port/out/DuplicatePaymentException.java -->
```java
package com.v1.paymenthub.application.port.out;

public class DuplicatePaymentException extends RuntimeException {

    public DuplicatePaymentException(String provider, String externalId) {
        super("Payment already exists for provider=%s externalId=%s".formatted(provider, externalId));
    }
}
```

Documente o contrato na própria interface:

<!-- file: src/main/java/com/v1/paymenthub/application/port/out/PaymentRepository.java -->
```java
package com.v1.paymenthub.application.port.out;

import com.v1.paymenthub.domain.model.Payment;

import java.util.Optional;

public interface PaymentRepository {

    Optional<Payment> findByProviderAndExternalId(String provider, String externalId);

    /**
     * Grava um pagamento novo.
     *
     * @throws DuplicatePaymentException se já existir pagamento com o mesmo (provider, externalId)
     */
    void save(Payment payment);
}
```

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/persistence/JpaPaymentRepositoryAdapter.java -->
```java
package com.v1.paymenthub.adapter.out.persistence;

import com.v1.paymenthub.application.port.out.DuplicatePaymentException;
import com.v1.paymenthub.application.port.out.PaymentRepository;
import com.v1.paymenthub.domain.model.Payment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Component
public class JpaPaymentRepositoryAdapter implements PaymentRepository {

    private final SpringDataPaymentRepository jpa;
    private final PaymentPersistenceMapper mapper;

    public JpaPaymentRepositoryAdapter(SpringDataPaymentRepository jpa, PaymentPersistenceMapper mapper) {
        this.jpa = jpa;
        this.mapper = mapper;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Payment> findByProviderAndExternalId(String provider, String externalId) {
        return jpa.findByProviderAndExternalId(provider, externalId).map(mapper::toDomain);
    }

    @Override
    @Transactional
    public void save(Payment payment) {
        int inserted = jpa.insertIfAbsent(mapper.toEntity(payment));
        if (inserted == 0) {
            throw new DuplicatePaymentException(payment.getProvider(), payment.getExternalId());
        }
    }
}
```

**O que está acontecendo**

- **`implements PaymentRepository`**: este é **o adaptador**. O core só conhece a interface.
- **Apenas este adaptador é anotado com `@Component`**: o `ReceivePaymentService` continua sem anotações e será montado por uma classe de configuração (PH-3).
- **`@Transactional`**: `@Modifying` exige transação. Com `REQUIRED` (padrão), se já existir uma transação externa o método **entra nela** (útil na PH-9). Sem transação externa, abre a sua própria.
- **`readOnly = true`** na leitura: dica de otimização para o Hibernate e o driver.
- **O adaptador traduz**: "0 linhas inseridas" (conceito do banco) vira `DuplicatePaymentException` (conceito do core).
- **`mapper::toDomain`**: referência de método, atalho para `entity -> mapper.toDomain(entity)`.

---

### PH-2.7 — Ajustar o `ReceivePaymentService` para a corrida

Apenas o trecho do `save` muda. Troque este bloco:

```java
        repository.save(payment);
        publisher.publish(PaymentProcessedEvent.from(payment));

        return new ReceivePaymentResult(payment.getId(), payment.getStatus(), false);
```

por este:

```java
        try {
            repository.save(payment);
        } catch (DuplicatePaymentException e) {
            Payment winner = repository
                    .findByProviderAndExternalId(command.provider(), command.externalId())
                    .orElseThrow(() -> e);
            return new ReceivePaymentResult(winner.getId(), winner.getStatus(), true);
        }
        publisher.publish(PaymentProcessedEvent.from(payment));

        return new ReceivePaymentResult(payment.getId(), payment.getStatus(), false);
```

E adicione o import `com.v1.paymenthub.application.port.out.DuplicatePaymentException`.

**O que está acontecendo**

- **O `find` do início continua** (caminho rápido para o caso comum). O `catch` cobre só a janela de corrida.
- **Quem perdeu a corrida não publica evento**: o vencedor já publicou o dele. Sem isso haveria evento duplicado.
- **`.orElseThrow(() -> e)`**: se, por algum motivo, o vencedor não for encontrado (por exemplo, apagado entre as duas consultas), relança a exceção original em vez de inventar um resultado.
- **Mudou só o serviço da camada `application`**: nenhuma linha de Spring ou JPA entrou no core.

Teste unitário (sem Spring), usando um repositório que simula a corrida:

<!-- file: src/test/java/com/v1/paymenthub/application/service/ReceivePaymentServiceRaceTest.java -->
```java
package com.v1.paymenthub.application.service;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.application.port.out.DuplicatePaymentException;
import com.v1.paymenthub.application.port.out.PaymentRepository;
import com.v1.paymenthub.domain.model.Money;
import com.v1.paymenthub.domain.model.Payment;
import com.v1.paymenthub.domain.model.PaymentStatus;
import com.v1.paymenthub.domain.policy.PaymentReviewPolicy;
import com.v1.paymenthub.support.RecordingPaymentEventPublisher;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ReceivePaymentServiceRaceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T10:00:00Z"), ZoneOffset.UTC);

    /** Simula: o find não vê nada, o save perde a corrida, o segundo find enxerga o vencedor. */
    private static class LosesTheRaceRepository implements PaymentRepository {

        private final Payment winner;
        private boolean raceHappened;

        LosesTheRaceRepository(Payment winner) {
            this.winner = winner;
        }

        @Override
        public Optional<Payment> findByProviderAndExternalId(String provider, String externalId) {
            return raceHappened ? Optional.of(winner) : Optional.empty();
        }

        @Override
        public void save(Payment payment) {
            raceHappened = true;
            throw new DuplicatePaymentException(payment.getProvider(), payment.getExternalId());
        }
    }

    @Test
    void shouldReturnWinnerAsDuplicateWhenSaveLosesTheRace() {
        Payment winner = Payment.receive("provider-a", "evt-1", Money.of(new BigDecimal("150.00"), "BRL"), CLOCK.instant());
        winner.confirm(CLOCK.instant());
        RecordingPaymentEventPublisher publisher = new RecordingPaymentEventPublisher();
        ReceivePaymentService service = new ReceivePaymentService(
                new LosesTheRaceRepository(winner),
                publisher,
                new PaymentReviewPolicy(Money.of(new BigDecimal("10000.00"), "BRL")),
                CLOCK);

        ReceivePaymentResult result = service.execute(
                new ReceivePaymentCommand("provider-a", "evt-1", new BigDecimal("150.00"), "BRL"));

        assertThat(result.duplicate()).isTrue();
        assertThat(result.paymentId()).isEqualTo(winner.getId());
        assertThat(result.status()).isEqualTo(PaymentStatus.CONFIRMED);
        assertThat(publisher.events()).isEmpty();
    }
}
```

---

### PH-2.8 — Infraestrutura de teste com Testcontainers

<!-- file: src/test/java/com/v1/paymenthub/support/TestContainersConfig.java -->
```java
package com.v1.paymenthub.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestContainersConfig {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:17"));
    }
}
```

**O que está acontecendo**

- **Postgres real em Docker durante o teste**, em vez de H2. O mesmo banco da produção, com o mesmo SQL (`ON CONFLICT`, `TIMESTAMPTZ`). Banco em memória diferente esconde bugs que só aparecem em produção.
- **`@ServiceConnection`**: o Spring Boot lê host, porta, usuário e senha do container e **configura o `DataSource` sozinho**. Nada de `@DynamicPropertySource`.
- **`PostgreSQLContainer`** no pacote `org.testcontainers.postgresql` e **sem generics**: mudanças do Testcontainers 2.x. Se você ver tutoriais com `PostgreSQLContainer<?>` e `org.testcontainers.containers`, são da versão 1.x.
- **Requer Docker rodando.** No Fedora: `systemctl status docker` e usuário no grupo `docker` (veja o SETUP-FEDORA).

---

### PH-2.9 — Teste de integração do adaptador

<!-- file: src/test/java/com/v1/paymenthub/adapter/out/persistence/JpaPaymentRepositoryAdapterIT.java -->
```java
package com.v1.paymenthub.adapter.out.persistence;

import com.v1.paymenthub.application.port.out.DuplicatePaymentException;
import com.v1.paymenthub.domain.model.Money;
import com.v1.paymenthub.domain.model.Payment;
import com.v1.paymenthub.domain.model.PaymentStatus;
import com.v1.paymenthub.support.TestContainersConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestContainersConfig.class, JpaPaymentRepositoryAdapter.class, PaymentPersistenceMapperImpl.class})
class JpaPaymentRepositoryAdapterIT {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    @Autowired
    JpaPaymentRepositoryAdapter adapter;

    @Autowired
    JdbcTemplate jdbc;

    private Payment newPayment(String externalId, String amount) {
        Payment payment = Payment.receive("provider-a", externalId, Money.of(new BigDecimal(amount), "BRL"), NOW);
        payment.confirm(NOW);
        return payment;
    }

    @Test
    void shouldSaveAndReadBackAllFields() {
        Payment payment = newPayment("evt-1", "150.00");

        adapter.save(payment);
        Payment loaded = adapter.findByProviderAndExternalId("provider-a", "evt-1").orElseThrow();

        assertThat(loaded.getId()).isEqualTo(payment.getId());
        assertThat(loaded.getMoney()).isEqualTo(Money.of(new BigDecimal("150.00"), "BRL"));
        assertThat(loaded.getStatus()).isEqualTo(PaymentStatus.CONFIRMED);
        assertThat(loaded.getReceivedAt()).isEqualTo(NOW);
        assertThat(loaded.getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    void shouldReturnEmptyWhenPaymentDoesNotExist() {
        assertThat(adapter.findByProviderAndExternalId("provider-a", "nao-existe")).isEmpty();
    }

    @Test
    void shouldThrowDuplicateWhenSameProviderAndExternalIdAreSavedTwice() {
        adapter.save(newPayment("evt-2", "10.00"));

        assertThatThrownBy(() -> adapter.save(newPayment("evt-2", "99.00")))
                .isInstanceOf(DuplicatePaymentException.class);

        Integer rows = jdbc.queryForObject(
                "SELECT count(*) FROM payments WHERE provider = 'provider-a' AND external_id = 'evt-2'",
                Integer.class);
        assertThat(rows).isEqualTo(1);
    }
}
```

**O que está acontecendo**

- **`@DataJpaTest`** sobe só a "fatia" de persistência (entidades, Spring Data, Flyway, `DataSource`), sem controllers e sem Camel. É mais rápido que subir tudo.
- **`replace = NONE`**: por padrão o Spring troca seu banco por um H2 em memória. Aqui dizemos "não troque, use o Postgres do container".
- **`properties = ddl-auto=validate`**: o teste só passa se o Hibernate concordar com o schema criado pela migration. Isso valida `PaymentEntity` contra `V1__create_payments.sql`.
- **`@Import(...)`**: a fatia não escaneia `@Component`. Importamos explicitamente o adaptador e o mapper gerado (`PaymentPersistenceMapperImpl` só existe depois de `mvn compile`).
- **O teste de duplicado checa o banco por fora do JPA** (`JdbcTemplate`) para provar que há **1 linha** e que o valor `99.00` não sobrescreveu o original.
- **Sufixo `IT`**: teste de integração. O Surefire roda `*Test`; o Failsafe (PH-6) roda `*IT`.
- **`@DataJpaTest` é transacional e dá rollback** ao fim de cada teste, então os testes não vazam dados entre si.

---

## 8. Definition of Done

- [ ] `mvn verify` verde (inclui o `JpaPaymentRepositoryAdapterIT` com Docker rodando)
- [ ] `flyway_schema_history` mostra o `V1` aplicado ao subir a aplicação (`docker exec -it payment-hub-postgres psql -U paymenthub -c "select version, success from flyway_schema_history;"`)
- [ ] `domain` e `application` sem imports de Spring, Jakarta ou Camel (exceto o novo `DuplicatePaymentException`, que é Java puro)
- [ ] Nenhuma entidade JPA aparece fora de `adapter.out.persistence`
- [ ] Commit: `feat(persistence): postgres adapter with flyway and idempotent insert`
- [ ] Você consegue explicar por que `ON CONFLICT DO NOTHING` é melhor que capturar a violação de UNIQUE

## 9. Glossário Java desta story

| Conceito | Onde apareceu |
|---|---|
| Anotações JPA (`@Entity`, `@Id`, `@Column`, `@Enumerated`) | `PaymentEntity` |
| Lombok (`@Getter`, `@Setter`, `@NoArgsConstructor`) | `PaymentEntity` |
| Derived query (consulta pelo nome do método) | `findByProviderAndExternalId` |
| SQL nativo + SpEL em `@Query` | `insertIfAbsent` |
| Annotation processor (MapStruct gera código) | `PaymentPersistenceMapper` |
| Método `default` em interface | `toDomain` |
| Referência de método (`mapper::toDomain`) | adaptador |
| Text block (`"""`) | SQL dentro do `@Query` |
| `@Transactional` (REQUIRED, readOnly) | adaptador |
| Test slice (`@DataJpaTest`) e `@ServiceConnection` | teste de integração |

## 10. Armadilhas comuns

1. **Import de `@DataJpaTest` não resolve** (a classe mudou de pacote no Boot 4): apague o import, digite `DataJpaTest` e deixe o IntelliJ sugerir (`Alt+Enter`). O mesmo vale para `AutoConfigureTestDatabase`. Confirme também que `spring-boot-starter-data-jpa-test` está no `pom.xml` (está).
2. **`relation "payments" does not exist` no teste**: a migration não rodou na fatia. Verifique que `spring-boot-starter-flyway` e `spring-boot-starter-flyway-test` estão no `pom.xml` e que o arquivo está em `src/main/resources/db/migration` com o nome exato `V1__create_payments.sql` (dois underscores).
3. **MapStruct reclama de construtor protegido**: se a geração falhar na entidade, troque `@NoArgsConstructor(access = AccessLevel.PROTECTED)` por `@NoArgsConstructor` simples.
4. **`Schema-validation: wrong column type`**: o tipo da coluna não bate com o campo da entidade (por exemplo `CHAR` vs `VARCHAR`). Corrija na **migration nova**, nunca editando o `V1` já aplicado (`mvn flyway` reclamaria do checksum). Em desenvolvimento local você pode derrubar o volume: `docker compose down -v`.
5. **Alterar `V1` depois de aplicado**: "Migration checksum mismatch". Crie `V2`.
6. **Capturar `DataIntegrityViolationException` no serviço**: o core passaria a conhecer Spring. Quem traduz é o adaptador.
7. **`PaymentEntity` indo parar no `ReceivePaymentResult` ou no JSON**: a entidade nunca sai do adaptador.
8. **Esquecer `docker compose up -d`**: o `IT` usa Testcontainers (não precisa do compose), mas rodar a aplicação precisa do Postgres do compose (ou do `spring-boot-docker-compose` subindo-o).

## 11. Próxima story

**PH-3 — Entrada HTTP do Provedor A:** ligar o core ao Spring (`UseCaseConfig`), controller `POST /api/v1/webhooks/provider-a`, mapper do provedor, tradução de exceções em `ProblemDetail` e OpenAPI. Inclui um teste de ponta a ponta com duas requisições simultâneas provando a idempotência.
