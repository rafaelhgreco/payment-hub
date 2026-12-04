# PH-3 — Entrada HTTP do Provedor A

[← Índice das stories](README.md) · [Anterior: PH-2](PH-2-persistencia.md) · [Próxima: PH-4](PH-4-camel-publisher.md)

| Campo | Valor |
|---|---|
| Tipo | Story |
| Épico | PH — Hub de integração de pagamentos |
| Prioridade | Alta |
| Estimativa | 5 a 7 horas |
| Pré-requisito | PH-2 concluída |
| Labels | `web` `rest` `validation` `openapi` `hexagonal` |

## 1. Contexto

O Provedor A avisa pagamentos por **webhook HTTP**. Esta story cria o primeiro **adaptador de entrada** e, junto, o ponto em que o core finalmente encontra o Spring: uma classe de configuração que monta o `ReceivePaymentService` com as peças reais.

O Camel **não participa** da entrada do Provedor A: HTTP simples é terreno do Spring MVC. O Camel entra na saída (PH-4) e nas entradas por arquivo e fila (PH-5).

## 2. Objetivo

1. `POST /api/v1/webhooks/provider-a` recebe `{ "eventId", "amount", "currency" }`.
2. Retorna **201** para pagamento novo e **200** para duplicado, com `{ paymentId, status, duplicate }`.
3. Erros viram `ProblemDetail` (RFC 9457) conforme a [tabela de erros da API](../integracoes/API_REST.md): 400, 422, 409, 500.
4. A API aparece documentada em `/swagger-ui.html` (OpenAPI).
5. Um teste de ponta a ponta prova a idempotência, inclusive com requisições simultâneas.

## 3. Fora de escopo

- Autenticação do webhook (PH-8).
- Publicação real de eventos (PH-4). Aqui entra um publisher que só faz `log`.
- Rotas Camel de entrada (PH-5).

## 4. Decisões de design

| Decisão | Motivo |
|---|---|
| `UseCaseConfig` em `config` | É o **único** lugar onde o core encontra o Spring. O serviço continua sem anotação |
| Limite de revisão vem de `paymenthub.review.*` | Regra de negócio parametrizada, sem recompilar |
| DTO próprio (`PaymentWebhookRequest`) com Bean Validation | O formato do provedor não vaza para o core; valida-se a forma na borda, o negócio no domínio |
| Um mapper por provedor (`ProviderAPaymentCommandMapper`) | Anti-corruption layer: se o Provedor A mudar o formato, só ele muda |
| Provider fixo `provider-a` no mapper | O endpoint já identifica o provedor, o payload não precisa dizer |
| `GlobalExceptionHandler extends ResponseEntityExceptionHandler` | Erros do Spring MVC (JSON inválido, validação) já saem como `ProblemDetail`; só acrescentamos os de domínio |
| 422 via `HttpStatusCode.valueOf(422)` | Evita constantes de `HttpStatus` renomeadas entre versões do Spring |
| `LoggingPaymentEventPublisher` provisório | O serviço exige um `PaymentEventPublisher`; a PH-4 o substitui pelo Camel |

## 5. Critérios de aceite

```gherkin
Cenário: Pagamento novo
  Quando o Provedor A envia { eventId: "evt-1", amount: 150.00, currency: "BRL" }
  Então a resposta é 201 com status CONFIRMED e duplicate false

Cenário: Evento repetido
  Dado que evt-1 já foi processado
  Quando o mesmo corpo chega de novo
  Então a resposta é 200 com o mesmo paymentId e duplicate true

Cenário: Duas requisições simultâneas com o mesmo eventId
  Quando duas threads enviam o mesmo evento ao mesmo tempo
  Então exatamente uma resposta é 201, a outra é 200, e há 1 linha no banco

Cenário: Valor acima do limite
  Quando amount é 10000.01 BRL
  Então o status no corpo é UNDER_REVIEW

Cenário: Corpo inválido
  Quando eventId é vazio, amount ausente ou JSON malformado
  Então a resposta é 400 em formato ProblemDetail

Cenário: Regra de negócio violada
  Quando amount é 0, ou currency é "XXX1", ou há casas decimais demais
  Então a resposta é 422 em formato ProblemDetail

Cenário: OpenAPI
  Então /v3/api-docs lista POST /api/v1/webhooks/provider-a
```

