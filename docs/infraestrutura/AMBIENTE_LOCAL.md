# Ambiente local

[← Voltar ao README](../../README.md)

Legenda dos diagramas: 🟦 core (PH-1), 🟨 planejado (borda tracejada), ⬜ infraestrutura.

## Infraestrutura local

O `docker-compose.yml` sobe Postgres e RabbitMQ por padrão. SonarQube e Redis ficam em profiles para não pesar no dia a dia.

```mermaid
flowchart LR
    APP["Aplicação Spring Boot<br/>(roda no host)"]

    subgraph padrao["docker compose (padrão)"]
        PG[("postgres:17<br/>porta 5432")]
        RMQ[["rabbitmq:4-management<br/>5672 AMQP e 15672 painel"]]
    end

    subgraph cache["profile cache"]
        RD[("redis:7-alpine<br/>porta 6379")]
    end

    subgraph quality["profile quality"]
        SQ["sonarqube:community<br/>porta 9000"]
        SQDB[("postgres:17<br/>banco do Sonar")]
    end

    APP --> PG
    APP --> RMQ
    APP -.-> RD
    SQ --> SQDB

    classDef infra fill:#eeeeee,stroke:#555555,color:#111;
    class PG,RMQ,RD,SQ,SQDB infra;
```

## Configuração

- Propriedades em `application.yml`, `kebab-case`.
- Perfis: `dev` e `test`.
- Variáveis de ambiente em `UPPER_SNAKE_CASE`.
- Segredos fora do Git: `.env` é ignorado e `.env.example` é versionado.
- Versões declaradas em `<properties>` do `pom.xml`. Dependências gerenciadas por BOM ficam sem `<version>`.
