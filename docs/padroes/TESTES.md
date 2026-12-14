# Padrões de testes

[← Voltar ao README](../../README.md)

| Tema | Padrão |
|---|---|
| Nome da classe | `<Classe>Test` (unitário) e `<Classe>IT` (integração) |
| Nome do método | `should<ResultadoEsperado>[When<Condição>]`, ex: `shouldSendToReviewAboveTheThreshold` |
| Estrutura | Arrange, Act, Assert |
| Portas nos testes do core | **Fakes em memória** (`InMemoryPaymentRepository`, `RecordingPaymentEventPublisher`) em vez de mocks |
| Core | Teste unitário puro, sem Spring e sem container |
| Adaptadores | Testcontainers com PostgreSQL e RabbitMQ reais. Sem H2 |
| Cobertura mínima de cenários | Caminho feliz, fronteiras (valor igual ao limite), duplicidade e entrada inválida |
| Arquitetura | Teste ArchUnit para a regra de dependência (por módulo) |

---

## Estrutura de Testes por Módulo (NOVO — Obrigatório PH-10+)

```
src/test/java/com/v1/paymenthub/modules/<modulo>/
├── domain/
│   ├── model/
│   │   └── <Agregado>Test.java              # Entidades, VOs, enums
│   └── policy/
│       └── <Policy>Test.java                # Políticas de negócio
├── application/
│   └── service/
│       └── <Service>Test.java               # Serviços com fakes
├── adapter/
│   ├── in/
│   │   ├── web/
│   │   │   └── <Controller>Test.java        # @WebMvcTest ou standalone
│   │   └── camel/
│   │       └── <Route>IT.java               # Testcontainers RabbitMQ/SFTP
│   └── out/
│       ├── persistence/
│       │   └── <Adapter>IT.java             # Testcontainers PostgreSQL
│       └── messaging/
│           └── <Adapter>IT.java             # Testcontainers RabbitMQ
└── architecture/
    └── <Modulo>ArchitectureTest.java        # ArchUnit regras do módulo
```

---

## Tipos de Teste por Camada (Modular)

### 1. Domain Tests (Unit — Pure Java)

```java
// modules/payments/domain/model/PaymentTest.java
class PaymentTest {
    
    @Test
    void shouldCreatePaymentWithPositiveAmount() {
        // Arrange
        Money money = Money.of(BigDecimal.TEN, "BRL");
        Instant now = Instant.now();
        
        // Act
        Payment payment = Payment.receive("provider-a", "ext-123", money, now);
        
        // Assert
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.RECEIVED);
        assertThat(payment.getMoney()).isEqualTo(money);
    }
    
    @Test
    void shouldRejectNegativeAmount() {
        Money money = Money.of(BigDecimal.valueOf(-1), "BRL");
        assertThatThrownBy(() -> Payment.receive("p", "e", money, Instant.now()))
            .isInstanceOf(InvalidPaymentException.class);
    }
}
```

- **Zero Spring**, **zero container**, **zero mocks**
- Fakes só se testar policy que precisa de repo (raro)
- Cobertura: invariantes, transições de estado, fábrica `restore`

### 2. Application Service Tests (Unit — Fakes)

```java
// modules/payments/application/service/ReceivePaymentServiceTest.java
class ReceivePaymentServiceTest {
    
    private InMemoryPaymentRepository repository;
    private RecordingPaymentEventPublisher publisher;
    private PaymentReviewPolicy policy;
    private ReceivePaymentService service;
    
    @BeforeEach
    void setUp() {
        repository = new InMemoryPaymentRepository();
        publisher = new RecordingPaymentEventPublisher();
        policy = new PaymentReviewPolicy(Money.of(BigDecimal.valueOf(10000), "BRL"));
        service = new ReceivePaymentService(repository, publisher, policy, Clock.systemUTC());
    }
    
    @Test
    void shouldReceiveNewPaymentAndPublishEvent() {
        var command = new ReceivePaymentCommand("provider-a", "ext-1", BigDecimal.TEN, "BRL");
        
        var result = service.execute(command);
        
        assertThat(result.duplicate()).isFalse();
        assertThat(result.status()).isEqualTo(PaymentStatus.CONFIRMED);
        assertThat(repository.findAll()).hasSize(1);
        assertThat(publisher.publishedEvents()).hasSize(1);
    }
    
    @Test
    void shouldReturnDuplicateWhenSameProviderAndExternalId() {
        var command = new ReceivePaymentCommand("provider-a", "ext-1", BigDecimal.TEN, "BRL");
        service.execute(command);
        
        var result = service.execute(command);
        
        assertThat(result.duplicate()).isTrue();
    }
}
```

- **Fakes em memória** para `PortOut` (Repository, EventPublisher, Notifier)
- **Zero Spring**, **zero container**
- Clock injetado para determinismo
- Cobertura: caminho feliz, idempotência, políticas, exceções de domínio

