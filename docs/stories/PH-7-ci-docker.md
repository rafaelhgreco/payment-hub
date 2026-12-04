# PH-7 — CI com GitHub Actions e Dockerfile

[← Índice das stories](README.md) · [Anterior: PH-6](PH-6-qualidade.md) · [Próxima: PH-8](PH-8-seguranca-observabilidade.md)

| Campo | Valor |
|---|---|
| Tipo | Story |
| Épico | PH — Hub de integração de pagamentos |
| Prioridade | Média |
| Estimativa | 4 a 6 horas |
| Pré-requisito | PH-6 concluída |
| Labels | `ci` `github-actions` `docker` `ghcr` `devops` |

## 1. Contexto

Hoje, "funciona na minha máquina" é a única garantia. Com CI, **todo push e toda PR** passam pelo mesmo portão (`mvn verify`: formatação, arquitetura, testes, cobertura) numa máquina limpa. A imagem Docker passa a ser o artefato de entrega: o mesmo binário que rodou nos testes é o que vai para qualquer ambiente.

## 2. Objetivo

1. Workflow do GitHub Actions rodando `mvn -B verify` (incluindo os `*IT` com Testcontainers) em push e PR.
2. Relatórios de cobertura e de testes publicados como artefatos do workflow.
3. `Dockerfile` multi-stage, imagem final enxuta rodando como usuário não-root.
4. Na `master`, imagem publicada no GitHub Container Registry (GHCR).
5. Serviço `app` opcional no `docker-compose.yml` para rodar a imagem localmente.
6. Dependabot mantendo dependências e *actions* atualizadas.

## 3. Fora de escopo

- Deploy em nuvem ou Kubernetes.
- Assinatura de imagem e SBOM (ficam como evolução).
- SonarQube no CI (o local não é alcançável pelo GitHub; veja nota na subtask PH-7.3).

## 4. Decisões de design

| Decisão | Motivo |
|---|---|
| Um job `build` que roda `mvn verify` e um job `docker` que só roda se `build` passar | Nunca publicar imagem de código que não passou nos testes |
| Runner `ubuntu-latest` | Já tem Docker, necessário para o Testcontainers |
| `actions/setup-java` com `cache: maven` | Evita baixar o mundo a cada execução |
| `permissions` mínimas e por job | Princípio do menor privilégio: o job de build só lê o repositório |
| `concurrency` com cancelamento | Um push novo cancela a execução velha da mesma branch |
| Imagem publicada **só** em push na `master` | PR de fork não recebe credencial de publicação |
| Build multi-stage: Maven/JDK só no estágio de build | A imagem final só tem JRE + jar |
| Usuário não-root na imagem | Um processo comprometido não vira root no container |
| Build da imagem com `-DskipTests` e sem Spotless/JaCoCo | Testes e formatação já rodaram no job `build`. A imagem só empacota |
| `.dockerignore` | Contexto de build pequeno e **sem `.env`** |
| Versão = SHA do commit | Rastreabilidade: da imagem em execução ao commit exato |

## 5. Critérios de aceite

```gherkin
Cenário: PR dispara o pipeline
  Quando abro uma PR
  Então o workflow roda mvn verify e reporta o status na PR

Cenário: Quebra de regra falha o pipeline
  Dado um commit que viola o ArchitectureTest ou a formatação
  Então o job build falha e nada é publicado

Cenário: Relatórios disponíveis
  Então o relatório do JaCoCo fica como artefato do workflow
  E os relatórios do Surefire/Failsafe ficam disponíveis quando há falha

Cenário: Imagem publicada
  Dado um push na master com build verde
  Então a imagem ghcr.io/rafaelhgreco/payment-hub é publicada com as tags do SHA e latest

Cenário: Imagem enxuta e segura
  Então a imagem roda como usuário não-root, sem Maven nem JDK completo

Cenário: Rodar localmente
  Quando docker compose --profile app up -d --build
  Então a aplicação responde em /actuator/health
```

## 6. Mapa: pipeline

```mermaid
flowchart LR
    DEV["git push / PR"] --> GH["GitHub Actions"]
    GH --> B["job build<br/>checkout, JDK 21, cache Maven<br/>mvn -B verify"]
    B -->|"artefatos"| ART["jacoco-report<br/>test-reports (se falhar)"]
    B -->|"verde + push na master"| D["job docker<br/>buildx, login GHCR<br/>build e push"]
    D --> IMG[("ghcr.io/rafaelhgreco/payment-hub<br/>tags: sha-..., latest")]
    IMG --> RUN["docker run / compose / futuro deploy"]

    classDef gate fill:#fff7e0,stroke:#b7791f,color:#111;
    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class B,D gate;
    class IMG,ART infra;
```

