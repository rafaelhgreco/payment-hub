# PH-6 — Qualidade: ArchUnit, JaCoCo, Spotless e SonarQube

[← Índice das stories](README.md) · [Anterior: PH-5](PH-5-provedores-b-c.md) · [Próxima: PH-7](PH-7-ci-docker.md)

| Campo | Valor |
|---|---|
| Tipo | Story |
| Épico | PH — Hub de integração de pagamentos |
| Prioridade | Média |
| Estimativa | 4 a 6 horas |
| Pré-requisito | PH-5 concluída |
| Labels | `quality` `archunit` `jacoco` `spotless` `sonarqube` `failsafe` |

## 1. Contexto

Até aqui a qualidade dependia da sua disciplina: "o domínio não importa Spring", "dinheiro não é `double`", "`Instant.now()` não vale". Disciplina falha em dia ruim. Esta story transforma essas regras em **portões automáticos**: se alguém (inclusive você, às 23h) quebrar uma regra, o `mvn verify` falha.

Os quatro portões:

| Portão | Pergunta que responde |
|---|---|
| **ArchUnit** | A arquitetura hexagonal está sendo respeitada? |
| **JaCoCo** | Quanto do código os testes exercitam? E existe um mínimo? |
| **Spotless** | O código está formatado de forma consistente? |
| **SonarQube** | Há bugs, vulnerabilidades, *code smells* ou duplicação? |

Também separamos **testes unitários** (`*Test`, rápidos, sem Docker) de **testes de integração** (`*IT`, com containers).

## 2. Objetivo

1. Testes de arquitetura que falham o build ao violar a regra de dependência e convenções.
2. Cobertura medida por JaCoCo, com **mínimo** exigido no `verify`.
3. Formatação verificada por Spotless (e corrigida com um comando).
4. `*Test` rodando no Surefire e `*IT` no Failsafe.
5. Análise no SonarQube local com cobertura importada.

## 3. Fora de escopo

- Rodar tudo isso no GitHub Actions (PH-7).
- Teste de mutação (PIT). Fica como exercício.
- Regras de segurança de dependências (PH-7 e PH-8).

## 4. Decisões de design

| Decisão | Motivo |
|---|---|
| ArchUnit **núcleo** (`com.tngtech.archunit:archunit`) chamando `rule.check(...)` dentro de um `@Test` normal | Não depende do motor de teste do ArchUnit para JUnit 5/6. Funciona com o JUnit do Boot 4 sem surpresa |
| Substitui o `HexagonalArchitectureTest` opcional da PH-1.11 | Um só lugar para as regras |
| Regra "sem `Instant.now()` no core" | Fecha, por teste, a decisão do `Clock` injetado |
| Regra "sem `double`/`float` no domínio" | Fecha a decisão do `Money` com `BigDecimal` |
| Failsafe para `*IT` | Surefire roda rápido e sempre; Failsafe roda os testes pesados na fase `integration-test` |
| JaCoCo: relatório em `post-integration-test`, verificação em `verify` | O relatório junta unitários **e** integração |
| Cobertura mínima de **linha 80%** e **branch 70%** no pacote todo | Meta realista para um projeto com muita borda. Sobe com o tempo |
| Excluir `*MapperImpl` e a classe principal da cobertura | Código gerado e sem lógica não deve puxar a nota |
| `lombok.addLombokGeneratedAnnotation = true` | JaCoCo ignora o código que o Lombok gera |
| Spotless com google-java-format no estilo AOSP (4 espaços) | Casa com o código das stories. `check` no `validate` falha cedo |
| SonarQube Community local (perfil `quality` do compose) | Você já tem a infraestrutura desde a PH-0 |

## 5. Critérios de aceite