### 3. Adapter In Tests

#### Web (Controller) — `@WebMvcTest` ou Standalone

```java
// modules/payments/adapter/in/web/PaymentWebhookControllerTest.java
@WebMvcTest(PaymentWebhookController.class)
class PaymentWebhookControllerTest {
    
    @Autowired MockMvc mvc;
    @MockBean ReceivePaymentUseCase useCase;
    
    @Test
    void shouldReturn200AndDelegateToUseCase() throws Exception {
        when(useCase.execute(any())).thenReturn(new ReceivePaymentResult("pay-1", CONFIRMED, false));
        
        mvc.perform(post("/webhooks/payments/provider-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"externalId\":\"ext-1\",\"amount\":10.00,\"currency\":\"BRL\"}"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.paymentId").value("pay-1"));
    }
}
```

- **Não sobe Spring context completo** — `@WebMvcTest` ou `MockMvc` standalone
- UseCase **mockado** (não fake) — testamos só a tradução HTTP → Command
- Validação Bean Validation no DTO testada aqui

#### Camel (Rota Entrada) — Testcontainers RabbitMQ/SFTP

```java
// modules/payments/adapter/in/camel/ProviderAInboundRouteIT.java
@SpringBootTest
@Testcontainers
class ProviderAInboundRouteIT {
    
    @Container static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:4-management");
    @Autowired ProducerTemplate producer;
    @Autowired ReceivePaymentUseCase useCase; // Real use case com fakes ou Testcontainers PG
    
    @Test
    void shouldConsumeMessageAndCallUseCase() {
        String json = "{\"provider\":\"provider-a\",\"externalId\":\"ext-1\",\"amount\":10.00,\"currency\":\"BRL\"}";
        producer.sendBody("spring-rabbitmq:payment.in.provider-a", json);
        
        await().untilAsserted(() -> {
            // Verificar que useCase foi chamado (via fake repo ou spy)
        });
    }
}
```

- **Testcontainers** para RabbitMQ real
- UseCase real (com fakes) ou spy para verificar chamada
- Testa: unmarshal, mapping, error handling, DLQ

### 4. Adapter Out Tests (Integration — Testcontainers)

#### Persistence (JPA)

```java
// modules/payments/adapter/out/persistence/JpaPaymentRepositoryAdapterIT.java
@SpringBootTest
@Testcontainers
class JpaPaymentRepositoryAdapterIT {
    
    @Container static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:17");
    @Autowired JpaPaymentRepositoryAdapter adapter;
    @Autowired SpringDataPaymentRepository springRepo; // Para limpeza
    
    @Test
    void shouldSaveAndFindPayment() {
        Payment payment = Payment.receive("provider-a", "ext-1", Money.of(BigDecimal.TEN, "BRL"), Instant.now());
        
        adapter.save(payment);
        Optional<Payment> found = adapter.findByProviderAndExternalId("provider-a", "ext-1");
        
        assertThat(found).isPresent();
        assertThat(found.get().getMoney()).isEqualTo(payment.getMoney());
    }
}
```

- **Testcontainers PostgreSQL** real (sem H2)
- Flyway roda migrations automaticamente
- Testa: mapper Entity↔Domain, queries custom, constraints únicos

#### Messaging (Camel Publisher)

```java
// modules/payments/adapter/out/messaging/CamelPaymentEventPublisherAdapterIT.java
@SpringBootTest
@Testcontainers
class CamelPaymentEventPublisherAdapterIT {
    
    @Container static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:4-management");
    @Autowired CamelPaymentEventPublisherAdapter adapter;
    @Autowired ConsumerTemplate consumer;
    
    @Test
    void shouldPublishEventToRabbitMQ() {
        PaymentProcessedEvent event = PaymentProcessedEvent.from(payment);
        
        adapter.publish(event);
        
        String received = consumer.receiveBody("spring-rabbitmq:payment.events", String.class);
        assertThat(received).contains("payment.processed");
    }
}
```

- **Testcontainers RabbitMQ** real
- Testa: marshal JSON, exchange/routing key, retry/DLQ config

#### HTTP (ACL Adapter)

```java
// modules/payments/adapter/out/http/MerchantNotifierAdapterIT.java
@SpringBootTest
@Testcontainers
class MerchantNotifierAdapterIT {
    
    @Container static MockWebServer server = new MockWebServer(); // OkHttp MockWebServer
    @Autowired MerchantNotifierAdapter adapter;
    
    @Test
    void shouldTranslateAndCallMerchantAPI() {
        server.enqueue(new MockResponse().setResponseCode(200));
        var command = NotifyMerchantCommand.from(payment); // ACL mapper
        
        adapter.notify(command);
        
        assertThat(server.getRequestCount()).isEqualTo(1);
        // Verificar JSON enviado = ACL mapping correto
    }
}
```

