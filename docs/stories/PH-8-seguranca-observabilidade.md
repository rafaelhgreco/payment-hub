# PH-8 — Segurança e observabilidade

[← Índice das stories](README.md) · [Anterior: PH-7](PH-7-ci-docker.md) · [Próxima: PH-9](PH-9-outbox.md)

| Campo | Valor |
|---|---|
| Tipo | Story |
| Épico | PH — Hub de integração de pagamentos |
| Prioridade | Alta |
| Estimativa | 6 a 8 horas |
| Pré-requisito | PH-7 concluída |
| Labels | `security` `spring-security` `hmac` `observability` `micrometer` `prometheus` `grafana` |

## 1. Contexto

Hoje qualquer pessoa que descubra a URL do webhook pode **forjar um pagamento**. E, se algo travar em produção, não há como saber o quê. Esta story fecha as duas lacunas:

- **Segurança**: o Provedor A assina cada requisição com um segredo compartilhado (HMAC-SHA256). O hub só aceita o que a assinatura comprova, e rejeita requisições antigas (proteção contra *replay*). Os endpoints operacionais (Actuator) exigem credencial.
- **Observabilidade**: métricas de negócio e técnicas, logs com **correlation id** e um painel.

## 2. Objetivo

1. `POST /api/v1/webhooks/provider-a` exige `X-Timestamp` e `X-Signature` válidos. Sem eles: **401**.
2. Postura "negar por padrão": tudo que não foi explicitamente liberado é recusado.
3. `/actuator/health/**` aberto; demais endpoints do Actuator (inclusive `/actuator/prometheus`) exigem HTTP Basic com o papel `OPS`.
4. Métricas de negócio (`paymenthub.payments.*`), métricas do Camel e da JVM em `/actuator/prometheus`.
5. Logs com `correlationId` por requisição.
6. Prometheus e Grafana no `docker-compose` (perfil `observability`).

## 3. Fora de escopo

- OAuth2/JWT e Keycloak (extensão natural: o webhook continua com HMAC; uma API de consulta usaria JWT).
- Rotação automática de segredos e cofre de segredos.
- Rastreamento distribuído completo (apenas um passo opcional no fim).
- Alertas (Alertmanager).

## 4. Decisões de design

| Decisão | Motivo |
|---|---|
| **HMAC-SHA256** sobre `timestamp + "." + corpo` | O provedor prova que conhece o segredo sem enviá-lo. O timestamp assinado impede reaproveitar uma requisição antiga |
| Janela de tolerância de **5 minutos** | Cobre diferença de relógio e atraso de rede, mas limita o replay |
| Comparação em **tempo constante** (`MessageDigest.isEqual`) | `equals`/`==` vaza, pelo tempo de resposta, em qual byte a comparação falhou |
| O filtro precisa ler o **corpo bruto** | A assinatura é do corpo exato. Se reserializássemos o JSON, mudaria |
| Filtro **não é bean** (criado com `new` na configuração de segurança) | Um `Filter` que é bean é registrado automaticamente na cadeia do servlet **além** da cadeia de segurança, e rodaria duas vezes |
| Limite de 1 MB no corpo | Evita ler corpos gigantes na memória só para validar assinatura |
| Webhook sem sessão e sem CSRF | API chamada por máquina, sem cookie. CSRF protege navegadores, não este caso |
| `anyRequest().denyAll()` | Endpoint novo nasce **fechado**; abrir é decisão consciente |
| Verificador de assinatura em Java puro | Sem dependência de framework: testável sem Spring |
| Tags de métrica só com baixa cardinalidade (`provider`, `outcome`) | Tag com `paymentId` ou `externalId` cria milhões de séries e derruba o Prometheus |
| Métricas de negócio por **decorator** sobre o caso de uso | O core continua sem Micrometer |
| Segredos com valor padrão **só para dev** | Em produção vêm de variável de ambiente. O padrão fraco é um risco documentado (armadilha 1) |

## 5. Critérios de aceite

```gherkin
Cenário: Webhook sem assinatura
  Quando o Provedor A envia POST sem X-Signature
  Então a resposta é 401 e nenhum pagamento é criado

Cenário: Assinatura inválida
  Quando a assinatura não corresponde ao corpo
  Então a resposta é 401

Cenário: Corpo adulterado
  Dado uma requisição assinada
  Quando o valor do corpo é alterado depois de assinar
  Então a resposta é 401

Cenário: Requisição antiga (replay)
  Dado um X-Timestamp com mais de 5 minutos de diferença
  Então a resposta é 401 mesmo com assinatura correta

Cenário: Assinatura válida
  Quando o corpo e o timestamp estão corretamente assinados
  Então a resposta é 201 e o controller lê o corpo normalmente

Cenário: Actuator
  Então /actuator/health responde sem credencial
  E /actuator/prometheus responde 401 sem credencial e 200 com o usuário OPS

Cenário: Negar por padrão
  Então um caminho não liberado responde 401 ou 403

Cenário: Métricas
  Quando um pagamento é processado
  Então paymenthub_payments_received_total{provider,outcome} aumenta em /actuator/prometheus

Cenário: Correlation id
  Então toda resposta devolve X-Correlation-Id e o log da requisição o contém
```

## 6. Mapa: como tudo se conecta

