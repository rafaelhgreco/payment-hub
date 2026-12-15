# Graph Report - payment-hub  (2026-12-14)

## Corpus Check
- 77 files · ~49,124 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 4 file(s) not represented in the graph (top: (none) 1, .example 1, .cmd 1)

## Summary
- 689 nodes · 1116 edges · 36 communities (30 shown, 6 thin omitted)
- Extraction: 90% EXTRACTED · 10% INFERRED · 0% AMBIGUOUS · INFERRED: 117 edges (avg confidence: 0.94)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `9984afaf`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- PaymentRepository
- ReceivePaymentUseCase
- README.md
- postgres
- Payment
- PaymentHubConfig
- 7. Subtasks
- PH-5 — Provedor B (SFTP + CSV) e Provedor C (fila)
- PH-8 — Segurança e observabilidade
- Padrões de testes
- PH-9 — Outbox pattern
- PH-2 — Persistência: Flyway, JPA e Testcontainers
- PH-7 — CI com GitHub Actions e Dockerfile
- PaymentId
- PH-6 — Qualidade: ArchUnit, JaCoCo, Spotless e SonarQube
- Comunicação Entre Módulos
- TestcontainersConfiguration.java
- Arquivos Mínimos Obrigatórios (Para Começar)
- Money
- sonarqube
- PaymentStatus
- HealthController.java
- PH-1 — Domínio de pagamentos e caso de uso `ReceivePayment` (sem Spring)
- domain/model/Payment.java
- Arquitetura adotada
- PaymenthubApplication.java
- Getting Started
- Money.java
- postgres
- PaymentStatus
- Regras de Dependência (ArchUnit — Build Failure)
- ProviderType
- ProviderType
- spring
- com.v1:paymenthub

## God Nodes (most connected - your core abstractions)
1. `Money` - 41 edges
2. `Payment` - 34 edges
3. `PaymentId` - 27 edges
4. `PaymentStatus` - 23 edges
5. `PaymentRepository` - 20 edges
6. `PaymentEntity` - 19 edges
7. `ReceivePaymentUseCase` - 19 edges
8. `ReceivePaymentCommand` - 17 edges
9. `MerchantNotifier` - 16 edges
10. `PaymentsConfig` - 15 edges

## Surprising Connections (you probably didn't know these)
- `Tabela de Dependências (Modular)` --references--> `PaymentsConfig`  [INFERRED]
  docs/arquitetura/MAPA_SISTEMA.md → src/main/java/com/v1/paymenthub/modules/payments/PaymentsConfig.java
- `1. Contexto` --references--> `ReceivePaymentCommand`  [INFERRED]
  docs/stories/PH-5-provedores-b-c.md → src/main/java/com/v1/paymenthub/modules/payments/application/port/in/ReceivePaymentCommand.java
- `8. Definition of Done` --references--> `ReceivePaymentCommand`  [INFERRED]
  docs/stories/PH-5-provedores-b-c.md → src/main/java/com/v1/paymenthub/modules/payments/application/port/in/ReceivePaymentCommand.java
- `PH-5.3 — Rotas do Provedor B` --references--> `ReceivePaymentCommand`  [INFERRED]
  docs/stories/PH-5-provedores-b-c.md → src/main/java/com/v1/paymenthub/modules/payments/application/port/in/ReceivePaymentCommand.java
- `Convenções que valem para todas as stories` --references--> `ReceivePaymentCommand`  [INFERRED]
  docs/stories/README.md → src/main/java/com/v1/paymenthub/modules/payments/application/port/in/ReceivePaymentCommand.java

## Import Cycles
- None detected.

## Communities (36 total, 6 thin omitted)

### Community 0 - "PaymentRepository"
Cohesion: 0.06
Nodes (27): Configuração do Módulo (`<Modulo>Config.java`), Estrutura Modular Hexagonal, Migração do Código Existente, Proibições Estritas (Build Failure no ArchUnit), Regras de Dependência (Validadas por ArchUnit), Regras de Nomenclatura, Tabela de Dependências Permitidas, Árvore de Diretórios Obrigatória (+19 more)