### Estágios do Dockerfile

```mermaid
flowchart LR
    subgraph build["estágio build: maven + JDK 21"]
        P["COPY pom.xml e src"] --> M["mvn package -DskipTests"]
        M --> J["app.jar"]
    end
    subgraph runtime["estágio runtime: JRE 21"]
        U["usuário não-root"] --> R["java -jar app.jar"]
    end
    J -->|"COPY --from=build"| R
```

## 7. Subtasks

### PH-7.1 — Workflow de CI

<!-- file: .github/workflows/ci.yml -->
```yaml
name: CI

on:
  push:
    branches: [master]
  pull_request:

permissions:
  contents: read

concurrency:
  group: ci-${{ github.ref }}
  cancel-in-progress: true

jobs:
  build:
    runs-on: ubuntu-latest
    timeout-minutes: 25
    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Set up JDK 21
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "21"
          cache: maven

      - name: Build and verify
        run: mvn -B -ntp verify

      - name: Upload coverage report
        if: always()
        uses: actions/upload-artifact@v4
        with:
          name: jacoco-report
          path: target/site/jacoco
          if-no-files-found: ignore

      - name: Upload test reports (on failure)
        if: failure()
        uses: actions/upload-artifact@v4
        with:
          name: test-reports
          path: |
            target/surefire-reports
            target/failsafe-reports
          if-no-files-found: ignore

  docker:
    needs: build
    if: github.event_name == 'push' && github.ref == 'refs/heads/master'
    runs-on: ubuntu-latest
    timeout-minutes: 20
    permissions:
      contents: read
      packages: write
    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Set up Docker Buildx
        uses: docker/setup-buildx-action@v3

      - name: Log in to GHCR
        uses: docker/login-action@v3
        with:
          registry: ghcr.io
          username: ${{ github.actor }}
          password: ${{ secrets.GITHUB_TOKEN }}

      - name: Image metadata
        id: meta
        uses: docker/metadata-action@v5
        with:
          images: ghcr.io/${{ github.repository }}
          tags: |
            type=sha,format=long
            type=raw,value=latest

      - name: Build and push
        uses: docker/build-push-action@v6
        with:
          context: .
          push: true
          tags: ${{ steps.meta.outputs.tags }}
          labels: ${{ steps.meta.outputs.labels }}
          cache-from: type=gha
          cache-to: type=gha,mode=max
```

**O que está acontecendo**

- **`on`**: roda em push na `master` e em **qualquer** PR.
- **`permissions: contents: read`** no topo: o `GITHUB_TOKEN` só lê. O job `docker` pede **a mais** `packages: write` e só ele.
- **`concurrency` + `cancel-in-progress`**: se você der dois pushes seguidos, a primeira execução é cancelada.
- **`cache: maven`** no `setup-java` guarda o `~/.m2` entre execuções (chave é o hash do `pom.xml`).
- **`mvn -B -ntp verify`**: `-B` (*batch*, sem cores nem progresso interativo) e `-ntp` (*no transfer progress*, sem a barra de download) deixam o log legível.
- **`if: always()` / `if: failure()`**: o relatório de cobertura sobe sempre; os relatórios de teste só quando falha (para você investigar).
- **`needs: build`** e o `if` do job `docker`: só publica na `master`, depois de um build verde.
- **`secrets.GITHUB_TOKEN`**: token temporário criado pelo próprio GitHub a cada execução. Você não cria nem guarda nada.
- **Versões das *actions*** (`@v4`, `@v3`, `@v5`, `@v6`): funcionam hoje, mas há versões mais novas. Confirme no GitHub Marketplace. Em ambiente corporativo, fixe por **SHA do commit** da action (proteção contra *supply chain*). O Dependabot (PH-7.5) mantém isso atualizado.
- **Testcontainers no runner**: o `ubuntu-latest` já traz Docker, então os `*IT` rodam sem configuração extra.

---

### PH-7.2 — Dockerfile multi-stage

<!-- file: Dockerfile -->
```dockerfile
# syntax=docker/dockerfile:1

# ---------- estágio 1: build ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml ./
COPY src ./src

# Testes, formatação e cobertura já rodaram no job "build" do CI.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp -DskipTests -Dspotless.check.skip=true -Djacoco.skip=true package \
 && mv target/*.jar /workspace/app.jar

# ---------- estágio 2: runtime ----------
FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app

RUN groupadd --system app && useradd --system --gid app --no-create-home app

COPY --from=build /workspace/app.jar /app/app.jar

USER app
EXPOSE 8080

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
```