```mermaid
flowchart TD
    PA["Provedor A"] -->|"POST + X-Timestamp + X-Signature"| F1["CorrelationIdFilter<br/>(MDC)"]
    F1 --> SEC["Cadeia do Spring Security<br/>(sem sessão, sem CSRF)"]
    SEC --> F2["WebhookSignatureFilter<br/>HMAC + janela de tempo"]
    F2 -->|"válido"| CTRL["ProviderAWebhookController"]
    F2 -.->|"inválido"| R401["401 ProblemDetail"]
    CTRL --> DEC["MetricsReceivePaymentUseCase<br/>(decorator)"]
    DEC --> SVC["ReceivePaymentService<br/>(core)"]
    DEC -->|"counter + timer"| MR[("MeterRegistry")]

    OPS["Operador / Prometheus"] -->|"HTTP Basic (OPS)"| ACT["/actuator/**"]
    ACT --> MR
    PROM["Prometheus"] -->|"scrape /actuator/prometheus"| ACT
    PROM --> GRAF["Grafana"]

    classDef core fill:#e6f4ea,stroke:#2f855a,color:#111;
    classDef adapter fill:#e8f0fe,stroke:#3b5bdb,color:#111;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class SVC core;
    class F1,F2,SEC,CTRL,DEC,ACT adapter;
    class MR,PROM,GRAF infra;
```

### Como a assinatura é calculada e verificada

```mermaid
sequenceDiagram
    participant P as Provedor A
    participant H as Hub (WebhookSignatureFilter)

    Note over P: ts = epoch em segundos<br/>assinatura = hex(HMAC-SHA256(segredo, ts + "." + corpo))
    P->>H: POST corpo + X-Timestamp: ts + X-Signature: sha256=assinatura
    H->>H: |agora - ts| ≤ 5 min?
    H->>H: recalcula HMAC com o corpo bruto
    H->>H: compara em tempo constante
    alt tudo certo
        H->>H: repassa a requisição (corpo re-legível)
    else falhou
        H-->>P: 401 ProblemDetail
    end
```

## 7. Subtasks

### PH-8.1 — Dependências e configuração

No `pom.xml`:

```xml
<!-- Segurança -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-security</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-security-test</artifactId>
    <scope>test</scope>
</dependency>

<!-- Métricas: registro Prometheus do Micrometer (versão gerenciada pelo Boot) e métricas das rotas Camel -->
<dependency>
    <groupId>io.micrometer</groupId>
    <artifactId>micrometer-registry-prometheus</artifactId>
    <scope>runtime</scope>
</dependency>
<dependency>
    <groupId>org.apache.camel.springboot</groupId>
    <artifactId>camel-micrometer-starter</artifactId>
</dependency>
```

> **A confirmar:** os nomes `spring-boot-starter-security` e `spring-boot-starter-security-test` (confirme no start.spring.io). O `micrometer-registry-prometheus` pode ter um starter dedicado no Boot 4; se existir no start.spring.io, prefira-o.

No `application.yml`:

```yaml
paymenthub:
  security:
    webhook:
      # Em produção: variável de ambiente. Este padrão existe só para desenvolvimento local.
      secret: ${PROVIDER_A_WEBHOOK_SECRET:dev-only-change-me}
      tolerance: 5m
    ops:
      username: ${OPS_USER:ops}
      password: ${OPS_PASSWORD:ops-local}

management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
  endpoint:
    health:
      probes:
        enabled: true
      show-details: when-authorized
  metrics:
    tags:
      application: ${spring.application.name}
    distribution:
      percentiles-histogram:
        paymenthub.payments.receive: true

camel:
  metrics:
    enable-exchange-event-notifier: true
    enable-route-policy: true

logging:
  pattern:
    level: "%5p [corr=%X{correlationId:-}]"
```

Acrescente ao `.env.example`:

```
PROVIDER_A_WEBHOOK_SECRET=troque-isto-por-um-segredo-longo-e-aleatorio
OPS_USER=ops
OPS_PASSWORD=troque-esta-senha
```

**O que está acontecendo**

- **`show-details: when-authorized`**: o `/actuator/health` aberto mostra só `UP`/`DOWN`. Detalhes (banco, RabbitMQ, disco) aparecem para quem estiver autenticado.
- **`probes.enabled`**: cria `/actuator/health/liveness` e `/actuator/health/readiness`, os endpoints que o Kubernetes usa para "está vivo?" e "pode receber tráfego?".
- **`percentiles-histogram`**: o timer do caso de uso exporta *buckets*, o que permite calcular p95/p99 no Prometheus.
- **`metrics.tags.application`**: toda métrica ganha a tag `application`, útil quando o Grafana mostra vários serviços.
- **`logging.pattern.level`**: acrescenta o `correlationId` em toda linha de log (valor vem do MDC).
- **Gere um segredo de verdade**: `openssl rand -hex 32`.

---

### PH-8.2 — Verificador de assinatura (Java puro)

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/web/security/HmacSignatureVerifier.java -->
```java
package com.v1.paymenthub.adapter.in.web.security;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class HmacSignatureVerifier {

    private static final String ALGORITHM = "HmacSHA256";
    private static final String PREFIX = "sha256=";

    private final byte[] secret;
    private final Clock clock;
    private final Duration tolerance;

    public HmacSignatureVerifier(byte[] secret, Clock clock, Duration tolerance) {
        this.secret = Objects.requireNonNull(secret, "secret is required").clone();
        this.clock = Objects.requireNonNull(clock, "clock is required");
        this.tolerance = Objects.requireNonNull(tolerance, "tolerance is required");
        if (secret.length == 0) {
            throw new IllegalArgumentException("secret must not be empty");
        }
    }

    /** Calcula o valor do cabeçalho X-Signature para o par (timestamp, corpo). */
    public String sign(String timestamp, byte[] body) {
        return PREFIX + HexFormat.of().formatHex(hmac(timestamp, body));
    }

    public boolean isValid(String timestampHeader, String signatureHeader, byte[] body) {
        if (timestampHeader == null || signatureHeader == null || body == null) {
            return false;
        }
        long timestampSeconds;
        try {
            timestampSeconds = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException e) {
            return false;
        }
        long skewSeconds = Math.abs(clock.instant().getEpochSecond() - timestampSeconds);
        if (skewSeconds > tolerance.toSeconds()) {
            return false;
        }
        byte[] expected = sign(timestampHeader.trim(), body).getBytes(StandardCharsets.UTF_8);
        byte[] provided = signatureHeader.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, provided);
    }

    private byte[] hmac(String timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            mac.update(timestamp.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) '.');
            return mac.doFinal(body);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }
}
```

