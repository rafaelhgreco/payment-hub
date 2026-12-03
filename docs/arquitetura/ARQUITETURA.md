# Arquitetura adotada

[← Voltar ao README](../../README.md)

Legenda de status: ✅ pronto, 🚧 em andamento, 🔜 ainda não existe no código.

## Arquitetura Hexagonal (Ports & Adapters)

O projeto é dividido em **dentro** e **fora**:

- **Dentro (o hexágono, ou core):** regras de negócio em Java puro, sem Spring, sem JPA e sem Camel. Fica em `domain` e `application`.
- **Fora (adaptadores):** tudo que fala com o mundo real, como HTTP, filas, arquivos e banco. Fica em `adapter`.
- **Portas:** interfaces que o core define para conversar com o fora.
  - **Portas de entrada** (`port.in`): o que o mundo pode pedir ao sistema.
  - **Portas de saída** (`port.out`): o que o sistema precisa do mundo.

A regra central é a **inversão de dependência**: o core define as interfaces e os adaptadores as implementam. Nada do core importa um adaptador ou um framework.

Em relação à Clean Architecture, a ideia é a mesma (domínio isolado, dependências para dentro). A diferença é de ênfase: a hexagonal destaca a simetria entre entrada e saída e dá nome às portas.

## Camadas

| Camada | Pacote | Responsabilidade | Pode depender de | Tecnologia permitida |
|---|---|---|---|---|
| Domínio | `domain` | Entidades, value objects, regras, política, eventos, exceções de negócio | nada | Java puro |
| Aplicação | `application` | Portas, comandos, resultados e serviços que orquestram o fluxo | `domain` | Java puro |
| Adaptadores de entrada | `adapter.in` | Traduzir HTTP, arquivos e mensagens em `Command` e chamar a porta de entrada | `application`, `domain` | Spring MVC, Camel, MapStruct, Bean Validation |
| Adaptadores de saída | `adapter.out` | Implementar as portas de saída | `application`, `domain` | JPA, Camel, cliente HTTP, MapStruct, Lombok |
| Configuração | `config` | Montar os beans (ligar o core aos adaptadores) | tudo | Spring |

## Princípios que sustentam o projeto

1. **O core não conhece framework.** Nenhum `import` de `org.springframework`, `jakarta` ou `org.apache.camel` em `domain` e `application`.
2. **O Camel vive só nos adaptadores.** O `Exchange` nunca entra no core. A fronteira é o mapper, que entrega um `Command` limpo.
3. **Um mapper por provedor** (anti-corruption layer). Adicionar o Provedor D não toca o core.
4. **Modelo de domínio separado da entidade JPA.** `Payment` não tem `@Entity`. A `PaymentEntity` fica no adaptador e um mapper converte.
5. **Regra de negócio não mora em rota nem em controller.** A rota decide só transporte (retry, roteamento, formato).
6. **Idempotência em duas camadas.** O caso de uso consulta antes de criar e o banco garante com `UNIQUE (provider, external_id)`.
7. **Tempo é injetado** (`java.time.Clock`), o que deixa os testes determinísticos.

## Decisões de arquitetura

| Decisão | Motivo |
|---|---|
| Monolito modular em vez de microsserviços | Mais simples de aprender e de depurar. As portas permitem extrair serviços depois |
| Pacotes em vez de módulos Maven | Suficiente para estudo. A regra de dependência será garantida por teste (ArchUnit) |
| `Money` como `BigDecimal` + `Currency` | `double` erra centavos. O `record` é imutável e normaliza a escala pela moeda |
| Serviço do core sem `@Service` | Mantém o core sem Spring. A ligação é feita em `config` |
| Getters escritos à mão no domínio | Deixa o Java visível e evita acoplar o domínio ao Lombok |
| RabbitMQ em vez de Kafka | Mais leve para começar. A troca só afeta o adaptador de saída e as rotas |
| Flyway em vez de Liquibase | Migrations em SQL puro, mais simples |

## Limitações conhecidas

| Limitação | Como será tratada |
|---|---|
| Dois eventos iguais simultâneos podem passar pela consulta antes do `save` | `UNIQUE (provider, external_id)` no banco (PH-2), tratando a violação como duplicado |
| Salvar no banco e publicar no broker não é atômico | Outbox pattern (PH-9) |

## Estrutura de pacotes

```
com.v1.paymenthub
├── <classe @SpringBootApplication>
├── config/                         🔜  @Configuration que monta os beans do core
├── domain/                         🚧  PH-1
│   ├── model/                          Money, PaymentId, PaymentStatus, Payment
│   ├── policy/                         PaymentReviewPolicy
│   ├── event/                          PaymentProcessedEvent
│   └── exception/                      DomainException e filhas
├── application/                    🚧  PH-1
│   ├── port/in/                        ReceivePaymentUseCase, ReceivePaymentCommand, ReceivePaymentResult
│   ├── port/out/                       PaymentRepository, PaymentEventPublisher
│   └── service/                        ReceivePaymentService
└── adapter/
    ├── in/web/                     🔜  PH-3  controller de webhook, DTOs, tratamento de erros
    ├── in/camel/                   🔜  PH-4/5  rotas por provedor e mappers
    ├── out/persistence/            🔜  PH-2  entidade JPA, Spring Data, mapper, adapter
    ├── out/messaging/              🔜  PH-4  publisher de eventos via Camel
    └── out/http/                   🔜  cliente de notificação do lojista
```