```gherkin
Cenário: Domínio importa framework
  Dado uma classe em domain com import de org.springframework
  Quando mvn test roda
  Então ArchitectureTest falha apontando a classe

Cenário: Dependência invertida
  Dado uma classe de application que usa uma classe de adapter
  Então o teste de camadas falha

Cenário: Convenções de nome
  Então todo @RestController termina em Controller
  E toda @Entity está em adapter.out.persistence e termina em Entity

Cenário: Cobertura mínima
  Dado cobertura de linha abaixo de 80%
  Quando mvn verify roda
  Então o build falha na etapa jacoco:check

Cenário: Formatação
  Dado um arquivo fora do padrão
  Quando mvn verify roda
  Então o build falha com spotless:check
  E mvn spotless:apply corrige

Cenário: Separação de testes
  Então *Test roda no Surefire e *IT roda no Failsafe

Cenário: SonarQube
  Dado o SonarQube local no ar
  Quando rodo a análise
  Então o painel mostra cobertura e o quality gate
```

## 6. Mapa: o caminho do `mvn verify`

```mermaid
flowchart LR
    V["validate<br/>spotless:check"] --> C["compile<br/>Lombok + MapStruct"]
    C --> T["test<br/>Surefire: *Test<br/>(inclui ArchitectureTest)"]
    T --> P["package"]
    P --> I["integration-test<br/>Failsafe: *IT<br/>(Testcontainers)"]
    I --> R["post-integration-test<br/>jacoco:report"]
    R --> VF["verify<br/>failsafe:verify<br/>jacoco:check"]
    VF -.->|opcional| S["sonar:sonar<br/>(SonarQube local)"]

    classDef gate fill:#fff7e0,stroke:#b7791f,color:#111;
    class V,T,VF gate;
```

## 7. Subtasks

### PH-6.1 — ArchUnit: dependência e testes de arquitetura

No `pom.xml`, em `<properties>`:

```xml
<archunit.version>1.4.2</archunit.version>
```

> A `1.4.2` existe (abril de 2026). O repositório do ArchUnit já mostra a `1.5.x`; se usar uma mais nova, rode o `ArchitectureTest` e leia as notas de versão.

E em `<dependencies>`:

```xml
<dependency>
    <groupId>com.tngtech.archunit</groupId>
    <artifactId>archunit</artifactId>
    <version>${archunit.version}</version>
    <scope>test</scope>
</dependency>
```

Apague o `HexagonalArchitectureTest` da PH-1.11 (e a dependência `archunit-junit5`, se a adicionou) e crie:

<!-- file: src/test/java/com/v1/paymenthub/architecture/ArchitectureTest.java -->
```java
package com.v1.paymenthub.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.library.Architectures;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Arrays;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

class ArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("com.v1.paymenthub");

    private static final String[] FRAMEWORKS = {
            "org.springframework..", "jakarta..", "org.apache.camel..", "org.hibernate..",
            "tools.jackson..", "com.fasterxml.jackson..", "io.micrometer..", "org.mapstruct.."
    };

    private static String[] concat(String[] first, String... second) {
        return Stream.concat(Arrays.stream(first), Arrays.stream(second)).toArray(String[]::new);
    }

    @Test
    void domainShouldNotDependOnFrameworksOrOuterLayers() {
        noClasses().that().resideInAPackage("..domain..")
                .should().dependOnClassesThat()
                .resideInAnyPackage(concat(FRAMEWORKS, "..application..", "..adapter..", "..config.."))
                .check(CLASSES);
    }

    @Test
    void applicationShouldNotDependOnFrameworksOrAdapters() {
        noClasses().that().resideInAPackage("..application..")
                .should().dependOnClassesThat()
                .resideInAnyPackage(concat(FRAMEWORKS, "..adapter..", "..config.."))
                .check(CLASSES);
    }

    @Test
    void layersShouldRespectTheDependencyRule() {
        Architectures.layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("Domain").definedBy("..domain..")
                .layer("Application").definedBy("..application..")
                .layer("Adapters").definedBy("..adapter..")
                .layer("Config").definedBy("..config..")
                .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Adapters", "Config")
                .whereLayer("Application").mayOnlyBeAccessedByLayers("Adapters", "Config")
                .whereLayer("Adapters").mayOnlyBeAccessedByLayers("Config")
                .check(CLASSES);
    }

    @Test
    void inboundAndOutboundAdaptersShouldNotDependOnEachOther() {
        noClasses().that().resideInAPackage("..adapter.in..")
                .should().dependOnClassesThat().resideInAPackage("..adapter.out..")
                .check(CLASSES);
        noClasses().that().resideInAPackage("..adapter.out..")
                .should().dependOnClassesThat().resideInAPackage("..adapter.in..")
                .check(CLASSES);
    }

    @Test
    void portPackagesShouldOnlyHoldInterfacesRecordsAndExceptions() {
        classes().that().resideInAPackage("..application.port..")
                .should().beInterfaces()
                .orShould().beRecords()
                .orShould().beAssignableTo(Throwable.class)
                .check(CLASSES);
    }

    @Test
    void controllersAndEntitiesShouldFollowNamingAndPlacement() {
        classes().that().areAnnotatedWith(RestController.class)
                .should().haveSimpleNameEndingWith("Controller")
                .andShould().resideInAPackage("..adapter.in.web..")
                .check(CLASSES);
        classes().that().areAnnotatedWith(Entity.class)
                .should().haveSimpleNameEndingWith("Entity")
                .andShould().resideInAPackage("..adapter.out..")
                .check(CLASSES);
    }

    @Test
    void coreShouldNotReadTheClockDirectly() {
        noClasses().that().resideInAnyPackage("..domain..", "..application..")
                .should().callMethod(Instant.class, "now")
                .check(CLASSES);
    }

    @Test
    void domainShouldNotUseFloatingPointFields() {
        noFields().that().areDeclaredInClassesThat().resideInAPackage("..domain..")
                .should().haveRawType(double.class)
                .check(CLASSES);
        noFields().that().areDeclaredInClassesThat().resideInAPackage("..domain..")
                .should().haveRawType(float.class)
                .check(CLASSES);
    }

    @Test
    void generalCodingRules() {
        NO_CLASSES_SHOULD_USE_FIELD_INJECTION.check(CLASSES);
        NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS.check(CLASSES);
    }
}
```

