# Histórias PH-2 a PH-9 — Hub de integração de pagamentos

[← Voltar ao README](../../README.md)

Continuação da [PH-1](PH-1-dominio-pagamentos.md). Cada story segue o mesmo formato: contexto, objetivo, escopo, decisões, critérios de aceite (Gherkin), mapa, subtasks com código e "o que está acontecendo", Definition of Done, glossário, armadilhas e próxima story.

> **Como usar**: faça uma story por vez, em uma branch própria (`feat/ph-2-persistence`, `feat/ph-3-http-entry`, ...), com commits no padrão Conventional Commits. **Digite o código**, rode `mvn verify` ao fim de cada subtask que tiver teste.

## Índice

| Story | Tema | Pré-requisito | Estimativa |
|---|---|---|---|
| [PH-2](PH-2-persistencia.md) | Persistência: Flyway, JPA, MapStruct, Testcontainers | PH-1 | 5 a 7 h |
| [PH-3](PH-3-entrada-http.md) | Entrada HTTP do Provedor A, erros em `ProblemDetail`, OpenAPI | PH-2 | 5 a 7 h |
| [PH-4](PH-4-camel-publisher.md) | Camel: publisher no RabbitMQ, topologia, retry e DLQ | PH-3 | 6 a 8 h |
| [PH-5](PH-5-provedores-b-c.md) | Provedor B (SFTP + CSV) e Provedor C (fila) | PH-4 | 8 a 10 h |
| [PH-6](PH-6-qualidade.md) | Qualidade: ArchUnit, JaCoCo, Spotless, SonarQube | PH-5 | 4 a 6 h |
| [PH-7](PH-7-ci-docker.md) | CI com GitHub Actions e Dockerfile multi-stage | PH-6 | 4 a 6 h |
| [PH-8](PH-8-seguranca-observabilidade.md) | Segurança (HMAC + Spring Security) e observabilidade | PH-7 | 6 a 8 h |
| [PH-9](PH-9-outbox.md) | Outbox pattern | PH-8 | 6 a 8 h |

Apoio: [ajustes sugeridos na documentação](APENDICE-AJUSTES.md).

```mermaid
flowchart LR
    PH1["PH-1<br/>domínio"] --> PH2["PH-2<br/>persistência"]
    PH2 --> PH3["PH-3<br/>HTTP"]
    PH3 --> PH4["PH-4<br/>Camel + RabbitMQ"]
    PH4 --> PH5["PH-5<br/>Provedores B e C"]
    PH5 --> PH6["PH-6<br/>qualidade"]
    PH6 --> PH7["PH-7<br/>CI + Docker"]
    PH7 --> PH8["PH-8<br/>segurança + métricas"]
    PH8 --> PH9["PH-9<br/>outbox"]

    classDef done fill:#e6f4ea,stroke:#2f855a,color:#111;
    classDef next fill:#fff7e0,stroke:#b7791f,color:#111,stroke-dasharray:5 4;
    class PH1 done;
    class PH2,PH3,PH4,PH5,PH6,PH7,PH8,PH9 next;
```

## Antes de começar: o que foi verificado e o que não foi

O código destas stories foi escrito para a sua stack (`pom.xml` com Spring Boot 4.1.1, Camel 4.22.0, Testcontainers 2.x). Na hora de escrever, **não foi possível compilar tudo**: o ambiente de geração não alcança o Maven Central. Então:

| Item | Situação |
|---|---|
| Nomes de starters e artefatos (Camel Jackson 3, Micrometer do Camel, Testcontainers 2) | Confirmados na documentação oficial |
| Pacotes de teste do Boot 4 (`@WebMvcTest`, `@AutoConfigureMockMvc`) | Confirmados em guias de migração |
| Pacotes de `@DataJpaTest` e `@AutoConfigureTestDatabase` no Boot 4 | **A confirmar.** Se o import não resolver, use o autocomplete do IntelliJ (veja a armadilha na PH-2) |
| Opções de URI do `spring-rabbitmq:` (`routingKey`, `queues`, `autoDeclare`) | `autoDeclare` confirmada na doc; `routingKey` e `queues` são as opções documentadas do componente, mas a página não pôde ser lida até o fim. Os testes de integração da PH-4 e PH-5 provam o comportamento |
| Nome do starter AMQP e de segurança do Boot 4 | **A confirmar** no [start.spring.io](https://start.spring.io) (marque as dependências e compare) |
| Versões de ArchUnit (1.4.2), JaCoCo (0.8.15), Spotless (3.2.0), SonarScanner Maven (5.8.0.7211) | A existência de cada versão foi confirmada em fontes oficiais. Algumas já têm versões mais novas: confirme antes de fixar |
| Versões das GitHub Actions (`checkout@v4`, `setup-java@v4` etc.) | **A confirmar** no Marketplace. Funcionam, mas há majors mais novas |
| Tracing (PH-8.9, opcional), propriedades de exportação OTLP | **A confirmar** na documentação do Boot 4.1. A subtask é marcada como opcional |
| Camada de segurança (PH-8): `SecurityFilterChain`, filtro HMAC, testes com `httpBasic` | Escrita para Spring Security 7 (Boot 4), **não executada**. A lógica de assinatura foi executada em Java puro |
| Outbox (PH-9): `FOR UPDATE SKIP LOCKED`, `@Scheduled`, `TransactionTemplate`, `@MockitoSpyBean` | SQL validado na sintaxe do PostgreSQL. O restante **não foi executado**: os testes `*IT` da PH-9 são a prova no seu ambiente |
| Classes de Java puro (`PaymentProcessedPayload`, `HmacSignatureVerifier`, mapeadores dos Provedores B e C, alterações no serviço da PH-2 e o tratamento da corrida) | Compiladas com `javac` junto com o código da PH-1 e **executadas** em um teste de fumaça, com os mesmos casos dos testes unitários das stories |
| YAML, SQL e os 17 diagramas Mermaid | Validados (parser de YAML, parser do PostgreSQL e renderização) |

Quando algo falhar ao compilar, **a mensagem de erro é a fonte da verdade**. Anote o que mudou, porque este é exatamente o tipo de ajuste que se faz no dia a dia com versões novas.

## Convenções que valem para todas as stories

- Pacote raiz: `com.v1.paymenthub`.
- Dependências apontam para dentro: `adapter` → `application` → `domain`. Nunca o contrário.
- `domain` e `application` **não importam** Spring, Jakarta nem Camel.
- Exchange do Camel nunca entra no core. A rota traduz para `ReceivePaymentCommand` e chama a porta de entrada.
- Nomes seguem os [padrões de código](../padroes/CODIGO.md) (`*Entity`, `*Adapter`, `*CommandMapper`, `*Route`, `*Payload`, `*IT`...).
- Dinheiro em JSON trafega como **string** nos eventos que o hub publica, e como número no webhook do Provedor A (que é o formato dele).