**O que está acontecendo**

- **Classe `final` em Java puro**: nenhuma dependência de Spring ou Servlet. Dá para testar com JUnit simples, em milissegundos.
- **HMAC** (*Hash-based Message Authentication Code*): `HMAC(segredo, mensagem)` gera uma "impressão digital" que só quem conhece o segredo consegue reproduzir. O segredo **nunca trafega**.
- **A mensagem assinada é `timestamp + "." + corpo`**: incluir o timestamp faz o replay de uma requisição velha falhar, porque o atacante não consegue refazer a assinatura com outro timestamp sem o segredo.
- **`MessageDigest.isEqual`**: compara em **tempo constante**. Um `equals` comum retorna assim que acha o primeiro byte diferente, e a diferença de tempo permite adivinhar a assinatura byte a byte (*timing attack*).
- **`HexFormat.of().formatHex(...)`** (Java 17+): bytes para texto hexadecimal minúsculo.
- **`secret.clone()`**: guardamos uma cópia, para que mudar o array original depois não altere o verificador.
- **`isValid` retorna `false` para tudo que é estranho** (cabeçalho ausente, timestamp não numérico, fora da janela): nunca lança exceção para entrada malformada.
- **`Clock` injetado**: o teste usa relógio fixo (a mesma lição da PH-1).

Teste unitário:

<!-- file: src/test/java/com/v1/paymenthub/adapter/in/web/security/HmacSignatureVerifierTest.java -->
```java
package com.v1.paymenthub.adapter.in.web.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HmacSignatureVerifierTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");
    private static final byte[] SECRET = "super-secret".getBytes(StandardCharsets.UTF_8);
    private static final byte[] BODY = "{\"eventId\":\"evt-1\",\"amount\":150.00,\"currency\":\"BRL\"}"
            .getBytes(StandardCharsets.UTF_8);

    private final HmacSignatureVerifier verifier = new HmacSignatureVerifier(
            SECRET, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));

    private String timestamp(long offsetSeconds) {
        return String.valueOf(NOW.getEpochSecond() + offsetSeconds);
    }

    @Test
    void shouldAcceptCorrectSignature() {
        String ts = timestamp(0);

        assertThat(verifier.isValid(ts, verifier.sign(ts, BODY), BODY)).isTrue();
    }

    @Test
    void shouldAcceptSignatureInUpperCaseAndWithSpaces() {
        String ts = timestamp(0);
        String signature = " " + verifier.sign(ts, BODY).toUpperCase() + " ";

        assertThat(verifier.isValid(ts, signature, BODY)).isTrue();
    }

    @Test
    void shouldRejectTamperedBody() {
        String ts = timestamp(0);
        String signature = verifier.sign(ts, BODY);
        byte[] tampered = "{\"eventId\":\"evt-1\",\"amount\":999.00,\"currency\":\"BRL\"}"
                .getBytes(StandardCharsets.UTF_8);

        assertThat(verifier.isValid(ts, signature, tampered)).isFalse();
    }

    @Test
    void shouldRejectSignatureMadeWithAnotherSecret() {
        HmacSignatureVerifier other = new HmacSignatureVerifier(
                "other".getBytes(StandardCharsets.UTF_8), Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));
        String ts = timestamp(0);

        assertThat(verifier.isValid(ts, other.sign(ts, BODY), BODY)).isFalse();
    }

    @Test
    void shouldRejectOldTimestampEvenWithCorrectSignature() {
        String ts = timestamp(-301);

        assertThat(verifier.isValid(ts, verifier.sign(ts, BODY), BODY)).isFalse();
    }

    @Test
    void shouldRejectFutureTimestampBeyondTolerance() {
        String ts = timestamp(301);

        assertThat(verifier.isValid(ts, verifier.sign(ts, BODY), BODY)).isFalse();
    }

    @Test
    void shouldAcceptTimestampAtTheEdgeOfTheWindow() {
        String ts = timestamp(-300);

        assertThat(verifier.isValid(ts, verifier.sign(ts, BODY), BODY)).isTrue();
    }

    @Test
    void shouldRejectMissingOrMalformedInputs() {
        String ts = timestamp(0);
        String signature = verifier.sign(ts, BODY);

        assertThat(verifier.isValid(null, signature, BODY)).isFalse();
        assertThat(verifier.isValid(ts, null, BODY)).isFalse();
        assertThat(verifier.isValid("nao-e-numero", signature, BODY)).isFalse();
        assertThat(verifier.isValid(ts, "sha256=zzzz", BODY)).isFalse();
        assertThat(verifier.isValid(ts, "", BODY)).isFalse();
    }

    @Test
    void shouldRefuseEmptySecret() {
        assertThatThrownBy(() -> new HmacSignatureVerifier(new byte[0], Clock.systemUTC(), Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
```

---

### PH-8.3 — Filtro de assinatura e corpo re-legível