<!-- file: .dockerignore -->
```
target
.git
.github
.idea
*.iml
.env
.env.*
!.env.example
*.md
```

**O que está acontecendo**

- **Multi-stage**: o primeiro estágio (`build`) tem Maven e o JDK completo (~500 MB); o segundo (`runtime`) copia **só o jar** para uma imagem com JRE. O resultado final é bem menor e tem menos superfície de ataque.
- **`COPY pom.xml` antes de `src`**: o Docker guarda cada instrução em cache. Se só o código mudou, as camadas anteriores são reaproveitadas.
- **`--mount=type=cache,target=/root/.m2`**: cache do repositório Maven entre *builds* (precisa do BuildKit, padrão atual).
- **`-Dspotless.check.skip=true -Djacoco.skip=true`**: o `package` passaria por esses plugins (Spotless no `validate`, o agente do JaCoCo no `prepare-agent`). Aqui só queremos empacotar.
- **`mv target/*.jar app.jar`**: dá nome fixo ao artefato (o nome real tem a versão).
- **Usuário `app` não-root**: o processo não tem privilégios dentro do container.
- **`MaxRAMPercentage=75`**: o JVM respeita o limite de memória do container (70 a 75% para heap deixa espaço para o resto).
- **`.dockerignore` bloqueia o `.env`**: sem isso, a senha iria para dentro da imagem.
- **Construir e testar localmente**:

```bash
docker build -t payment-hub:local .
docker images payment-hub:local          # confira o tamanho
docker run --rm payment-hub:local id     # deve mostrar uid de "app", não root
```

**Variante com camadas (opcional, para estudo; a confirmar no Boot 4.1):** o Spring Boot consegue extrair o jar em camadas (dependências, loader, aplicação) para melhorar o cache de imagem. O comando documentado desde o Boot 3.3 é `java -Djarmode=tools -jar app.jar extract --layers --destination extracted`. Confirme na documentação do Boot 4.1 antes de adotar e meça o ganho; para este projeto o `java -jar` simples já basta.

---

### PH-7.3 — Rodar a imagem com o Docker Compose

Acrescente ao `docker-compose.yml`, dentro de `services:` (ajuste os nomes `postgres` e `rabbitmq` para os **nomes de serviço** do seu arquivo, que são diferentes dos `container_name`):

```yaml
  app:
    build: .
    container_name: payment-hub-app
    profiles: ["app"]
    depends_on:
      - postgres
      - rabbitmq
    ports:
      - "8080:8080"
    environment:
      SPRING_DOCKER_COMPOSE_ENABLED: "false"
      SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/${POSTGRES_DB}
      SPRING_DATASOURCE_USERNAME: ${POSTGRES_USER}
      SPRING_DATASOURCE_PASSWORD: ${POSTGRES_PASSWORD}
      SPRING_RABBITMQ_HOST: rabbitmq
      SPRING_RABBITMQ_USERNAME: ${RABBITMQ_USER}
      SPRING_RABBITMQ_PASSWORD: ${RABBITMQ_PASSWORD}
```

```bash
docker compose --profile app up -d --build
curl -s http://localhost:8080/actuator/health
docker compose --profile app logs -f app
```

**O que está acontecendo**

- **Dentro da rede do Compose, o host é o nome do serviço** (`postgres`, `rabbitmq`), não `localhost`. `localhost` dentro do container é o próprio container.
- **`SPRING_DOCKER_COMPOSE_ENABLED=false`**: o `spring-boot-docker-compose` serve ao desenvolvimento na máquina; dentro do container ele tentaria subir o Compose e falharia.
- **Variáveis `SPRING_*`**: o Spring converte `SPRING_DATASOURCE_URL` em `spring.datasource.url` (*relaxed binding*). Configuração por variável de ambiente é como as imagens são parametrizadas por ambiente.
- **`depends_on` só ordena a partida**, não espera o serviço estar pronto. Na primeira subida a aplicação pode falhar e reiniciar até o Postgres aceitar conexões. Um `healthcheck` nos serviços de infra com `condition: service_healthy` resolve (exercício).
- **Nota sobre o SonarQube no CI**: o SonarQube local não é acessível pelos *runners* do GitHub. Para análise em PR, o caminho gratuito é o SonarQube Cloud (projetos públicos). Fica como evolução.

---

### PH-7.4 — Badge e proteção da branch

Acrescente ao topo do [`README.md`](../../README.md):

```markdown
[![CI](https://github.com/rafaelhgreco/payment-hub/actions/workflows/ci.yml/badge.svg)](https://github.com/rafaelhgreco/payment-hub/actions/workflows/ci.yml)
```