## 6. Mapa: como tudo se conecta

```mermaid
flowchart LR
    PA["Provedor A<br/>(webhook HTTP)"] -->|POST JSON| CTRL["ProviderAWebhookController"]
    CTRL --> MAP["ProviderAPaymentCommandMapper"]
    MAP -->|ReceivePaymentCommand| UC[["ReceivePaymentUseCase<br/>(porta de entrada)"]]
    UC --> SVC["ReceivePaymentService<br/>(core)"]
    SVC --> REPO[["PaymentRepository"]]
    SVC --> PUB[["PaymentEventPublisher"]]
    REPO -.-> JPA["JpaPaymentRepositoryAdapter<br/>(PH-2)"]
    PUB -.-> LOG["LoggingPaymentEventPublisher<br/>(provisório)"]
    CFG["UseCaseConfig"] -->|monta| SVC
    ERR["GlobalExceptionHandler"] -.->|exceção vira| PD["ProblemDetail"]

    classDef core fill:#e6f4ea,stroke:#2f855a,color:#111;
    classDef adapter fill:#e8f0fe,stroke:#3b5bdb,color:#111;
    classDef cfg fill:#f3e8ff,stroke:#7e3fbf,color:#111;
    class UC,SVC,REPO,PUB core;
    class CTRL,MAP,JPA,LOG,ERR adapter;
    class CFG cfg;
```

## 7. Subtasks

### PH-3.1 — Ligar o core ao Spring

<!-- file: src/main/java/com/v1/paymenthub/config/ReviewProperties.java -->
```java
package com.v1.paymenthub.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;

@ConfigurationProperties(prefix = "paymenthub.review")
public record ReviewProperties(
        @DefaultValue("10000.00") BigDecimal threshold,
        @DefaultValue("BRL") String currency) {
}
```

<!-- file: src/main/java/com/v1/paymenthub/config/UseCaseConfig.java -->
```java
package com.v1.paymenthub.config;

import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.application.port.out.PaymentRepository;
import com.v1.paymenthub.application.service.ReceivePaymentService;
import com.v1.paymenthub.domain.model.Money;
import com.v1.paymenthub.domain.policy.PaymentReviewPolicy;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(ReviewProperties.class)
public class UseCaseConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    PaymentReviewPolicy paymentReviewPolicy(ReviewProperties properties) {
        return new PaymentReviewPolicy(Money.of(properties.threshold(), properties.currency()));
    }

    @Bean
    ReceivePaymentUseCase receivePaymentUseCase(PaymentRepository repository,
                                                PaymentEventPublisher publisher,
                                                PaymentReviewPolicy reviewPolicy,
                                                Clock clock) {
        return new ReceivePaymentService(repository, publisher, reviewPolicy, clock);
    }
}
```

**O que está acontecendo**

- **`@Configuration` + `@Bean`**: em vez de anotar a classe de serviço, **um método fábrica** diz ao Spring "para criar um `ReceivePaymentUseCase`, chame `new ReceivePaymentService(...)` com estes argumentos". O Spring injeta cada parâmetro com o bean do tipo correspondente.
- **É por isso que a PH-1 deixou o serviço sem `@Service`**: o core fica puro e a ligação mora numa classe de `config`, que **pode** conhecer o Spring.
- **Retorna a interface** (`ReceivePaymentUseCase`): quem injetar a porta não depende da classe concreta. Na PH-8 e PH-9 vamos **embrulhar** este bean (decorators) sem mudar quem o usa.
- **`ConfigurationProperties` em `record`**: o Spring preenche o record a partir de `paymenthub.review.threshold` e `.currency`. `@DefaultValue` vale quando a propriedade não existe.
- **`Clock.systemUTC()`**: o relógio de produção. Nos testes do core usamos `Clock.fixed`.