Um corpo HTTP só pode ser lido **uma vez**. Para verificar a assinatura e ainda deixar o controller ler o JSON, guardamos os bytes e entregamos uma "cópia" legível.

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/web/security/CachedBodyHttpServletRequest.java -->
```java
package com.v1.paymenthub.adapter.in.web.security;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public class CachedBodyHttpServletRequest extends HttpServletRequestWrapper {

    private final byte[] body;

    public CachedBodyHttpServletRequest(HttpServletRequest request, byte[] body) {
        super(request);
        this.body = body;
    }

    public byte[] getBody() {
        return body;
    }

    @Override
    public ServletInputStream getInputStream() {
        ByteArrayInputStream source = new ByteArrayInputStream(body);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() {
                return source.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener readListener) {
                throw new UnsupportedOperationException("Async reads are not supported");
            }

            @Override
            public int read() {
                return source.read();
            }
        };
    }

    @Override
    public BufferedReader getReader() {
        String encoding = getCharacterEncoding();
        Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
        return new BufferedReader(new InputStreamReader(getInputStream(), charset));
    }
}
```

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/web/security/WebhookSignatureFilter.java -->
```java
package com.v1.paymenthub.adapter.in.web.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class WebhookSignatureFilter extends OncePerRequestFilter {

    public static final String TIMESTAMP_HEADER = "X-Timestamp";
    public static final String SIGNATURE_HEADER = "X-Signature";
    private static final String PROTECTED_PATH = "/api/v1/webhooks/provider-a";
    private static final int MAX_BODY_BYTES = 1024 * 1024;

    private final HmacSignatureVerifier verifier;

    public WebhookSignatureFilter(HmacSignatureVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PROTECTED_PATH);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            reject(response, 413, "Request body too large");
            return;
        }
        boolean valid = verifier.isValid(
                request.getHeader(TIMESTAMP_HEADER), request.getHeader(SIGNATURE_HEADER), body);
        if (!valid) {
            logger.warn("Rejected webhook with missing or invalid signature");
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "Invalid or missing webhook signature");
            return;
        }
        chain.doFilter(new CachedBodyHttpServletRequest(request, body), response);
    }

    private static void reject(HttpServletResponse response, int status, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("""
                {"type":"about:blank","title":"Unauthorized","status":%d,"detail":"%s"}"""
                .formatted(status, detail));
    }
}
```

**O que está acontecendo**

- **`OncePerRequestFilter`**: classe base do Spring que garante uma execução por requisição. `shouldNotFilter` deixa o filtro quieto fora do caminho do webhook.
- **`readNBytes(MAX + 1)`**: lê no máximo 1 MB + 1 byte. Se passar de 1 MB, recusa sem carregar o resto na memória.
- **`CachedBodyHttpServletRequest`** (um *wrapper*): entrega ao resto da cadeia uma requisição cujo corpo pode ser lido de novo a partir dos bytes guardados. Sem isso, o controller receberia um corpo vazio.
- **O log não imprime o corpo nem a assinatura**: ambos são dados sensíveis.
- **A resposta de erro é escrita à mão** como `application/problem+json`, porque o filtro roda **antes** do Spring MVC, e o `GlobalExceptionHandler` ainda não está em jogo.
- **A mensagem de erro é a mesma** para "sem assinatura" e "assinatura errada": não ajuda o atacante a saber o que errou.
- **Este arquivo usa a API de Servlet** (`jakarta.servlet`), por isso mora em `adapter.in.web`, nunca no core.

---

### PH-8.4 — Configuração de segurança

<!-- file: src/main/java/com/v1/paymenthub/config/HubSecurityProperties.java -->
```java
package com.v1.paymenthub.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(prefix = "paymenthub.security")
public record HubSecurityProperties(@DefaultValue Webhook webhook, @DefaultValue Ops ops) {

    public record Webhook(
            @DefaultValue("dev-only-change-me") String secret,
            @DefaultValue("5m") Duration tolerance) {
    }

    public record Ops(
            @DefaultValue("ops") String username,
            @DefaultValue("ops-local") String password) {
    }
}
```

<!-- file: src/main/java/com/v1/paymenthub/config/SecurityConfig.java -->
```java
package com.v1.paymenthub.config;

import com.v1.paymenthub.adapter.in.web.security.HmacSignatureVerifier;
import com.v1.paymenthub.adapter.in.web.security.WebhookSignatureFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

import java.nio.charset.StandardCharsets;
import java.time.Clock;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(HubSecurityProperties.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, HubSecurityProperties properties) throws Exception {
        HmacSignatureVerifier verifier = new HmacSignatureVerifier(
                properties.webhook().secret().getBytes(StandardCharsets.UTF_8),
                Clock.systemUTC(),
                properties.webhook().tolerance());

        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // o webhook é protegido pelo WebhookSignatureFilter (HMAC), não por usuário/senha
                        .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/provider-a").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/actuator/**").hasRole("OPS")
                        .anyRequest().denyAll())
                .httpBasic(Customizer.withDefaults())
                .addFilterBefore(new WebhookSignatureFilter(verifier), AuthorizationFilter.class);
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService opsUserDetailsService(HubSecurityProperties properties, PasswordEncoder encoder) {
        return new InMemoryUserDetailsManager(User
                .withUsername(properties.ops().username())
                .password(encoder.encode(properties.ops().password()))
                .roles("OPS")
                .build());
    }
}
```

**O que está acontecendo**