No GitHub: **Settings > Branches > Add branch protection rule** para `master`:

- Require a pull request before merging
- Require status checks to pass: selecione **`build`**
- (Opcional) Require branches to be up to date

**O que está acontecendo**

- **O status check `build` só aparece na lista depois da primeira execução do workflow.**
- **Proteger a `master`** transforma o pipeline em portão de verdade: ninguém (nem você) integra código que reprova o `verify`.
- **Mesmo estudando sozinho, trabalhe por PR.** O fluxo (branch, PR, CI verde, merge) é o que se faz no trabalho.

---

### PH-7.5 — Dependabot

<!-- file: .github/dependabot.yml -->
```yaml
version: 2
updates:
  - package-ecosystem: maven
    directory: "/"
    schedule:
      interval: weekly
    open-pull-requests-limit: 5
  - package-ecosystem: github-actions
    directory: "/"
    schedule:
      interval: weekly
  - package-ecosystem: docker
    directory: "/"
    schedule:
      interval: weekly
```

**O que está acontecendo**

- O Dependabot abre PRs semanais para atualizar dependências Maven, *actions* e imagens base do Dockerfile. Cada PR passa pelo seu CI, então o `verify` diz se a atualização quebrou algo.
- **Cuidado com atualizações grandes em conjunto** (Spring Boot e Camel têm versões acopladas): atualize o Boot e o `camel-spring-boot-bom` **juntos**, numa PR sua, conferindo a compatibilidade na documentação do Camel.

---

## 8. Definition of Done

- [ ] Workflow verde em PR e em push na `master`
- [ ] Relatório do JaCoCo baixável na aba de artefatos
- [ ] Imagem em `ghcr.io/rafaelhgreco/payment-hub` com as tags do SHA e `latest`
- [ ] `docker run --rm payment-hub:local id` mostra usuário não-root
- [ ] `docker compose --profile app up -d --build` sobe e `/actuator/health` responde
- [ ] `.env` não está na imagem (`docker run --rm --entrypoint ls payment-hub:local -la /app` mostra só o jar)
- [ ] Branch `master` protegida com o check `build`
- [ ] Commit: `ci: github actions pipeline and multi-stage dockerfile`
- [ ] Você consegue explicar por que o job `docker` depende do job `build`

## 9. Glossário desta story

| Conceito | Onde apareceu |
|---|---|
| Workflow, job, step, runner | `ci.yml` |
| Cache de dependências | `setup-java cache: maven` |
| Artefato de workflow | `upload-artifact` |
| `GITHUB_TOKEN` e `permissions` | menor privilégio |
| Registro de contêiner (GHCR) | publicação da imagem |
| Multi-stage build e cache de camadas | `Dockerfile` |
| Usuário não-root | `USER app` |
| `.dockerignore` | contexto sem segredo |
| Relaxed binding (`SPRING_*`) | variáveis do serviço `app` |
| Proteção de branch | regra no GitHub |

## 10. Armadilhas comuns

1. **Testcontainers falhando no CI** com "Could not find a valid Docker environment": o runner não tem Docker (imagem errada). No `ubuntu-latest` funciona.
2. **Segredo no workflow ou na imagem**: nunca coloque senha no YAML, no Dockerfile nem no `.env` copiado. Use `secrets.*` e variáveis de ambiente em tempo de execução.
3. **Publicar imagem a partir de PR de fork**: o `if` do job `docker` restringe ao push na `master`.
4. **Imagem enorme**: esqueceu o multi-stage, ou copiou o `target/` inteiro.
5. **Container rodando como root**: sem `USER`, o padrão é root.
6. **`localhost` no `docker-compose`**: dentro do container, `localhost` não é o Postgres. Use o nome do serviço.
7. **`spring-boot-docker-compose` ativo dentro do container**: erro estranho de "docker compose not found". Desligue com `SPRING_DOCKER_COMPOSE_ENABLED=false`.
8. **`latest` em produção**: serve para estudo. Em produção, implante pela tag imutável do SHA.
9. **Imagem com versões flutuantes** (`maven:3.9-...`, `eclipse-temurin:21-jre`): reprodutibilidade parcial. Para fixar de vez, use o *digest* (`@sha256:...`), que o Dependabot também atualiza.
10. **Cache do Maven corrompido no CI**: apague o cache em *Actions > Caches* e rode de novo.

## 11. Próxima story

**PH-8 — Segurança e observabilidade:** autenticar o webhook do Provedor A com assinatura HMAC (com janela de tempo), proteger os endpoints do Actuator com Spring Security, e expor métricas (Micrometer + Prometheus), logs com correlação e um painel no Grafana.