<!-- file: src/main/java/com/v1/paymenthub/adapter/out/messaging/LoggingPaymentEventPublisher.java -->
```java
package com.v1.paymenthub.adapter.out.messaging;

import com.v1.paymenthub.application.port.out.PaymentEventPublisher;
import com.v1.paymenthub.domain.event.PaymentProcessedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class LoggingPaymentEventPublisher implements PaymentEventPublisher {

    @Override
    public void publish(PaymentProcessedEvent event) {
        log.info("payment.processed paymentId={} provider={} status={}",
                event.paymentId(), event.provider(), event.status());
    }
}
```

- **Provisório**: só existe para a aplicação subir. Na PH-4 você **apaga esta classe**.
- **`@Slf4j` (Lombok)** cria `private static final Logger log`. O log usa `{}` em vez de concatenar strings, o que evita montar texto se o nível estiver desligado.
- **Não logue o valor completo nem dados pessoais** em produção. Aqui logamos só identificadores.

---

### PH-3.2 — DTOs de entrada e saída

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/web/dto/PaymentWebhookRequest.java -->
```java
package com.v1.paymenthub.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

@Schema(description = "Evento de pagamento enviado pelo Provedor A")
public record PaymentWebhookRequest(
        @Schema(example = "evt-1")
        @NotBlank @Size(max = 100) String eventId,

        @Schema(example = "150.00")
        @NotNull BigDecimal amount,

        @Schema(example = "BRL")
        @NotBlank @Size(min = 3, max = 3) String currency) {
}
```

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/web/dto/PaymentResponse.java -->
```java
package com.v1.paymenthub.adapter.in.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(description = "Resultado do processamento do evento")
public record PaymentResponse(
        UUID paymentId,
        String status,
        boolean duplicate) {
}
```

**O que está acontecendo**

- **`record` como DTO**: imutável e sem código repetitivo. O Jackson 3 (Spring Boot 4) lê e escreve records nativamente.
- **Bean Validation** (`@NotBlank`, `@NotNull`, `@Size`) valida a **forma** do corpo: campo presente, tamanho. A regra de **negócio** (valor positivo, casas decimais, moeda existente) continua no domínio (`Money`, `Payment`). Duas camadas, duas responsabilidades.
- **`amount` como `BigDecimal`**: nunca `double`. O Jackson lê `150.00` direto como decimal exato.
- **A resposta usa `String status`**: o enum do domínio não vira contrato público. Se o domínio renomear um estado, você decide se o contrato muda.
- **`@Schema`** só alimenta a documentação OpenAPI (springdoc).

---

### PH-3.3 — Mapper do Provedor A

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/web/ProviderAPaymentCommandMapper.java -->
```java
package com.v1.paymenthub.adapter.in.web;

import com.v1.paymenthub.adapter.in.web.dto.PaymentResponse;
import com.v1.paymenthub.adapter.in.web.dto.PaymentWebhookRequest;
import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.application.port.in.ReceivePaymentResult;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface ProviderAPaymentCommandMapper {

    String PROVIDER = "provider-a";

    @Mapping(target = "provider", constant = PROVIDER)
    @Mapping(source = "eventId", target = "externalId")
    ReceivePaymentCommand toCommand(PaymentWebhookRequest request);

    @Mapping(source = "paymentId.value", target = "paymentId")
    @Mapping(source = "status", target = "status")
    PaymentResponse toResponse(ReceivePaymentResult result);
}
```

**O que está acontecendo**

- **Este mapper é a "camada anticorrupção"**: traduz o vocabulário do Provedor A (`eventId`) para o vocabulário do hub (`externalId`). O Provedor B e o C terão os seus.
- **`constant = PROVIDER`**: a constante de uma interface é `public static final` implicitamente, e pode ser usada em anotação por ser constante de compilação.
- **`ReceivePaymentCommand` é um `record`**: o MapStruct usa o construtor canônico.
- **`status` (enum) para `String`**: o MapStruct converte o enum com `name()` automaticamente.

---