- **`SecurityFilterChain`**: no Spring Security moderno (6 e 7) você declara um *bean* com a cadeia, em vez de herdar de uma classe base. A DSL é só de lambdas (`csrf(csrf -> ...)`).
- **Ordem das regras importa** (a primeira que casar vence): as liberações específicas vêm antes da regra `/actuator/**`, e `anyRequest().denyAll()` fecha tudo no fim.
- **`permitAll` no webhook** parece contraditório, mas não é: "autenticação por usuário" não se aplica a máquina que assina com HMAC. Quem protege é o `WebhookSignatureFilter`, que roda **antes** da autorização (`addFilterBefore(..., AuthorizationFilter.class)`).
- **Por que `new WebhookSignatureFilter(...)` e não um `@Component`**: ver a decisão de design. Bean `Filter` é registrado duas vezes.
- **`hasRole("OPS")`**: o Spring adiciona o prefixo `ROLE_` sozinho (`roles("OPS")` vira `ROLE_OPS`).
- **`PasswordEncoderFactories.createDelegatingPasswordEncoder()`** gera senhas com prefixo do algoritmo (`{bcrypt}...`). Mesmo com usuário em memória, a senha **nunca fica em texto puro**.
- **`InMemoryUserDetailsManager`**: um único usuário `OPS` vindo da configuração. Suficiente para operar Prometheus e Actuator; em produção real você usaria um provedor de identidade.
- **Swagger aberto**: conveniente em desenvolvimento. Em produção, feche (`denyAll`) ou proteja por perfil.
- **`/error` liberado**: sem isso, páginas de erro internas do container viram 403 e mascaram o erro real.

---

### PH-8.5 — Ajustar os testes existentes (agora tudo precisa de assinatura)

Crie um auxiliar de testes que assina requisições:

<!-- file: src/test/java/com/v1/paymenthub/support/WebhookRequests.java -->
```java
package com.v1.paymenthub.support;

import com.v1.paymenthub.adapter.in.web.security.HmacSignatureVerifier;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

public final class WebhookRequests {

    public static final String SECRET = "dev-only-change-me";

    private static final HmacSignatureVerifier VERIFIER = new HmacSignatureVerifier(
            SECRET.getBytes(StandardCharsets.UTF_8), Clock.systemUTC(), Duration.ofMinutes(5));

    private WebhookRequests() {
    }

    public static MockHttpServletRequestBuilder signedPost(String url, String json) {
        return signedPost(url, json, String.valueOf(Instant.now().getEpochSecond()));
    }

    public static String signature(String json, String timestamp) {
        return VERIFIER.sign(timestamp, json.getBytes(StandardCharsets.UTF_8));
    }

    public static MockHttpServletRequestBuilder signedPost(String url, String json, String timestamp) {
        return post(url)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Timestamp", timestamp)
                .header("X-Signature", signature(json, timestamp))
                .content(json);
    }
}
```

Nos testes das PH-3 e PH-4, troque

```java
post(URL).contentType(MediaType.APPLICATION_JSON).content(X)
```

por

```java
WebhookRequests.signedPost(URL, X)
```

(em `ProviderAWebhookControllerTest`, `ProviderAWebhookIT` e `PaymentEventFlowIT`). No `ProviderAWebhookControllerTest` (fatia web), importe também a configuração de segurança e fixe o segredo:

```java
@WebMvcTest(value = ProviderAWebhookController.class, properties = "paymenthub.security.webhook.secret=" + WebhookRequests.SECRET)
@Import({ProviderAPaymentCommandMapperImpl.class, SecurityConfig.class})
class ProviderAWebhookControllerTest { ... }
```

**O que está acontecendo**

- **O segredo do teste é o padrão de desenvolvimento** (`dev-only-change-me`); por isso o auxiliar e a configuração coincidem sem mais nada. Na fatia web, a propriedade é explicitada porque o `@WebMvcTest` não carrega o `application.yml` de forma completa.
- **`@Import(SecurityConfig.class)`**: a fatia web carrega a segurança do Spring Boot, mas não as suas classes `@Configuration`. Sem importar, os testes receberiam 401/403 padrão.
- **Esta é a evidência de que a segurança está valendo**: todos os testes antigos quebram até serem assinados.

---

### PH-8.6 — Testes de segurança de ponta a ponta

<!-- file: src/test/java/com/v1/paymenthub/adapter/in/web/security/WebhookSecurityIT.java -->
```java
package com.v1.paymenthub.adapter.in.web.security;

import com.v1.paymenthub.support.RabbitContainerConfig;
import com.v1.paymenthub.support.TestContainersConfig;
import com.v1.paymenthub.support.WebhookRequests;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestContainersConfig.class, RabbitContainerConfig.class})
class WebhookSecurityIT {

    private static final String URL = "/api/v1/webhooks/provider-a";
    private static final String BODY = """
            {"eventId":"sec-1","amount":10.00,"currency":"BRL"}""";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    private Integer rows(String externalId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM payments WHERE external_id = ?", Integer.class, externalId);
    }

    @Test
    void shouldReturn401WhenSignatureIsMissing() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        assertThat(rows("sec-1")).isZero();
    }

    @Test
    void shouldReturn401WhenSignatureIsWrong() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .header("X-Timestamp", String.valueOf(Instant.now().getEpochSecond()))
                        .header("X-Signature", "sha256=00ff")
                        .content(BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldReturn401WhenBodyIsTamperedAfterSigning() throws Exception {
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String signature = WebhookRequests.signature(BODY, ts);

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .header("X-Timestamp", ts)
                        .header("X-Signature", signature)
                        .content(BODY.replace("10.00", "99999.00")))
                .andExpect(status().isUnauthorized());
        assertThat(rows("sec-1")).isZero();
    }

    @Test
    void shouldReturn401ForOldTimestampEvenWithValidSignature() throws Exception {
        String oldTimestamp = String.valueOf(Instant.now().minusSeconds(3_600).getEpochSecond());

        mockMvc.perform(WebhookRequests.signedPost(URL, BODY, oldTimestamp))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAcceptValidlySignedRequestAndLetControllerReadTheBody() throws Exception {
        mockMvc.perform(WebhookRequests.signedPost(URL, """
                        {"eventId":"sec-ok","amount":10.00,"currency":"BRL"}"""))
                .andExpect(status().isCreated());
        assertThat(rows("sec-ok")).isEqualTo(1);
    }

    @Test
    void shouldKeepHealthOpenAndProtectOtherActuatorEndpoints() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").with(httpBasic("ops", "ops-local")))
                .andExpect(status().isOk());
    }

    @Test
    void shouldDenyUnknownPathsByDefault() throws Exception {
        int httpStatus = mockMvc.perform(get("/qualquer-coisa")).andReturn().getResponse().getStatus();

        assertThat(httpStatus).isIn(401, 403);
    }
}
```

