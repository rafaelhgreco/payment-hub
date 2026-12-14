# Template de Scaffolding de Módulo

[← Voltar ao README](../../README.md)

> Use este template para criar **qualquer novo módulo** em `src/modules/<modulo-kebab-case>/`. Copie a árvore, renomeie `<modulo>` e preencha os TODOs.

---

## Árvore Completa (Copie e Cole)

```
src/
├── main/
│   ├── java/
│   │   └── com.v1.paymenthub.modules.<modulo>/
│   │       ├── <Modulo>Config.java                    # @Configuration do módulo
│   │       ├── adapter/
│   │       │   ├── in/
│   │       │   │   ├── web/
│   │       │   │   │   └── <Recurso>Controller.java   # @RestController (se HTTP)
│   │       │   │   ├── camel/
│   │       │   │   │   └── <Assunto><Direcao>Route.java # RouteBuilder (se Camel)
│   │       │   │   └── cli/                           # (opcional)
│   │       │   └── out/
│   │       │       ├── persistence/
│   │       │       │   ├── <Agregado>Entity.java          # @Entity JPA
│   │       │       │   ├── SpringData<Agregado>Repository.java # extends JpaRepository
│   │       │       │   ├── <Agregado>PersistenceMapper.java  # @Mapper Entity ↔ Domain
│   │       │       │   └── Jpa<Agregado>RepositoryAdapter.java # implements PortOut Repository
│   │       │       ├── messaging/
│   │       │       │   ├── <Agregado>EventPublisherAdapter.java # implements PortOut EventPublisher
│   │       │       │   └── <Assunto>PublishRoute.java       # RouteBuilder publicação
│   │       │       └── http/
│   │       │           ├── <Destino>Notifier.java           # PortOut interface (se chama outro módulo/external)
│   │       │           ├── <Destino>NotifierAdapter.java    # implements PortOut
│   │       │           └── <Destino>Mapper.java             # ACL: Domain → Command/DTO
│   │       ├── application/
│   │       │   ├── port/
│   │       │   │   ├── in/
│   │       │   │   │   ├── <Verbo><Substantivo>UseCase.java      # Interface
│   │       │   │   │   ├── <Verbo><Substantivo>Command.java      # record
│   │       │   │   │   └── <Verbo><Substantivo>Result.java       # record
│   │       │   │   └── out/
│   │       │   │       ├── <Agregado>Repository.java              # Interface
│   │       │   │       ├── <Agregado>EventPublisher.java          # Interface
│   │       │   │       └── <Destino>Notifier.java                 # Interface (se síncrono)
│   │       │   ├── use-case/                          # (opcional, se não usar Service)
│   │       │   │   └── <Verbo><Substantivo>UseCaseImpl.java
│   │       │   └── service/
│   │       │       └── <Verbo><Substantivo>Service.java         # Implementa UseCase
│   │       └── domain/
│   │           ├── model/
│   │           │   ├── <Agregado>.java                    # Entidade raiz
│   │           │   ├── <ValueObject>.java                 # record imutável
│   │           │   └── <Enum>.java                        # Enum de domínio
│   │           ├── policy/
│   │           │   └── <Substantivo><Regra>Policy.java    # Policy/Strategy
│   │           ├── event/
│   │           │   └── <Substantivo><Particípio>Event.java # record Domain Event
│   │           └── exception/
│   │               ├── <Problema>Exception.java           # extends DomainException
│   │               └── DomainException.java               # (ou herda do sharedkernel)
│   │
│   └── resources/
│       └── db/migration/
│           └── V<versao>__<descricao>.sql               # Flyway (se módulo tem tabelas próprias)
│
└── test/
    └── java/com/v1/paymenthub/modules/<modulo>/
        ├── domain/
        │   ├── model/
        │   │   └── <Agregado>Test.java
        │   └── policy/
        │       └── <Policy>Test.java
        ├── application/
        │   └── service/
        │       └── <Service>Test.java
        ├── adapter/
        │   ├── in/
        │   │   ├── web/
        │   │   │   └── <Controller>Test.java
        │   │   └── camel/
        │   │       └── <Route>IT.java                     # Testcontainers
        │   └── out/
        │       ├── persistence/
        │       │   └── <Adapter>IT.java                   # Testcontainers PG
        │       └── messaging/
        │           └── <Adapter>IT.java                   # Testcontainers RabbitMQ
        └── architecture/
            └── <Modulo>ArchitectureTest.java              # ArchUnit regras do módulo
```

---

## Arquivos Mínimos Obrigatórios (Para Começar)

### 1. `<Modulo>Config.java` — Wiring do Módulo