**O que está acontecendo**

- **ArchUnit lê o bytecode** (`.class`) do projeto e deixa você escrever regras sobre dependências, nomes e anotações como se fossem testes. Ele não executa seu código.
- **`ImportOption.DoNotIncludeTests`**: analisa só o código de produção. Os testes têm licença para importar tudo.
- **`..domain..`**: `..` significa "qualquer quantidade de pacotes". Casa com `com.v1.paymenthub.domain.model`, `...domain.policy` etc.
- **Regra de camadas** (`layeredArchitecture`): resume a seta do hexágono em três linhas. `consideringOnlyDependenciesInLayers()` ignora dependências para classes fora das camadas (Java, bibliotecas).
- **Por que `config` pode ser acessada por todos?** Não declaramos restrição à camada `Config`: ela guarda constantes (`MessagingNames`) usadas pelos adaptadores. O que **não** pode é o core depender dela (as duas primeiras regras cobrem isso).
- **Por que duas chamadas `.check` separadas em vez de `orShould()` com `noClasses()`?** Combinar `noClasses()` com `or` é fonte clássica de confusão sobre o que é negado. Listas de pacotes em um só `resideInAnyPackage` e regras separadas dizem a mesma coisa sem ambiguidade.
- **`portPackagesShouldOnlyHoldInterfacesRecordsAndExceptions`**: nos pacotes de porta só cabem contratos (interface), dados (record) e exceções. Uma classe concreta ali é sinal de lógica no lugar errado.
- **`callMethod(Instant.class, "now")`**: proíbe `Instant.now()` no core. Quem precisa da hora recebe um `Clock`.
- **`haveRawType(double.class)`**: dinheiro (e qualquer outro campo do domínio) em ponto flutuante vira falha de build.
- **`.check(CLASSES)`** lança `AssertionError` com a lista exata de violações. Funciona dentro de um `@Test` comum.
- **`GeneralCodingRules`**: regras prontas do ArchUnit. Injeção em campo (`@Autowired` em campo) e `System.out` não entram no projeto.
- **Experimento obrigatório**: coloque `import org.springframework.stereotype.Service;` e `@Service` em `ReceivePaymentService`, rode `mvn test` e leia a mensagem. Depois desfaça.

---

### PH-6.2 — Separar unitários e integração (Failsafe)