- **MockWebServer** (OkHttp) ou WireMock para API externa
- Testa: ACL mapping correto, timeout, retry, circuit breaker

---

## Testes de Contrato Entre Módulos (NOVO)

### Consumer-Driven Contract (Pact ou Spring Cloud Contract)

**Módulo Consumidor (payments) define o contrato:**

```yaml
# modules/payments/src/test/resources/contracts/notify-merchant.yml
consumer: payments
provider: merchants
interactions:
  - description: "Notify merchant of payment processed"
    request:
      method: POST
      path: /api/merchants/notify
      headers:
        Content-Type: application/json
      body:
        paymentId: "pay-123"
        provider: "provider-a"
        amount: 10.00
        currency: "BRL"
        status: "CONFIRMED"
    response:
      status: 200
```

**Módulo Provedor (merchants) valida o contrato:**

```java
// modules/merchants/adapter/in/web/MerchantContractTest.java
@SpringBootTest
@AutoConfigureMockMvc
@PactTestFor(providerName = "merchants", port = "8080")
class MerchantContractTest {
    // Spring Cloud Contract valida automaticamente
}
```

### Checklist Contratos

- [ ] Contrato versionado em `modules/<consumer>/src/test/resources/contracts/`
- [ ] CI roda `mvn test` do consumer (gera pact) + `mvn verify` do provider (valida)
- [ ] Quebra de contrato = **build failure** nos dois módulos

---

## Testes de Arquitetura ArchUnit (Por Módulo + Global)

### Por Módulo (`<Modulo>ArchitectureTest.java`)

```java
// modules/payments/architecture/PaymentsArchitectureTest.java
@AnalyzeClasses(packages = "com.v1.paymenthub.modules.payments")
class PaymentsArchitectureTest {
    
    @ArchTest
    static final ArchRule domainPure =
        noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "..application..", "..adapter..",
                "org.springframework..", "jakarta..", "org.apache.camel..",
                "org.mapstruct..", "lombok..");
    
    @ArchTest
    static final ArchRule applicationNoAdapters =
        noClasses().that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAPackage("..adapter..");
    
    @ArchTest
    static final ArchRule adaptersNotCrossDepend =
        noClasses().that().resideInAPackage("..adapter.in..")
            .should().dependOnClassesThat().resideInAPackage("..adapter.out..");
}
```

### Global (`HexagonalArchitectureTest.java` — Atualizado)

```java
// architecture/HexagonalArchitectureTest.java
@AnalyzeClasses(packages = "com.v1.paymenthub")
class HexagonalArchitectureTest {
    
    @ArchTest
    static final ArchRule noModuleToModuleDependency =
        noClasses().that().resideInAPackage("..modules..")
            .should().dependOnClassesThat()
            .resideInAPackage("..modules..")
            .andShould().notBeInSameModule(); // Predicate custom: mesmo módulo
    
    @ArchTest
    static final ArchRule sharedKernelIsolated =
        noClasses().that().resideInAPackage("..sharedkernel..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("..modules..", "..infra..");
    
    @ArchTest
    static final ArchRule infraOnlyConfigAccessesModules =
        noClasses().that().resideInAPackage("..infra..")
            .should().dependOnClassesThat()
            .resideInAPackage("..modules..domain..")
            .andShould().resideInAPackage("..infra.config.."); // só PaymentHubConfig
}
```

---

## Cobertura Mínima por Tipo

| Tipo | Cobertura Mínima | Ferramenta |
|---|---|---|
| Domain (entidades, VOs, policies) | 100% linhas, 100% branches | JaCoCo |
| Application Services | 100% linhas, 100% branches | JaCoCo |
| Adapter In (Web) | Caminho feliz + validação + erros 4xx/5xx | JaCoCo |
| Adapter In (Camel) | Consumo feliz + erro + DLQ | JaCoCo (IT) |
| Adapter Out (Persistence) | Save, find, exists, constraints | JaCoCo (IT) |
| Adapter Out (Messaging) | Publish, marshal, routing | JaCoCo (IT) |
| Adapter Out (HTTP/ACL) | Mapping, timeout, retry, CB | JaCoCo (IT) |
| Contract Tests | 100% interações definidas | Pact/Spring Cloud Contract |
| ArchUnit | 0 violations | ArchUnit (build failure) |

---

## Execução

```bash
# Todos os testes (unit + integration + archunit)
mvn verify

# Apenas unitários (rápido, sem containers)
mvn test

# Apenas integração (Testcontainers)
mvn failsafe:integration-test

# Apenas arquitetura
mvn test -Dtest=*ArchitectureTest

# Com relatório JaCoCo
mvn verify jacoco:report
```

> **Regra**: `mvn verify` **deve passar** com 0 violações ArchUnit e cobertura mínima atingida. CI falha caso contrário.