### Community 1 - "ReceivePaymentUseCase"
Cohesion: 0.06
Nodes (27): 10. Armadilhas comuns, 11. Próxima story, 1. Contexto, 2. Objetivo, 3. Fora de escopo, 4. Decisões de design, 5. Critérios de aceite, 6. Mapa: como tudo se conecta (+19 more)

### Community 2 - "README.md"
Cohesion: 0.05
Nodes (32): Já no projeto, Planejado, Stack definida, Banco de dados, Convenções de banco e Flyway, Modelo de dados, Fluxo 1: webhook HTTP, Fluxo 2: entradas Camel (SFTP e fila) (+24 more)

### Community 3 - "postgres"
Cohesion: 0.06
Nodes (44): POSTGRES_DB, POSTGRES_PASSWORD, POSTGRES_USER, RABBITMQ_DEFAULT_PASS, RABBITMQ_DEFAULT_USER, interval, retries, test (+36 more)

### Community 4 - "Payment"
Cohesion: 0.07
Nodes (9): PH-1.10 — Testes com fakes, PaymentEntity, Payment, PaymentStatus, CONFIRMED, FAILED, RECEIVED, UNDER_REVIEW (+1 more)

### Community 5 - "PaymentHubConfig"
Cohesion: 0.09
Nodes (20): Comunicação Entre Módulos (ACL + Domain Events), Mapa de Classes do Core (Módulo `payments`), Mapa do sistema, Migração do Código Legado (PH-10), O Hexágono do Módulo `payments` (Detalhado), Onde cada tecnologia vive (Atualizado), Regra de Dependência (Modular), Tabela de Dependências (Modular) (+12 more)

### Community 6 - "7. Subtasks"
Cohesion: 0.07
Nodes (27): Princípios gerais, 10. Armadilhas comuns, 11. Próxima story, 1. Contexto, 2. Objetivo, 3. Fora de escopo, 4. Decisões de design, 5. Critérios de aceite (+19 more)

### Community 7 - "PH-5 — Provedor B (SFTP + CSV) e Provedor C (fila)"
Cohesion: 0.09
Nodes (22): 10. Armadilhas comuns, 11. Próxima story, 1. Contexto, 2. Objetivo, 3. Fora de escopo, 4. Decisões de design, 5. Critérios de aceite, 6. Mapa: como tudo se conecta (+14 more)

### Community 8 - "PH-8 — Segurança e observabilidade"
Cohesion: 0.09
Nodes (22): 10. Armadilhas comuns, 11. Próxima story, 1. Contexto, 2. Objetivo, 3. Fora de escopo, 4. Decisões de design, 5. Critérios de aceite, 6. Mapa: como tudo se conecta (+14 more)

### Community 9 - "Padrões de testes"
Cohesion: 0.10
Nodes (20): 1. Domain Tests (Unit — Pure Java), 2. Application Service Tests (Unit — Fakes), 3. Adapter In Tests, 4. Adapter Out Tests (Integration — Testcontainers), Camel (Rota Entrada) — Testcontainers RabbitMQ/SFTP, Checklist Contratos, Cobertura Mínima por Tipo, Consumer-Driven Contract (Pact ou Spring Cloud Contract) (+12 more)

### Community 10 - "PH-9 — Outbox pattern"
Cohesion: 0.10
Nodes (21): 10. Armadilhas comuns, 11. Próximos passos (depois da PH-9), 1. Contexto, 2. Objetivo, 3. Fora de escopo, 4. Decisões de design, 5. Critérios de aceite, 6. Mapa: como tudo se conecta (+13 more)

