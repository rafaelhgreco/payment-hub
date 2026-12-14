# Arquitetura adotada

[← Voltar ao README](../../README.md)

Legenda de status: ✅ pronto, 🚧 em andamento, 🔜 ainda não existe no código.

## Arquitetura Hexagonal Modular (Ports & Adapters)

O projeto é organizado como **monolito modular** com isolamento estrito por módulo (bounded context). Cada módulo é um hexágono independente.

> **Regra única**: Todo código de negócio vive em `src/modules/<modulo>/` seguindo o padrão hexagonal interno. Infraestrutura cross-cutting (health, metrics, security, config global) fica **fora** de `modules/` em `infra/`.

**Referência completa**: [MODULAR_STRUCTURE.md](MODULAR_STRUCTURE.md) — estrutura de pastas, nomenclatura, regras de dependência, validação ArchUnit.
**Comunicação entre módulos**: [MODULE_COMMUNICATION.md](MODULE_COMMUNICATION.md) — ACL obrigatório, domain events, shared kernel mínimo.

---

## Camadas (por Módulo)

| Camada | Package (dentro do módulo) | Responsabilidade | Pode depender de | Tecnologia permitida |
|---|---|---|---|---|
| Domínio | `domain` | Entidades, value objects, regras, política, eventos, exceções de negócio | nada | Java puro |
| Aplicação | `application` | Portas, comandos, resultados e serviços que orquestram o fluxo | `domain` | Java puro |
| Adaptadores de entrada | `adapter.in` | Traduzir HTTP, arquivos e mensagens em `Command` e chamar a porta de entrada | `application`, `domain` | Spring MVC, Camel, MapStruct, Bean Validation |
| Adaptadores de saída | `adapter.out` | Implementar as portas de saída | `application`, `domain` | JPA, Camel, cliente HTTP, MapStruct, Lombok |
| Config do módulo | `<Modulo>Config` | Montar os beans do módulo (wiring interno) | tudo do módulo | Spring |

**Infraestrutura global** (`infra/`): Health, Metrics, Security, Config global — **não são módulos**, não têm domain/application.

---

## Princípios que sustentam o projeto

1. **O core não conhece framework.** Nenhum `import` de `org.springframework`, `jakarta` ou `org.apache.camel` em `domain` e `application` de **qualquer módulo**.
2. **O Camel vive só nos adaptadores.** O `Exchange` nunca entra no core. A fronteira é o mapper, que entrega um `Command` limpo.
3. **Um mapper por provedor** (anti-corruption layer). Adicionar o Provedor D não toca o core.
4. **Modelo de domínio separado da entidade JPA.** `Payment` não tem `@Entity`. A `PaymentEntity` fica no adaptador e um mapper converte.
5. **Regra de negócio não mora em rota nem em controller.** A rota decide só transporte (retry, roteamento, formato).
6. **Idempotência em duas camadas.** O caso de uso consulta antes de criar e o banco garante com `UNIQUE (provider, external_id)`.
7. **Tempo é injetado** (`java.time.Clock`), o que deixa os testes determinísticos.
8. **Módulos não se importam entre si.** `modules.A.*` nunca importa `modules.B.*` — comunicação só via Ports + ACL + Domain Events.
9. **Anti-Corruption Layer obrigatório** em toda fronteira de módulo. Cada módulo é dono do seu modelo.
10. **Shared Kernel mínimo**: apenas `Money`, `PaymentId`, enums técnicos em `com.v1.paymenthub.sharedkernel`.

---

## Decisões de arquitetura

| Decisão | Motivo |
|---|---|
| Monolito modular em vez de microsserviços | Mais simples de aprender e depurar. Portas permitem extrair serviços depois |
| **Módulos (packages) em vez de módulos Maven** | Suficiente para estudo. Regra de dependência garantida por teste (ArchUnit) |
| `Money` como `BigDecimal` + `Currency` | `double` erra centavos. O `record` é imutável e normaliza a escala pela moeda |
| Serviço do core sem `@Service` | Mantém o core sem Spring. A ligação é feita no `<Modulo>Config` |
| Getters escritos à mão no domínio | Deixa o Java visível e evita acoplar o domínio ao Lombok |
| RabbitMQ em vez de Kafka | Mais leve para começar. A troca só afeta o adaptador de saída e as rotas |
| Flyway em vez de Liquibase | Migrations em SQL puro, mais simples |
| **Health/Metrics/Security em `infra/`** | Cross-cutting concerns não pertencem a nenhum bounded context |
| **ACL obrigatório entre módulos** | Isolamento de modelos, evolução independente, testabilidade |