No `pom.xml`, em `<build><plugins>`:

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-failsafe-plugin</artifactId>
    <executions>
        <execution>
            <goals>
                <goal>integration-test</goal>
                <goal>verify</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

(O parent do Spring Boot já gerencia a versão do plugin.)

**O que está acontecendo**

- **Surefire** (padrão do Maven) roda `*Test`, `*Tests`, `Test*` na fase `test`.
- **Failsafe** roda `*IT`, `IT*`, `*ITCase` nas fases `integration-test` e `verify`. Essa é a razão do sufixo `IT` nas stories anteriores.
- **Vantagem prática**: `mvn test` (rápido, sem Docker) dá feedback em segundos. `mvn verify` roda tudo.
- **Failsafe separa "executar" de "verificar"**: o `integration-test` roda os testes e **não falha** na hora, para que a fase `post-integration-test` ainda possa gerar relatório. O `verify` é quem falha o build.
- **Se algum teste `*IT` deixou de rodar**, confira o nome: `ProviderAWebhookIT` roda, `ProviderAWebhookITest` não.

---

### PH-6.3 — JaCoCo

Em `<properties>`:

```xml
<jacoco.version>0.8.15</jacoco.version>
```

Em `<build><plugins>` (**depois** do Failsafe):

```xml
<plugin>
    <groupId>org.jacoco</groupId>
    <artifactId>jacoco-maven-plugin</artifactId>
    <version>${jacoco.version}</version>
    <configuration>
        <excludes>
            <exclude>**/*MapperImpl.class</exclude>
            <exclude>**/*Application.class</exclude>
        </excludes>
    </configuration>
    <executions>
        <execution>
            <id>prepare-agent</id>
            <goals>
                <goal>prepare-agent</goal>
            </goals>
        </execution>
        <execution>
            <id>report</id>
            <phase>post-integration-test</phase>
            <goals>
                <goal>report</goal>
            </goals>
        </execution>
        <execution>
            <id>check</id>
            <phase>verify</phase>
            <goals>
                <goal>check</goal>
            </goals>
            <configuration>
                <rules>
                    <rule>
                        <element>BUNDLE</element>
                        <limits>
                            <limit>
                                <counter>LINE</counter>
                                <value>COVEREDRATIO</value>
                                <minimum>0.80</minimum>
                            </limit>
                            <limit>
                                <counter>BRANCH</counter>
                                <value>COVEREDRATIO</value>
                                <minimum>0.70</minimum>
                            </limit>
                        </limits>
                    </rule>
                </rules>
            </configuration>
        </execution>
    </executions>
</plugin>
```

Crie `lombok.config` na raiz do projeto:

```
config.stopBubbling = true
lombok.addLombokGeneratedAnnotation = true
```

**O que está acontecendo**

- **`prepare-agent`** prepara um *agente Java* que registra, em `target/jacoco.exec`, quais linhas e ramos foram executados. Ele se conecta ao Surefire e ao Failsafe automaticamente (pela propriedade `argLine`).
- **`report`** transforma o `.exec` em HTML (`target/site/jacoco/index.html`) e XML (`jacoco.xml`, lido pelo Sonar). Como roda em `post-integration-test`, junta unitários e integração.
- **`check`** aplica as regras e **falha o build** abaixo do mínimo.
- **Linha vs. ramo (*branch*)**: linha diz "esta linha rodou"; ramo diz "os dois lados deste `if` rodaram". Um `if` sem teste do `else` tem 100% de linha e 50% de ramo.
- **Cobertura alta não é qualidade**: um teste sem `assert` cobre e não prova nada. Use a cobertura para achar **buracos**, não como meta de vaidade.
- **`lombok.addLombokGeneratedAnnotation`** marca o código gerado com `@lombok.Generated`, e o JaCoCo ignora o que tem essa marca.
- **Exclusões**: `*MapperImpl` (gerado pelo MapStruct) e a classe `@SpringBootApplication` (só tem `main`).
- **Se o primeiro `verify` falhar na cobertura**: abra `target/site/jacoco/index.html`, ordene por "Missed Instructions" e escreva o teste que falta. Só reduza o mínimo como última opção.