### PH-3.4 — Controller

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/web/ProviderAWebhookController.java -->
```java
package com.v1.paymenthub.adapter.in.web;

import com.v1.paymenthub.adapter.in.web.dto.PaymentResponse;
import com.v1.paymenthub.adapter.in.web.dto.PaymentWebhookRequest;
import com.v1.paymenthub.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/webhooks")
@Tag(name = "Webhooks")
public class ProviderAWebhookController {

    private final ReceivePaymentUseCase useCase;
    private final ProviderAPaymentCommandMapper mapper;

    public ProviderAWebhookController(ReceivePaymentUseCase useCase, ProviderAPaymentCommandMapper mapper) {
        this.useCase = useCase;
        this.mapper = mapper;
    }

    @PostMapping("/provider-a")
    @Operation(summary = "Recebe um evento de pagamento do Provedor A")
    @ApiResponse(responseCode = "201", description = "Pagamento novo processado")
    @ApiResponse(responseCode = "200", description = "Evento já processado antes (idempotente)")
    @ApiResponse(responseCode = "400", description = "Corpo inválido")
    @ApiResponse(responseCode = "422", description = "Regra de negócio violada")
    public ResponseEntity<PaymentResponse> receive(@Valid @RequestBody PaymentWebhookRequest request) {
        ReceivePaymentResult result = useCase.execute(mapper.toCommand(request));
        HttpStatus status = result.duplicate() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(mapper.toResponse(result));
    }
}
```

**O que está acontecendo**

- **O controller é fino**: valida a forma (`@Valid`), traduz (mapper), chama a **porta** e devolve. Nenhuma regra de negócio mora aqui.
- **Injeta `ReceivePaymentUseCase` (interface)**, nunca `ReceivePaymentService`. É a seta "adaptador de entrada → porta de entrada".
- **`@RequestBody`** pede ao Jackson para converter o JSON em `PaymentWebhookRequest`. **`@Valid`** executa as anotações de Bean Validation; se falhar, o Spring lança `MethodArgumentNotValidException` (vira 400 no handler).
- **201 vs 200**: `duplicate` decide. Provedores que reenviam webhooks recebem 200 e param de reenviar.
- **Caminho `/api/v1/webhooks/provider-a`**: segue a [convenção `kebab-case` da API](../integracoes/API_REST.md). O prefixo `/api/v1` permite versionar.

---

### PH-3.5 — Tradução de erros em `ProblemDetail`

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/web/GlobalExceptionHandler.java -->
```java
package com.v1.paymenthub.adapter.in.web;

import com.v1.paymenthub.domain.exception.DomainException;
import com.v1.paymenthub.domain.exception.IllegalPaymentTransitionException;
import com.v1.paymenthub.domain.exception.InvalidMoneyException;
import com.v1.paymenthub.domain.exception.InvalidPaymentException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler({InvalidMoneyException.class, InvalidPaymentException.class})
    ProblemDetail handleBusinessRule(DomainException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(422), ex.getMessage());
        problem.setTitle("Business rule violated");
        return problem;
    }

    @ExceptionHandler(IllegalPaymentTransitionException.class)
    ProblemDetail handleIllegalTransition(IllegalPaymentTransitionException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Illegal payment transition");
        return problem;
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex) {
        log.error("Unexpected error", ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error. Try again later.");
        problem.setTitle("Internal error");
        return problem;
    }
}
```

**O que está acontecendo**

- **`ProblemDetail`** é a classe do Spring para o formato padrão RFC 9457 (`type`, `title`, `status`, `detail`). Os clientes recebem sempre o mesmo formato de erro.
- **`@RestControllerAdvice`**: "conselho" global que intercepta exceções lançadas em **qualquer** controller.
- **`extends ResponseEntityExceptionHandler`**: a classe base já trata os erros do próprio Spring MVC (JSON malformado, validação com `@Valid`, método HTTP errado) devolvendo `ProblemDetail` com 400/405/etc. Você só acrescenta o que é do seu domínio.
- **Duas exceções de domínio compartilham 422 porque ambas dizem "o dado chegou bem formado, mas a regra de negócio não aceita"**. A tabela segue a da [API REST](../integracoes/API_REST.md).
- **Handler de `Exception.class` devolve texto genérico**: nunca devolva `ex.getMessage()` de erro inesperado ao cliente, pois pode vazar detalhes internos. O detalhe vai para o log.
- **O Spring escolhe o handler mais específico**, então o `Exception.class` só pega o que sobrou.