**O que está acontecendo**

- **Cada cenário de ataque tem o seu teste**: sem assinatura, assinatura errada, corpo adulterado depois de assinar, replay com timestamp velho. Se alguém "simplificar" o filtro e abrir uma brecha, o teste correspondente falha.
- **Corpo adulterado**: pegamos a assinatura de um corpo e a usamos com **outro** corpo. É exatamente o que um atacante tentaria. (`WebhookRequests.signature(...)` expõe só o cálculo da assinatura, para o teste montar a requisição adulterada à mão.)
- **O teste de assinatura válida prova que o corpo continua legível pelo controller** (o `CachedBodyHttpServletRequest` funciona).
- **`/actuator/prometheus` responde 401 sem credencial e 200 com `httpBasic("ops", "ops-local")`**: usuário e senha padrão de desenvolvimento.
- **O último teste verifica o "negar por padrão"** (401 ou 403 conforme a cadeia responde a anônimos).

---

### PH-8.7 — Métricas de negócio (decorator) e correlation id

<!-- file: src/main/java/com/v1/paymenthub/config/observability/MetricsReceivePaymentUseCase.java -->
```java
package com.v1.paymenthub.config.observability;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.domain.exception.DomainException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.util.Locale;

public class MetricsReceivePaymentUseCase implements ReceivePaymentUseCase {

    private final ReceivePaymentUseCase delegate;
    private final MeterRegistry registry;

    public MetricsReceivePaymentUseCase(ReceivePaymentUseCase delegate, MeterRegistry registry) {
        this.delegate = delegate;
        this.registry = registry;
    }

    @Override
    public ReceivePaymentResult execute(ReceivePaymentCommand command) {
        Timer.Sample sample = Timer.start(registry);
        String outcome = "error";
        try {
            ReceivePaymentResult result = delegate.execute(command);
            outcome = result.duplicate() ? "duplicate" : result.status().name().toLowerCase(Locale.ROOT);
            return result;
        } catch (DomainException e) {
            outcome = "rejected";
            throw e;
        } finally {
            sample.stop(Timer.builder("paymenthub.payments.receive")
                    .description("Time to process a payment event")
                    .tag("provider", command.provider())
                    .tag("outcome", outcome)
                    .register(registry));
            registry.counter("paymenthub.payments.received",
                    "provider", command.provider(), "outcome", outcome).increment();
        }
    }
}
```

Ligue o decorator na `UseCaseConfig` (PH-3):

```java
    @Bean
    ReceivePaymentUseCase receivePaymentUseCase(PaymentRepository repository,
                                                PaymentEventPublisher publisher,
                                                PaymentReviewPolicy reviewPolicy,
                                                Clock clock,
                                                MeterRegistry meterRegistry) {
        ReceivePaymentUseCase core = new ReceivePaymentService(repository, publisher, reviewPolicy, clock);
        return new MetricsReceivePaymentUseCase(core, meterRegistry);
    }
```

<!-- file: src/main/java/com/v1/paymenthub/adapter/in/web/CorrelationIdFilter.java -->
```java
package com.v1.paymenthub.adapter.in.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(HEADER);
        String correlationId = isAcceptable(incoming) ? incoming : UUID.randomUUID().toString();
        MDC.put(MDC_KEY, correlationId);
        response.setHeader(HEADER, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    private static boolean isAcceptable(String value) {
        return value != null && value.matches("[A-Za-z0-9._-]{1,64}");
    }
}
```

Teste do decorator (sem Spring):

<!-- file: src/test/java/com/v1/paymenthub/config/observability/MetricsReceivePaymentUseCaseTest.java -->
```java
package com.v1.paymenthub.config.observability;

import com.v1.paymenthub.application.port.in.ReceivePaymentCommand;
import com.v1.paymenthub.application.port.in.ReceivePaymentResult;
import com.v1.paymenthub.application.port.in.ReceivePaymentUseCase;
import com.v1.paymenthub.domain.exception.InvalidPaymentException;
import com.v1.paymenthub.domain.model.PaymentId;
import com.v1.paymenthub.domain.model.PaymentStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetricsReceivePaymentUseCaseTest {

    private static final ReceivePaymentCommand COMMAND =
            new ReceivePaymentCommand("provider-a", "evt-1", new BigDecimal("10.00"), "BRL");

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private double count(String outcome) {
        var counter = registry.find("paymenthub.payments.received")
                .tags("provider", "provider-a", "outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    @Test
    void shouldCountNewPaymentsByStatus() {
        ReceivePaymentUseCase delegate = c -> new ReceivePaymentResult(PaymentId.newId(), PaymentStatus.CONFIRMED, false);

        new MetricsReceivePaymentUseCase(delegate, registry).execute(COMMAND);

        assertThat(count("confirmed")).isEqualTo(1);
        assertThat(registry.find("paymenthub.payments.receive").timer()).isNotNull();
    }

    @Test
    void shouldCountDuplicatesSeparately() {
        ReceivePaymentUseCase delegate = c -> new ReceivePaymentResult(PaymentId.newId(), PaymentStatus.CONFIRMED, true);

        new MetricsReceivePaymentUseCase(delegate, registry).execute(COMMAND);

        assertThat(count("duplicate")).isEqualTo(1);
        assertThat(count("confirmed")).isZero();
    }

    @Test
    void shouldCountRejectedAndRethrowDomainErrors() {
        ReceivePaymentUseCase delegate = c -> {
            throw new InvalidPaymentException("bad");
        };

        assertThatThrownBy(() -> new MetricsReceivePaymentUseCase(delegate, registry).execute(COMMAND))
                .isInstanceOf(InvalidPaymentException.class);
        assertThat(count("rejected")).isEqualTo(1);
    }

    @Test
    void shouldCountUnexpectedFailuresAsError() {
        ReceivePaymentUseCase delegate = c -> {
            throw new IllegalStateException("db down");
        };

        assertThatThrownBy(() -> new MetricsReceivePaymentUseCase(delegate, registry).execute(COMMAND))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count("error")).isEqualTo(1);
    }
}
```