---

## Limitações conhecidas

| Limitação | Como será tratada |
|---|---|
| Dois eventos iguais simultâneos podem passar pela consulta antes do `save` | `UNIQUE (provider, external_id)` no banco (PH-2), tratando a violação como duplicado |
| Salvar no banco e publicar no broker não é atômico | Outbox pattern (PH-9) |
| **Código legado em `com.v1.paymenthub.*` (flat)** | Migração para `modules/payments/` via PH-10-modular-migration |

---

## Estrutura de Módulos (Visão Geral)

```
src/main/java/com.v1.paymenthub/
├── modules/
│   ├── payments/                    # ← Módulo de pagamentos (core business)
│   │   ├── adapter/in/web/          # Webhook controllers
│   │   ├── adapter/in/camel/        # Rotas SFTP, fila
│   │   ├── adapter/out/persistence/ # JPA, Spring Data, mappers
│   │   ├── adapter/out/messaging/   # Camel publishers
│   │   ├── adapter/out/http/        # MerchantNotifierAdapter (ACL → merchants)
│   │   ├── application/port/in/     # ReceivePaymentUseCase, Command, Result
│   │   ├── application/port/out/    # PaymentRepository, PaymentEventPublisher, MerchantNotifier
│   │   ├── application/service/     # ReceivePaymentService
│   │   ├── domain/model/            # Payment, Money, PaymentId, PaymentStatus
│   │   ├── domain/policy/           # PaymentReviewPolicy
│   │   ├── domain/event/            # PaymentProcessedEvent
│   │   └── domain/exception/        # DomainException + filhas
│   │
│   ├── merchants/                   # ← Módulo de lojistas (futuro)
│   │   └── ...
│   │
│   └── providers/                   # ← Módulo de provedores (futuro)
│       └── ...
│
├── infra/                           # ← Infraestrutura cross-cutting
│   ├── health/                      # HealthController, indicators
│   ├── metrics/                     # Micrometer, Prometheus
│   ├── security/                    # Spring Security config
│   └── config/                      # PaymentHubConfig (importa <Modulo>Config)
│
├── sharedkernel/                    # ← Shared Kernel (MÍNIMO)
│   ├── model/Money.java
│   ├── model/PaymentId.java
│   ├── enum/Currency.java
│   ├── enum/ProviderType.java
│   ├── enum/PaymentStatus.java
│   └── exception/DomainException.java
│
└── PaymenthubApplication.java
```

> **Nota**: O código atual em `com.v1.paymenthub.*` (flat, PH-1) será migrado para `modules/payments/` pela demanda `PH-10-modular-migration`. Até lá, convive como **módulo legado** sob as mesmas regras de dependência.

---

## Regras de Dependência (Validadas por ArchUnit)

### Dentro de Cada Módulo

```mermaid
flowchart BT
    DOM["domain<br/>Java puro"]
    APP["application<br/>portas e serviços"]
    AIN["adapter.in<br/>web, camel"]
    AOUT["adapter.out<br/>persistence, messaging, http"]
    CFG["<Modulo>Config<br/>wiring do módulo"]

    APP --> DOM
    AIN --> APP
    AOUT --> APP
    CFG -.-> AIN
    CFG -.-> AOUT
    CFG -.-> APP
```

### Entre Módulos e Infra

| Origem → Destino | `modules.<A>.domain` | `modules.<A>.application` | `modules.<A>.adapter` | `modules.<B>.*` | `infra.*` | `sharedkernel.*` | Frameworks |
|---|:---:|:---:|:---:|:---:|:---:|:---:|:---:|
| `modules.<A>.domain` | ✓ | não | não | **não** | não | ✓ (read-only) | não |
| `modules.<A>.application` | ✓ | ✓ | não | **não** | não | ✓ (read-only) | não |
| `modules.<A>.adapter.in` | ✓ | ✓ | ✓ | **não** | não | ✓ | ✓ |
| `modules.<A>.adapter.out` | ✓ | ✓ | ✓ | **não** | não | ✓ | ✓ |
| `modules.<A>.<Modulo>Config` | ✓ | ✓ | ✓ | **não** | não | ✓ | ✓ |
| `infra.*` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |

**Proibido (Build Failure):**
- `modules.A.*` importando `modules.B.*` (qualquer camada)
- `domain`/`application` importando frameworks (Spring, Camel, JPA, MapStruct, Lombok)
- `adapter.in` importando `adapter.out` do mesmo ou outro módulo
- `sharedkernel` importando qualquer `modules.*` ou `infra.*`