---

### PH-3.6 — OpenAPI

Nada de código extra: o `springdoc-openapi-starter-webmvc-ui` (já no `pom.xml`) lê as anotações. Suba a aplicação e abra:

- `http://localhost:8080/swagger-ui.html` (interface)
- `http://localhost:8080/v3/api-docs` (JSON)

Opcional: metadados globais.

<!-- file: src/main/java/com/v1/paymenthub/config/OpenApiConfig.java -->
```java
package com.v1.paymenthub.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI paymentHubOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Payment Hub API")
                .version("v1")
                .description("Hub de integração de pagamentos: recebe eventos de provedores e publica eventos neutros."));
    }
}
```

Teste manual:

```bash
./mvnw spring-boot:run   # ou: mvn spring-boot:run

curl -i -X POST http://localhost:8080/api/v1/webhooks/provider-a \
  -H 'Content-Type: application/json' \
  -d '{"eventId":"evt-1","amount":150.00,"currency":"BRL"}'
# 201 {"paymentId":"...","status":"CONFIRMED","duplicate":false}

# repita o mesmo comando: 200 e duplicate true
```

---

### PH-3.7 — Teste do controller (fatia web)

<!-- file: src/test/java/com/v1/paymenthub/adapter/in/web/ProviderAWebhookControllerTest.java -->
```java
package com.v1.paymenthub.adapter.in.web;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.domain.exception.InvalidMoneyException;
import com.v1.paymenthub.domain.model.PaymentId;
import com.v1.paymenthub.domain.model.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProviderAWebhookController.class)
@Import(ProviderAPaymentCommandMapperImpl.class)
class ProviderAWebhookControllerTest {

    private static final String URL = "/api/v1/webhooks/provider-a";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ReceivePaymentUseCase useCase;

    private static final String VALID_BODY = """
            {"eventId":"evt-1","amount":150.00,"currency":"BRL"}""";

    @Test
    void shouldReturn201AndMapRequestToCommandWhenPaymentIsNew() throws Exception {
        PaymentId id = PaymentId.newId();
        when(useCase.execute(any())).thenReturn(new ReceivePaymentResult(id, PaymentStatus.CONFIRMED, false));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentId").value(id.value().toString()))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.duplicate").value(false));

        ArgumentCaptor<ReceivePaymentCommand> captor = ArgumentCaptor.forClass(ReceivePaymentCommand.class);
        verify(useCase).execute(captor.capture());
        assertThat(captor.getValue().provider()).isEqualTo("provider-a");
        assertThat(captor.getValue().externalId()).isEqualTo("evt-1");
        assertThat(captor.getValue().amount()).isEqualByComparingTo("150.00");
        assertThat(captor.getValue().currency()).isEqualTo("BRL");
    }

    @Test
    void shouldReturn200WhenEventIsDuplicate() throws Exception {
        when(useCase.execute(any()))
                .thenReturn(new ReceivePaymentResult(PaymentId.newId(), PaymentStatus.CONFIRMED, true));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));
    }

    @Test
    void shouldReturn400AsProblemDetailWhenBodyIsInvalid() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"","currency":"BRL"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(useCase);
    }

    @Test
    void shouldReturn400WhenJsonIsMalformed() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{nao-e-json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturn422WhenBusinessRuleIsViolated() throws Exception {
        when(useCase.execute(any())).thenThrow(new InvalidMoneyException("Unknown currency code: XXX"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId":"evt-9","amount":10,"currency":"XXX"}"""))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.detail").value("Unknown currency code: XXX"));
    }
}
```

**O que está acontecendo**