**O que está acontecendo**

- **Decorator**: uma classe que implementa a **mesma interface** que o objeto original, o embrulha e acrescenta comportamento ao redor. O core não sabe de métricas; a configuração monta `Metrics(Service)`. Na PH-9 entra mais uma camada (transação), sem mudar quem chama.
- **`Timer.Sample`** marca o início e `stop(...)` mede a duração, registrando-a com as tags já conhecidas no fim (`outcome` só é sabido depois de executar).
- **`outcome` com poucos valores** (`confirmed`, `under_review`, `duplicate`, `rejected`, `error`): é o que permite perguntar ao Grafana "quantos foram para revisão?". Nunca use `externalId` ou `paymentId` como tag: cada valor novo cria uma série nova (explosão de cardinalidade).
- **Rejeitado ≠ erro**: pagamento inválido (`DomainException`) é comportamento esperado do sistema; falha de infraestrutura é `error`. Alertas são sobre `error`.
- **`finally`** garante a métrica em qualquer saída (sucesso, regra violada, falha inesperada).
- **`CorrelationIdFilter`**: coloca um id no **MDC** (mapa de contexto do SLF4J por thread). O padrão de log da PH-8.1 imprime esse valor em toda linha. Aceitamos o id enviado pelo cliente **só se tiver formato seguro** (evita injeção de quebra de linha nos logs), senão geramos um UUID. Este filtro **é** `@Component` de propósito: ele não faz parte da cadeia do Spring Security.
- **Limitação**: o MDC é por thread. As rotas Camel e `@Scheduled` rodam em outras threads e não herdam o id; para isso, use tracing distribuído (passo opcional abaixo).

---

### PH-8.8 — Prometheus e Grafana locais

Acrescente ao `docker-compose.yml` em `services:` (e `grafana-data` em `volumes:`):

```yaml
  prometheus:
    image: prom/prometheus:latest
    container_name: payment-hub-prometheus
    profiles: ["observability"]
    ports:
      - "9090:9090"
    volumes:
      - ./observability/prometheus.yml:/etc/prometheus/prometheus.yml:ro
    extra_hosts:
      - "host.docker.internal:host-gateway"

  grafana:
    image: grafana/grafana:latest
    container_name: payment-hub-grafana
    profiles: ["observability"]
    ports:
      - "3000:3000"
    environment:
      GF_SECURITY_ADMIN_USER: admin
      GF_SECURITY_ADMIN_PASSWORD: ${GRAFANA_PASSWORD:-admin}
    volumes:
      - grafana-data:/var/lib/grafana
      - ./observability/grafana/provisioning:/etc/grafana/provisioning:ro
    depends_on:
      - prometheus
```

<!-- file: observability/prometheus.yml -->
```yaml
global:
  scrape_interval: 15s

scrape_configs:
  - job_name: payment-hub
    metrics_path: /actuator/prometheus
    basic_auth:
      username: ops
      password: ops-local
    static_configs:
      - targets: ["host.docker.internal:8080"]
```

<!-- file: observability/grafana/provisioning/datasources/prometheus.yml -->
```yaml
apiVersion: 1
datasources:
  - name: Prometheus
    type: prometheus
    access: proxy
    url: http://prometheus:9090
    isDefault: true
```

```bash
docker compose --profile observability up -d
mvn spring-boot:run           # aplicação na máquina (porta 8080)
# Prometheus: http://localhost:9090/targets  (o alvo payment-hub deve estar UP)
# Grafana:    http://localhost:3000          (admin / admin)
```

Consultas para o primeiro painel (Grafana > Explore ou Dashboards > New):

| Painel | Consulta (PromQL) |
|---|---|
| Pagamentos por resultado, por segundo | `sum by (outcome) (rate(paymenthub_payments_received_total[5m]))` |
| Taxa de erro | `sum(rate(paymenthub_payments_received_total{outcome="error"}[5m]))` |
| Latência p95 | `histogram_quantile(0.95, sum by (le) (rate(paymenthub_payments_receive_seconds_bucket[5m])))` |
| Heap da JVM | `jvm_memory_used_bytes{area="heap"}` |

Para o painel de JVM pronto, em **Dashboards > New > Import** use o dashboard comunitário "JVM (Micrometer)" (ID **4701**, a confirmar no site do Grafana).

**O que está acontecendo**

- **O Prometheus *puxa* as métricas** (*scrape*): a cada 15 s ele chama `/actuator/prometheus` da aplicação. A aplicação só expõe.
- **`basic_auth` no scrape**: o endpoint exige o usuário `OPS` (PH-8.4). Em produção, o segredo do Prometheus não fica em arquivo versionado.
- **`host.docker.internal:host-gateway`**: no Linux, o container não enxerga a máquina hospedeira por esse nome por padrão. Esta linha o habilita.
- **Nome da métrica muda**: o contador `paymenthub.payments.received` vira `paymenthub_payments_received_total` no Prometheus (pontos viram `_`, contadores ganham `_total`, timers ganham `_seconds`).
- **`rate(...[5m])`** calcula a taxa por segundo numa janela de 5 min. Contadores só **crescem**; o que interessa é a taxa.
- **Provisionamento do Grafana por arquivo**: o datasource nasce pronto, e o ambiente é reproduzível (nada de configurar na mão).
- **Imagens `latest`**: para estudo. Fixe versões em ambiente sério.
- **Métricas das rotas Camel**: abra `/actuator/metrics` (autenticado) e procure os nomes que começam com `camel`; as métricas reais dependem das opções ativadas em `camel.metrics.*`.