---

### PH-6.4 — Spotless (formatação)

Em `<properties>`:

```xml
<spotless.version>3.2.0</spotless.version>
```

Em `<build><plugins>`:

```xml
<plugin>
    <groupId>com.diffplug.spotless</groupId>
    <artifactId>spotless-maven-plugin</artifactId>
    <version>${spotless.version}</version>
    <configuration>
        <java>
            <googleJavaFormat>
                <style>AOSP</style>
            </googleJavaFormat>
            <removeUnusedImports/>
        </java>
    </configuration>
    <executions>
        <execution>
            <id>spotless-check</id>
            <phase>validate</phase>
            <goals>
                <goal>check</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

Primeiro rode uma vez para formatar o projeto todo, e **só então** ligue o `check`:

```bash
mvn spotless:apply
git diff --stat      # revise: só mudou espaço, quebra de linha e import
mvn verify
```

**O que está acontecendo**

- **Spotless formata e verifica.** `spotless:apply` reescreve os arquivos; `spotless:check` só falha se algo estiver fora do padrão.
- **google-java-format (AOSP)**: formatador sem opções, 4 espaços de indentação. Sem debate de estilo no code review: o formatador decide.
- **`phase = validate`**: é a primeira fase do Maven, então a formatação falha **antes** de compilar e de subir qualquer container.
- **Se aparecer um erro com `jdk.compiler` / `IllegalAccessError`** ao rodar no JDK 21, crie `.mvn/jvm.config` com:

```
--add-exports jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED
--add-exports jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED
--add-exports jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED
--add-exports jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED
--add-exports jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED
```

- **No IntelliJ**: instale o plugin *google-java-format* e ative-o nas configurações do projeto, ou deixe o `spotless:apply` antes do commit.
- **Versão do plugin**: a `3.2.0` existe (confirmada), mas já há versões mais novas da linha 3.x (vi referências à 3.8.0). Use a mais recente do Maven Central ao implementar e **mantenha fixa**, para o formato não mudar sozinho entre builds.

---

### PH-6.5 — SonarQube local

Em `<properties>`:

```xml
<sonar-maven-plugin.version>5.8.0.7211</sonar-maven-plugin.version>
<sonar.coverage.jacoco.xmlReportPaths>${project.build.directory}/site/jacoco/jacoco.xml</sonar.coverage.jacoco.xmlReportPaths>
<sonar.exclusions>**/*MapperImpl.java</sonar.exclusions>
<sonar.coverage.exclusions>**/*Application.java</sonar.coverage.exclusions>
```

Em `<build><pluginManagement><plugins>` (fixa a versão, como o Sonar recomenda):

```xml
<plugin>
    <groupId>org.sonarsource.scanner.maven</groupId>
    <artifactId>sonar-maven-plugin</artifactId>
    <version>${sonar-maven-plugin.version}</version>
</plugin>
```

Passo a passo:

```bash
# 1. kernel (uma vez; veja SETUP-FEDORA.md)
sudo sysctl -w vm.max_map_count=524288

# 2. subir o SonarQube
docker compose --profile quality up -d
# aguarde ~1-2 min e abra http://localhost:9000  (login inicial admin / admin, troque a senha)

# 3. No painel: Projects > Create project > Manually
#    project key: payment-hub  | depois: Locally > gere um token

# 4. rodar a análise (o token vem de variável de ambiente, nunca de arquivo versionado)
export SONAR_TOKEN='cole-o-token-aqui'
mvn verify sonar:sonar \
  -Dsonar.projectKey=payment-hub \
  -Dsonar.projectName="Payment Hub" \
  -Dsonar.host.url=http://localhost:9000