```java
package com.v1.paymenthub.modules.<modulo>.config;

import com.v1.paymenthub.modules.<modulo>.application.port.in.<UseCase>;
import com.v1.paymenthub.modules.<modulo>.application.service.<Service>;
import com.v1.paymenthub.modules.<modulo>.application.port.out.<RepositoryPort>;
import com.v1.paymenthub.modules.<modulo>.application.port.out.<EventPublisherPort>;
import com.v1.paymenthub.modules.<modulo>.adapter.out.persistence.Jpa<RepositoryPort>Adapter;
import com.v1.paymenthub.modules.<modulo>.adapter.out.messaging.Camel<EventPublisherPort>Adapter;
import com.v1.paymenthub.modules.<modulo>.domain.policy.<Policy>;
import com.v1.paymenthub.modules.<modulo>.domain.model.<ValueObject>;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class <Modulo>Config {

    @Bean
    <RepositoryPort> <repositoryPort>(Jpa<RepositoryPort>Adapter adapter) {
        return adapter;
    }

    @Bean
    <EventPublisherPort> <eventPublisherPort>(Camel<EventPublisherPort>Adapter adapter) {
        return adapter;
    }

    @Bean
    <Policy> <policy>() {
        return new <Policy>(<ValueObject>.of(...)); // Configurar thresholds
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    <UseCase> <useCase>(
            <RepositoryPort> repository,
            <EventPublisherPort> publisher,
            <Policy> policy,
            Clock clock) {
        return new <Service>(repository, publisher, policy, clock);
    }
}
```

### 2. `domain/model/<Agregado>.java` — Entidade Raiz

```java
package com.v1.paymenthub.modules.<modulo>.domain.model;

import com.v1.paymenthub.modules.<modulo>.domain.exception.<Exception>;
import com.v1.paymenthub.sharedkernel.model.<SharedVO>; // Se usar shared kernel

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public final class <Agregado> {
    
    private final <IdType> id;
    private final <StatusEnum> status;
    private final Instant createdAt;
    private Instant updatedAt;
    
    // Construtor privado
    private <Agregado>(<IdType> id, <StatusEnum> status, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id);
        this.status = Objects.requireNonNull(status);
        this.createdAt = Objects.requireNonNull(createdAt);
        this.updatedAt = Objects.requireNonNull(updatedAt);
    }
    
    // Factory: criação nova
    public static <Agregado> create(<Params> params, Instant now) {
        // Validações de negócio
        return new <Agregado>(<IdType>.newId(), <StatusEnum>.INITIAL, now, now);
    }
    
    // Factory: restauração do banco
    public static <Agregado> restore(<Params> params) {
        return new <Agregado>(...);
    }
    
    // Métodos de intenção (nunca setters)
    public void confirm(Instant now) {
        transitionTo(<StatusEnum>.CONFIRMED, now);
    }
    
    public void fail(Instant now) {
        transitionTo(<StatusEnum>.FAILED, now);
    }
    
    private void transitionTo(<StatusEnum> target, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw new <Exception>("<Agregado> %s cannot go from %s to %s".formatted(id, status, target));
        }
        this.status = target;
        this.updatedAt = now;
    }
    
    // Getters (para MapStruct)
    public <IdType> getId() { return id; }
    public <StatusEnum> getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
```

### 3. `application/port/in/<Verbo><Substantivo>UseCase.java` — Porta de Entrada

```java
package com.v1.paymenthub.modules.<modulo>.application.port.in;

public interface <Verbo><Substantivo>UseCase {
    <Verbo><Substantivo>Result execute(<Verbo><Substantivo>Command command);
}
```

### 4. `application/port/in/<Verbo><Substantivo>Command.java` — Comando (record)

```java
package com.v1.paymenthub.modules.<modulo>.application.port.in;

public record <Verbo><Substantivo>Command(
    String campo1,
    String campo2,
    <SharedVO> valor  // Ex: Money do shared kernel
) {}
```

### 5. `application/port/in/<Verbo><Substantivo>Result.java` — Resultado (record)

```java
package com.v1.paymenthub.modules.<modulo>.application.port.in;

public record <Verbo><Substantivo>Result(
    String aggregateId,
    <StatusEnum> status,
    boolean duplicate
) {}
```

### 6. `application/port/out/<Agregado>Repository.java` — Porta Saída Persistência

```java
package com.v1.paymenthub.modules.<modulo>.application.port.out;

import com.v1.paymenthub.modules.<modulo>.domain.model.<Agregado>;

import java.util.Optional;

public interface <Agregado>Repository {
    Optional<<Agregado>> findById(<IdType> id);
    Optional<<Agregado>> findBy<NaturalKey>(String naturalKey);
    void save(<Agregado> aggregate);
    boolean existsBy<NaturalKey>(String naturalKey);
}
```

### 7. `application/port/out/<Agregado>EventPublisher.java` — Porta Saída Eventos

```java
package com.v1.paymenthub.modules.<modulo>.application.port.out;

import com.v1.paymenthub.modules.<modulo>.domain.event.<Agregado>Event;

public interface <Agregado>EventPublisher {
    void publish(<Agregado>Event event);
}
```

### 8. `application/service/<Verbo><Substantivo>Service.java` — Serviço de Aplicação