---

### PH-8.9 — (Opcional) Tracing distribuído

Para seguir **uma** requisição pelo webhook, o core, o banco e o RabbitMQ, use o Micrometer Tracing com OpenTelemetry. No Boot 4 há o starter `spring-boot-starter-opentelemetry`; o Camel tem o `camel-micrometer-observability-starter`, que se ativa com a anotação `@CamelMicrometerObservability` na classe principal. Um Jaeger local (`jaegertracing/all-in-one`) recebe os traços por OTLP.

Os nomes exatos das propriedades de exportação mudaram entre versões do Boot. **A confirmar** na documentação do Boot 4.1 (seção *Observability > Tracing*) antes de implementar. O ganho: o `traceId` entra no log automaticamente e o `X-Correlation-Id` pode ser substituído por ele.

---

## 8. Definition of Done

- [ ] `mvn verify` verde, incluindo `HmacSignatureVerifierTest`, `WebhookSecurityIT` e `MetricsReceivePaymentUseCaseTest`
- [ ] Webhook sem assinatura: **401**. Webhook assinado: **201**
- [ ] `/actuator/prometheus` pede senha e mostra `paymenthub_payments_received_total` depois de uma chamada
- [ ] Prometheus mostra o alvo `payment-hub` como **UP**; uma consulta do painel retorna dados
- [ ] Log mostra `[corr=...]` e a resposta devolve `X-Correlation-Id`
- [ ] Nenhum segredo real no repositório (`git grep -i "secret"` só encontra os padrões de dev)
- [ ] `ArchitectureTest` continua verde (o core não importa Micrometer nem Spring Security)
- [ ] Commit: `feat(security): hmac webhook signature, secured actuator and metrics`
- [ ] Você consegue explicar por que um replay de requisição antiga falha mesmo com assinatura válida

## 9. Glossário desta story

| Conceito | Onde apareceu |
|---|---|
| HMAC, segredo compartilhado, assinatura | `HmacSignatureVerifier` |
| Comparação em tempo constante, *timing attack* | `MessageDigest.isEqual` |
| Replay e janela de tempo | timestamp assinado |
| `Filter`, `OncePerRequestFilter`, `HttpServletRequestWrapper` | filtro de assinatura |
| `SecurityFilterChain` (DSL de lambdas), `denyAll` | `SecurityConfig` |
| CSRF e por que desligar em API de máquina | `csrf.disable()` |
| `PasswordEncoder` delegante | senha do usuário `OPS` |
| Micrometer: `MeterRegistry`, `Counter`, `Timer`, tags | decorator |
| Cardinalidade de métricas | tags `provider` e `outcome` |
| MDC e correlation id | `CorrelationIdFilter` |
| Prometheus (scrape), PromQL, Grafana (provisionamento) | `observability/` |
| Decorator pattern | `MetricsReceivePaymentUseCase` |

## 10. Armadilhas comuns

1. **Segredo padrão `dev-only-change-me` indo para produção**: qualquer um que leia este repositório consegue assinar. Em produção, **defina `PROVIDER_A_WEBHOOK_SECRET`**. Como exercício, faça a aplicação **falhar na partida** quando o perfil `prod` estiver ativo e o segredo for o padrão.
2. **Assinar o JSON reserializado**: a assinatura é dos **bytes exatos** recebidos. Qualquer reformatação (espaços, ordem de campos) invalida.
3. **Comparar assinatura com `equals`**: abre a porta para *timing attack*. Use `MessageDigest.isEqual`.
4. **Filtro registrado duas vezes**: um `Filter` que é bean entra na cadeia do servlet **e** na do Spring Security. Aqui o filtro de assinatura não é bean.
5. **Corpo vazio no controller**: esqueceu de repassar o `CachedBodyHttpServletRequest` ao `chain.doFilter`.
6. **Desligar CSRF "porque deu 403"** em endpoint que usa sessão/cookie: CSRF só se desliga em API **sem sessão**. O webhook é assim; páginas com login não são.
7. **`/actuator/**` aberto**: `heapdump` e variáveis de ambiente vazam segredo. Mantenha `hasRole("OPS")` e exponha só o necessário (`management.endpoints.web.exposure.include`).
8. **Tag de métrica com valor ilimitado** (`externalId`, `paymentId`, e-mail): derruba o Prometheus.
9. **Logar corpo, assinatura ou segredo**: o log vira vazamento.
10. **Confiar no `X-Correlation-Id` do cliente sem validar**: permite injetar quebras de linha e falsificar entradas de log. Aqui só aceitamos `[A-Za-z0-9._-]{1,64}`.
11. **Esperar que o MDC chegue às rotas Camel**: o MDC é por thread. Para correlacionar tudo, use tracing (passo opcional).
12. **Esquecer `@Import(SecurityConfig)` nos testes de fatia**: você recebe 401/403 e acha que o controller quebrou.

## 11. Próxima story

**PH-9 — Outbox pattern:** acabar com o buraco "salvou no banco mas não publicou". O pagamento e o evento a publicar passam a ser gravados **na mesma transação**; um *relay* em segundo plano publica os eventos pendentes no RabbitMQ com tentativas e controle de falha.
