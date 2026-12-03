# Stack definida

[← Voltar ao README](../../README.md)

Legenda de status: ✅ pronto, 🚧 em andamento, 🔜 ainda não existe no código.

## Já no projeto

Versões conforme o `pom.xml` e o `docker-compose.yml`.

| Camada | Tecnologia | Versão | Observação |
|---|---|---|---|
| Linguagem | Java | 21 (LTS) | `java.version` no `pom.xml` |
| Build | Maven | 3.9+ | |
| Framework | Spring Boot | 4.1.1 | Parent `spring-boot-starter-parent`. Usa Jackson 3 por padrão |
| Web | Spring Web MVC | gerenciada pelo Boot | `spring-boot-starter-webmvc` |
| Persistência | Spring Data JPA / Hibernate | gerenciada pelo Boot | |
| Migrations | Flyway | gerenciada pelo Boot | `spring-boot-starter-flyway` + `flyway-database-postgresql` |
| Integração | Apache Camel (Spring Boot) | 4.22.0 | Versões dos `camel-*-starter` controladas pelo `camel-spring-boot-bom` |
| Conversão de objetos | MapStruct | 1.6.3 | Com `lombok-mapstruct-binding` 0.2.0. Modelo de componente `spring` configurado globalmente |
| Boilerplate | Lombok | gerenciada pelo Boot | Só nos adaptadores (ver [padrões de código](../padroes/CODIGO.md#regras-de-código-por-camada)) |
| Documentação da API | springdoc-openapi | 3.1.0 | `springdoc-openapi-starter-webmvc-ui` |
| Validação | Bean Validation | gerenciada pelo Boot | Validação de borda (payloads) |
| Operação | Spring Boot Actuator | gerenciada pelo Boot | |
| Dev | Spring Boot Docker Compose | gerenciada pelo Boot | Sobe os serviços do compose junto com a aplicação |
| Banco | PostgreSQL | 17 | Docker |
| Mensageria | RabbitMQ | 4 (com management) | Docker |
| Cache | Redis | 7 | Docker, profile `cache`. Ainda sem uso na aplicação |
| Qualidade | SonarQube Community Build | `sonarqube:community` | Docker, profile `quality`, com banco próprio |
| Testes | JUnit 5, AssertJ, Testcontainers | gerenciadas pelo Boot | Fakes em memória no core, Testcontainers nos adaptadores |

## Planejado

| Item | Para quê | Quando |
|---|---|---|
| `camel-spring-rabbitmq-starter` | Componente `spring-rabbitmq:` para consumir e publicar no RabbitMQ | PH-4 |
| `camel-ftp-starter` | Componente `sftp:` (o SFTP faz parte do componente FTP do Camel) | PH-5 |
| `camel-csv-starter` | Parse do CSV do Provedor B | PH-5 |
| Starter de Jackson 3 do Camel (`camel-jackson3`, nome do starter a confirmar) | `unmarshal` de JSON nas rotas | PH-4 |
| ArchUnit | Garantir a regra de dependência por teste | PH-6 |
| JaCoCo, Spotless ou Checkstyle | Cobertura e formatação automática | PH-6 |
| GitHub Actions, Dockerfile multi-stage | CI e imagem | PH-7 |
| Spring Security, Micrometer + Prometheus + Grafana | Segurança e observabilidade | PH-8 |
| Outbox pattern | Consistência entre banco e broker | PH-9 |

> O Camel 4.19 foi a primeira versão com suporte ao Spring Boot 4, e por isso o projeto usa Jackson 3 no lado do Spring. Componentes do Camel que usam Jackson 2 internamente podem coexistir no classpath. Detalhes em [Camel Spring Boot: Jackson](https://camel.apache.org/camel-spring-boot/next/jackson.html).