```

Para o build **falhar** se o Quality Gate reprovar, acrescente `-Dsonar.qualitygate.wait=true`.

**O que está acontecendo**

- **`verify` antes de `sonar:sonar`**: precisa existir `jacoco.xml` para o Sonar mostrar cobertura. Sem o `verify`, o painel mostra 0%.
- **O Sonar enxerga**: *bugs* prováveis, vulnerabilidades, *security hotspots*, *code smells*, duplicação e cobertura. O **Quality Gate** é o conjunto de limites ("sem bugs novos", "cobertura do código novo ≥ 80%" etc.).
- **O token é uma senha**: variável de ambiente (`SONAR_TOKEN`), nunca no `pom.xml` nem no Git.
- **Dica de estudo**: leia cada *issue* do Sonar antes de "consertar". Muitos viram aprendizado (por exemplo, "use `Optional` em vez de retornar null"). Marque falso positivo como tal no painel.
- **`sonar-maven-plugin.version`**: a `5.8.0.7211` consta na documentação oficial do SonarScanner for Maven. Confira se há uma mais nova ao implementar.
- **A edição Community não analisa *branches*/PRs**: para a PR no GitHub, o equivalente gratuito é o SonarQube Cloud (opcional, PH-7).

---

## 8. Definition of Done

- [ ] `mvn verify` verde com `spotless:check`, `ArchitectureTest`, `*IT`, `jacoco:check`
- [ ] Experimento da violação: o `ArchitectureTest` falha e mostra a classe, depois você desfaz
- [ ] `target/site/jacoco/index.html` abre e mostra cobertura de linha ≥ 80%
- [ ] `mvn test` roda **sem Docker** e termina rápido (só `*Test`)
- [ ] Análise no SonarQube local concluída, com cobertura visível
- [ ] `HexagonalArchitectureTest` da PH-1.11 removido
- [ ] Commit: `chore(quality): archunit, jacoco, spotless and sonarqube`
- [ ] Você consegue explicar por que cobertura de linha 100% não prova ausência de bug

## 9. Glossário desta story

| Conceito | Onde apareceu |
|---|---|
| Teste de arquitetura | `ArchitectureTest` |
| `layeredArchitecture` | regra de camadas |
| Fases do ciclo de vida do Maven | `validate`, `test`, `integration-test`, `verify` |
| Surefire × Failsafe | `*Test` × `*IT` |
| Agente JaCoCo, cobertura de linha e de ramo | `jacoco-maven-plugin` |
| `lombok.config` | marcação de código gerado |
| Formatador automático (`apply` × `check`) | Spotless |
| Quality Gate | SonarQube |
| `pluginManagement` | versão fixa do plugin do Sonar |

## 10. Armadilhas comuns

1. **ArchUnit sem classes compiladas**: rode `mvn compile` antes (a IDE pode não ter compilado). Um pacote errado em `importPackages` também gera "0 classes analisadas" e **todas as regras passam em falso**. Cheque com uma violação proposital.
2. **Regra `noClasses()...` passando sempre**: testou o pacote errado? Prove cada regra uma vez, quebrando de propósito.
3. **Cobertura caindo por código gerado**: confira exclusões do MapStruct e o `lombok.config`.
4. **`Failsafe` não rodou meus `*IT`**: nome fora do padrão ou plugin sem as execuções `integration-test` e `verify`.
5. **JaCoCo com `argLine` sobrescrito**: se você definir `<argLine>` no Surefire/Failsafe, o agente do JaCoCo deixa de ser anexado. Use `@{argLine}` ou não defina.
6. **Spotless reformatando tudo e poluindo o diff**: rode `spotless:apply` **sozinho em um commit** (`style: apply spotless`), separado de mudanças de lógica.
7. **Sonar com cobertura 0%**: esqueceu o `verify`, ou o caminho do `jacoco.xml` está errado.
8. **SonarQube não sobe**: `vm.max_map_count` baixo (veja o SETUP-FEDORA) ou pouca RAM. Veja `docker logs payment-hub-sonarqube`.
9. **Token do Sonar no repositório**: se vazou, **revogue** no painel e gere outro. Apagar o commit não basta.
10. **Perseguir a nota em vez do risco**: 80% com testes que afirmam algo valem mais que 95% sem `assert`.

## 11. Próxima story

**PH-7 — CI com GitHub Actions e Dockerfile:** pipeline que roda `mvn verify` (com Testcontainers) a cada push e PR, publica o relatório de cobertura e constrói a imagem Docker multi-stage, publicada no GitHub Container Registry na branch `master`.