```java
package com.v1.paymenthub.modules.<modulo>.application.service;

import com.v1.paymenthub.modules.<modulo>.application.port.in.*;
import com.v1.paymenthub.modules.<modulo>.application.port.out.*;
import com.v1.paymenthub.modules.<modulo>.domain.model.*;
import com.v1.paymenthub.modules.<modulo>.domain.policy.*;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

public class <Verbo><Substantivo>Service implements <Verbo><Substantivo>UseCase {
    
    private final <Agregado>Repository repository;
    private final <Agregado>EventPublisher publisher;
    private final <Policy> policy;
    private final Clock clock;
    
    public <Verbo><Substantivo>Service(
            <Agregado>Repository repository,
            <Agregado>EventPublisher publisher,
            <Policy> policy,
            Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.publisher = Objects.requireNonNull(publisher);
        this.policy = Objects.requireNonNull(policy);
        this.clock = Objects.requireNonNull(clock);
    }
    
    @Override
    public <Verbo><Substantivo>Result execute(<Verbo><Substantivo>Command command) {
        // 1. Idempotência: consulta antes de criar
        Optional<<Agregado>> existing = repository.findBy<NaturalKey>(command.naturalKey());
        if (existing.isPresent()) {
            <Agregado> agg = existing.get();
            return new <Verbo><Substantivo>Result(agg.getId().toString(), agg.getStatus(), true);
        }
        
        // 2. Cria agregado via factory
        Instant now = clock.instant();
        <Agregado> aggregate = <Agregado>.create(command, now);
        
        // 3. Aplica políticas de negócio
        if (policy.requires<Action>(aggregate)) {
            aggregate.<action>(now);
        } else {
            aggregate.confirm(now);
        }
        
        // 4. Persiste e publica evento
        repository.save(aggregate);
        publisher.publish(<Agregado>Event.from(aggregate));
        
        return new <Verbo><Substantivo>Result(aggregate.getId().toString(), aggregate.getStatus(), false);
    }
}
```

### 9. `domain/event/<Agregado>Event.java` — Domain Event

```java
package com.v1.paymenthub.modules.<modulo>.domain.event;

import com.v1.paymenthub.modules.<modulo>.domain.model.*;
import com.v1.paymenthub.sharedkernel.model.Money; // Exemplo

import java.time.Instant;
import java.util.UUID;

public record <Agregado>Event(
    String eventId,
    int version,
    Instant occurredAt,
    String aggregateId,
    // Campos relevantes do agregado (snapshot mínimo)
    String campo1,
    Money amount,
    <StatusEnum> status
) {
    public static <Agregado>Event from(<Agregado> aggregate) {
        return new <Agregado>Event(
            UUID.randomUUID().toString(),
            1, // v1
            Instant.now(),
            aggregate.getId().toString(),
            // ... campos ...
        );
    }
}
```

### 10. `<Modulo>ArchitectureTest.java` — Validação ArchUnit do Módulo

```java
package com.v1.paymenthub.modules.<modulo>.architecture;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;

@AnalyzeClasses(packages = "com.v1.paymenthub.modules.<modulo>")
public class <Modulo>ArchitectureTest {
    
    @ArchTest
    static final ArchRule domainDoesNotDependOnFrameworks =
        noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "..application..", "..adapter..",
                "org.springframework..", "jakarta..", "org.apache.camel..",
                "org.mapstruct..", "lombok..");
    
    @ArchTest
    static final ArchRule applicationDoesNotDependOnAdaptersOrFrameworks =
        noClasses().that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "..adapter..", "org.springframework..", "jakarta..", "org.apache.camel..");
    
    @ArchTest
    static final ArchRule adaptersDoNotDependOnEachOther =
        noClasses().that().resideInAPackage("..adapter.in..")
            .should().dependOnClassesThat().resideInAPackage("..adapter.out..");
    
    @ArchTest
    static final ArchRule noDirectModuleToModuleDependency =
        noClasses().that().resideInAPackage("..modules.<modulo>..")
            .should().dependOnClassesThat()
            .resideInAPackage("..modules..")
            .andShould().notBeInSameModule(); // Predicate customizado
}
```

---

## Checklist de Criação (Termite: Task 0)

- [ ] Criar pasta `src/main/java/com/v1/paymenthub/modules/<modulo-kebab-case>/`
- [ ] Criar `<Modulo>Config.java` com wiring completo
- [ ] Criar domain model (Agregado, VOs, Enum, Policy, Event, Exception)
- [ ] Criar application ports (in: UseCase, Command, Result; out: Repository, EventPublisher)
- [ ] Criar application service implementando UseCase
- [ ] Criar adapter.out.persistence (Entity, SpringDataRepository, Mapper, Adapter)
- [ ] Criar adapter.out.messaging (EventPublisherAdapter, PublishRoute)
- [ ] Criar adapter.in.web OU adapter.in.camel (conforme entrada)
- [ ] Criar testes: domain (unit), application (unit com fakes), adapter (IT com Testcontainers)
- [ ] Criar `<Modulo>ArchitectureTest.java` com regras ArchUnit
- [ ] Adicionar migration Flyway em `src/main/resources/db/migration/` (se tabelas próprias)
- [ ] Registrar `<Modulo>Config` no component-scan global ou `@Import` em `infra/config/PaymentHubConfig.java`
- [ ] Rodar `mvn test` e `mvn verify` — **build deve passar com zero warnings ArchUnit**