- **`@WebMvcTest`** sobe só a camada web (controller, validação, handlers, Jackson). Não sobe banco, Camel nem RabbitMQ: roda em poucos segundos.
- **`@MockitoBean`** (Spring Framework 6.2+, substitui o antigo `@MockBean`) coloca um mock do `ReceivePaymentUseCase` no contexto. Testamos **só** o adaptador web: o core fica de fora.
- **`@Import(ProviderAPaymentCommandMapperImpl.class)`**: o mapper é um `@Component`, mas a fatia web não o escaneia, então o importamos.
- **`ArgumentCaptor`** captura o `ReceivePaymentCommand` que o controller entregou ao caso de uso. Assim provamos que o mapper preencheu `provider = "provider-a"` e `externalId = eventId`.
- **`verifyNoInteractions(useCase)`**: no corpo inválido, o caso de uso nem é chamado. A validação barrou antes.
- **`isEqualByComparingTo("150.00")`**: compara `BigDecimal` por valor (`150.0` e `150.00` são iguais), a armadilha do `equals` que a PH-1 já mostrou.
- **`status().is(422)`**: usamos o número porque a constante de 422 mudou de nome em versões recentes do Spring.

---

### PH-3.8 — Teste de ponta a ponta, incluindo a corrida

Este teste usa o Postgres real (Testcontainers) e **todo** o contexto: controller, serviço, adaptador JPA, Flyway.

Importante: o contexto completo tenta subir o Camel e, na PH-4, o RabbitMQ. Nesta story ainda não há RabbitMQ, então o teste só precisa do Postgres.

<!-- file: src/test/java/com/v1/paymenthub/adapter/in/web/ProviderAWebhookIT.java -->
```java
package com.v1.paymenthub.adapter.in.web;

import com.v1.paymenthub.support.TestContainersConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestContainersConfig.class)
class ProviderAWebhookIT {

    private static final String URL = "/api/v1/webhooks/provider-a";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    private static String body(String eventId, String amount) {
        return """
                {"eventId":"%s","amount":%s,"currency":"BRL"}""".formatted(eventId, amount);
    }

    private int postAndGetStatus(String json) throws Exception {
        return mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void shouldCreateThenReturnDuplicateForSameEvent() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body("it-1", "150.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.duplicate").value(false));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body("it-1", "150.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        assertThat(countRows("it-1")).isEqualTo(1);
    }

    @Test
    void shouldSendAmountAboveThresholdToReview() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body("it-2", "10000.01")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("UNDER_REVIEW"));
    }

    @Test
    void shouldRejectZeroAmountWith422() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body("it-3", "0")))
                .andExpect(status().is(422));
        assertThat(countRows("it-3")).isZero();
    }

    @Test
    void shouldAcceptExactlyOneOfManyConcurrentRequestsForTheSameEvent() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startSignal = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            Callable<Integer> task = () -> {
                startSignal.await();
                return postAndGetStatus(body("it-race", "50.00"));
            };
            results.add(pool.submit(task));
        }
        startSignal.countDown();

        int created = 0;
        int ok = 0;
        for (Future<Integer> result : results) {
            int httpStatus = result.get();
            if (httpStatus == 201) {
                created++;
            } else if (httpStatus == 200) {
                ok++;
            }
        }
        pool.shutdown();

        assertThat(created).isEqualTo(1);
        assertThat(ok).isEqualTo(threads - 1);
        assertThat(countRows("it-race")).isEqualTo(1);
    }

    private Integer countRows(String externalId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM payments WHERE provider = 'provider-a' AND external_id = ?",
                Integer.class, externalId);
    }
}
```

**O que está acontecendo**

- **`@SpringBootTest` + `@AutoConfigureMockMvc`**: sobe o **contexto completo**, com banco real, mas sem abrir porta HTTP. O `MockMvc` chama o controller direto, o que é mais rápido que um servidor.
- **O teste da corrida é o motivo desta story existir**: 8 threads esperam no `CountDownLatch` e disparam **juntas** o mesmo evento. O resultado esperado é sempre **1 × 201 e 7 × 200**, e **1 linha** no banco. Sem o `UNIQUE` + `ON CONFLICT` da PH-2, você veria 500 ou linhas duplicadas.
- **`CountDownLatch`** é um "portão de largada": todas as threads chegam, travam em `await()`, e `countDown()` solta todas de uma vez.
- **`Future.get()`** espera cada thread terminar e devolve o status HTTP.
- **Não use `@Transactional` neste teste**: ele faria cada requisição rodar dentro da transação do teste, e a corrida deixaria de existir.
- **Os testes não limpam o banco**: cada um usa um `eventId` diferente (`it-1`, `it-2`...) para não interferir nos outros. Para um reset geral, use `@Sql` com `TRUNCATE`.
- **Se o contexto completo falhar ao subir** por causa do Camel ou de propriedades faltando, leia o primeiro `Caused by:` do log: ele diz o bean que não pôde ser criado.