### Community 11 - "PH-2 — Persistência: Flyway, JPA e Testcontainers"
Cohesion: 0.10
Nodes (20): 10. Armadilhas comuns, 11. Próxima story, 1. Contexto, 2. Objetivo, 3. Fora de escopo, 4. Decisões de design, 5. Critérios de aceite, 6. Mapa: como tudo se conecta (+12 more)

### Community 12 - "PH-7 — CI com GitHub Actions e Dockerfile"
Cohesion: 0.11
Nodes (18): 10. Armadilhas comuns, 11. Próxima story, 1. Contexto, 2. Objetivo, 3. Fora de escopo, 4. Decisões de design, 5. Critérios de aceite, 6. Mapa: pipeline (+10 more)

### Community 13 - "PaymentId"
Cohesion: 0.18
Nodes (5): Métodos, variáveis e constantes, 9. Glossário Java desta story, PH-1.3 — `PaymentId`, PH-2.5 — Mapper MapStruct, PaymentId

### Community 14 - "PH-6 — Qualidade: ArchUnit, JaCoCo, Spotless e SonarQube"
Cohesion: 0.12
Nodes (17): 10. Armadilhas comuns, 11. Próxima story, 1. Contexto, 2. Objetivo, 3. Fora de escopo, 4. Decisões de design, 5. Critérios de aceite, 6. Mapa: o caminho do `mvn verify` (+9 more)

### Community 15 - "Comunicação Entre Módulos"
Cohesion: 0.12
Nodes (16): 1. Comunicação Síncrona (PortIn → PortIn), 2. Comunicação Assíncrona (Domain Events), 3. Shared Kernel (O Mínimo Absoluto), Checklist Assíncrono, Checklist Síncrono, Como Referenciar, Comunicação Entre Módulos, Consumo (Módulo B - providers ou merchants) (+8 more)

### Community 17 - "Arquivos Mínimos Obrigatórios (Para Começar)"
Cohesion: 0.13
Nodes (14): 10. `<Modulo>ArchitectureTest.java` — Validação ArchUnit do Módulo, 1. `<Modulo>Config.java` — Wiring do Módulo, 2. `domain/model/<Agregado>.java` — Entidade Raiz, 3. `application/port/in/<Verbo><Substantivo>UseCase.java` — Porta de Entrada, 4. `application/port/in/<Verbo><Substantivo>Command.java` — Comando (record), 5. `application/port/in/<Verbo><Substantivo>Result.java` — Resultado (record), 6. `application/port/out/<Agregado>Repository.java` — Porta Saída Persistência, 7. `application/port/out/<Agregado>EventPublisher.java` — Porta Saída Eventos (+6 more)

### Community 18 - "Money"
Cohesion: 0.20
Nodes (11): 7. Subtasks, PH-1.11 — (Opcional) Teste de arquitetura com ArchUnit, PH-1.1 — Criar a estrutura de pacotes, PH-1.2 — Exceções de domínio, PH-1.4 — `Money`, PH-1.5 — `PaymentStatus` com regras de transição, PH-1.6 — `Payment` (a entidade), PH-1.7 — Política de revisão e evento (+3 more)

### Community 19 - "sonarqube"
Cohesion: 0.15
Nodes (13): sonarqube-db, SONAR_JDBC_PASSWORD, SONAR_JDBC_URL, SONAR_JDBC_USERNAME, sonarqube, container_name, condition, depends_on (+5 more)

### Community 20 - "PaymentStatus"
Cohesion: 0.21
Nodes (6): Payment, PaymentStatus, CONFIRMED, FAILED, RECEIVED, UNDER_REVIEW

### Community 22 - "PH-1 — Domínio de pagamentos e caso de uso `ReceivePayment` (sem Spring)"
Cohesion: 0.18
Nodes (11): 10. Armadilhas comuns, 11. Próxima story, 1. Contexto, 2. Objetivo, 3. Fora de escopo (próximas stories), 4. Decisões de design já tomadas, 5. Critérios de aceite, 6. Mapa: como tudo se conecta (+3 more)