---

## 8. Definition of Done

- [ ] `mvn verify` verde (teste web + `ProviderAWebhookIT`)
- [ ] `curl` manual retorna 201 e depois 200 com o mesmo `paymentId`
- [ ] `/swagger-ui.html` mostra o endpoint com os 4 códigos de resposta
- [ ] Nenhuma classe em `domain`/`application` mudou, exceto o que a PH-2 já alterou
- [ ] O controller não contém regra de negócio nem importa nada de `adapter.out`
- [ ] Commit: `feat(web): provider-a webhook endpoint with problem details`
- [ ] Você consegue explicar por que o serviço não tem `@Service` e onde ele é criado

## 9. Glossário Java desta story

| Conceito | Onde apareceu |
|---|---|
| `@Configuration` / `@Bean` (método fábrica) | `UseCaseConfig` |
| `@ConfigurationProperties` com `record` | `ReviewProperties` |
| Injeção por construtor no Spring | controller, adaptador |
| Bean Validation (`@Valid`, `@NotBlank`) | `PaymentWebhookRequest` |
| `@RestController`, `@RequestMapping`, `@PostMapping` | controller |
| `ResponseEntity` | status dinâmico 201/200 |
| `@RestControllerAdvice` + `@ExceptionHandler` | `GlobalExceptionHandler` |
| `ProblemDetail` | corpo de erro padrão |
| Text block com `.formatted(...)` | corpos JSON nos testes |
| `ExecutorService`, `Future`, `CountDownLatch` | teste da corrida |
| `@WebMvcTest`, `@MockitoBean`, `MockMvc` | teste de fatia web |

## 10. Armadilhas comuns

1. **`@Service` no `ReceivePaymentService` "porque deu erro de bean não encontrado"**: o erro quase sempre é um bean faltando (por exemplo, nenhum `PaymentEventPublisher`). Resolva o bean, não o isolamento.
2. **`NoSuchBeanDefinitionException: PaymentEventPublisher`**: você esqueceu o `LoggingPaymentEventPublisher` (ou ele está sem `@Component`).
3. **Import do `@WebMvcTest` não resolve**: no Boot 4 o pacote é `org.springframework.boot.webmvc.test.autoconfigure`. Confirme o `spring-boot-starter-webmvc-test` no `pom.xml`.
4. **`@MockBean` não existe mais** no Boot 4: use `@MockitoBean` (`org.springframework.test.context.bean.override.mockito`).
5. **Importar `javax.*`**: use `jakarta.*` (Jakarta EE 11). `javax.validation` não existe mais.
6. **Devolver `ex.getMessage()` em erro 500**: vaza detalhe interno.
7. **Validar regra de negócio com anotação** (`@Min`, `@DecimalMin`) no DTO: duplica a regra do domínio. Anotação valida forma; negócio é do `Money`/`Payment`.
8. **Usar `double` para `amount` no DTO**: perde precisão antes mesmo de chegar ao `Money`.
9. **Teste da corrida passando "às vezes"**: se houver flutuação, o problema real está na implementação (não aumente o timeout). Rode o teste 20 vezes seguidas antes de dar a story por concluída.

## 11. Próxima story

**PH-4 — Camel: publisher de eventos no RabbitMQ, retry e DLQ:** adicionar `camel-spring-rabbitmq-starter` e `camel-jackson3-starter`, declarar a topologia (exchanges, filas e DLQ), criar a rota `direct:publish-payment-event` com redelivery e dead letter, trocar o `LoggingPaymentEventPublisher` por `CamelPaymentEventPublisher` e testar com um RabbitMQ real em container.