### Community 23 - "domain/model/Payment.java"
Cohesion: 0.27
Nodes (3): IllegalPaymentTransitionException, InvalidPaymentException, DomainException

### Community 24 - "Arquitetura adotada"
Cohesion: 0.20
Nodes (10): Arquitetura adotada, Arquitetura Hexagonal Modular (Ports & Adapters), Camadas (por Módulo), Decisões de arquitetura, Dentro de Cada Módulo, Entre Módulos e Infra, Estrutura de Módulos (Visão Geral), Limitações conhecidas (+2 more)

### Community 27 - "Getting Started"
Cohesion: 0.29
Nodes (6): Docker Compose support, Getting Started, Guides, Maven Parent overrides, Reference Documentation, Testcontainers support

### Community 29 - "postgres"
Cohesion: 0.33
Nodes (5): environment, image, ports, services, postgres

### Community 30 - "PaymentStatus"
Cohesion: 0.33
Nodes (5): PaymentStatus, CONFIRMED, FAILED, RECEIVED, UNDER_REVIEW

### Community 31 - "Regras de Dependência (ArchUnit — Build Failure)"
Cohesion: 0.40
Nodes (5): Dentro do Módulo, Entre Módulos, Infra, Regras de Dependência (ArchUnit — Build Failure), Shared Kernel

### Community 32 - "ProviderType"
Cohesion: 0.40
Nodes (4): ProviderType, PROVIDER_A, PROVIDER_B, PROVIDER_C

### Community 33 - "ProviderType"
Cohesion: 0.40
Nodes (4): ProviderType, PROVIDER_A, PROVIDER_B, PROVIDER_C

### Community 34 - "spring"
Cohesion: 0.50
Nodes (3): name, spring, application

## Knowledge Gaps
- **19 isolated node(s):** `com.v1:paymenthub`, `RECEIVED`, `UNDER_REVIEW`, `CONFIRMED`, `FAILED` (+14 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 325 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **6 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `Money` connect `Money` to `PaymentRepository`, `ReceivePaymentUseCase`, `Payment`, `7. Subtasks`, `PH-2 — Persistência: Flyway, JPA e Testcontainers`, `PaymentId`, `PH-6 — Qualidade: ArchUnit, JaCoCo, Spotless e SonarQube`, `Comunicação Entre Módulos`, `PaymentStatus`, `PH-1 — Domínio de pagamentos e caso de uso `ReceivePayment` (sem Spring)`, `domain/model/Payment.java`, `Arquitetura adotada`, `Money.java`?**
  _High betweenness centrality (0.129) - this node is a cross-community bridge._
- **Are the 17 inferred relationships involving `Money` (e.g. with `Decisões de arquitetura` and `Princípios que sustentam o projeto`) actually correct?**
  _`Money` has 17 INFERRED edges - model-reasoned connections that need verification._
- **What connects `com.v1:paymenthub`, `RECEIVED`, `UNDER_REVIEW` to the rest of the system?**
  _19 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `PaymentRepository` be split into smaller, more focused modules?**
  _Cohesion score 0.05821917808219178 - nodes in this community are weakly interconnected._
- **Why does `Padrões de código e nomenclatura` connect `PaymentRepository` to `README.md`, `PaymentHubConfig`, `7. Subtasks`, `PaymentId`, `Regras de Dependência (ArchUnit — Build Failure)`?**
  _High betweenness centrality (0.066) - this node is a cross-community bridge._
- **Are the 7 inferred relationships involving `PaymentId` (e.g. with `Princípios que sustentam o projeto` and `Regras de Nomenclatura`) actually correct?**
  _`PaymentId` has 7 INFERRED edges - model-reasoned connections that need verification._
- **Should `ReceivePaymentUseCase` be split into smaller, more focused modules?**
  _Cohesion score 0.05639097744360902 - nodes in this community are weakly interconnected._