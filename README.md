# Payment Hub

Hub de integração de pagamentos. Projeto de estudo e portfólio para praticar o ecossistema Java atual (Spring Boot, Apache Camel, Flyway, RabbitMQ) com **Arquitetura Hexagonal**.

| | |
|---|---|
| Linguagem | Java 21 (LTS) |
| Framework | Spring Boot 4.1.1 |
| Integração | Apache Camel 4.22 (LTS) |
| Arquitetura | Hexagonal (Ports & Adapters) |
| Estado | Em construção. O core de domínio (PH-1) está em andamento, o restante está planejado (ver [Roadmap](#roadmap)) |

> **Como ler este documento.** A documentação descreve o alvo arquitetural do projeto. Itens marcados com 🔜 ainda não existem no código, 🚧 estão em andamento e ✅ estão prontos.

## O problema que resolve

Quem aceita pagamentos costuma trabalhar com vários provedores, e cada um avisa o resultado de um jeito: um chama um webhook HTTP, outro deposita um CSV por SFTP, outro publica numa fila. Sem uma camada de integração, cada canal vira um código diferente, com regras duplicadas e tratamento de falha próprio.

O **Payment Hub** é essa camada. Ele **recebe** eventos de pagamento por múltiplos canais, **normaliza** tudo para um modelo único, **aplica as regras de negócio**, **persiste** o resultado e **publica um evento** para os demais sistemas.

| Problema | Como o hub resolve |
|---|---|
| Canais e formatos diferentes por provedor | Adaptadores de entrada com um mapper por provedor convertem tudo em um único `ReceivePaymentCommand` |
| Provedores reenviam o mesmo evento | Idempotência por `(provider, externalId)`, garantida no caso de uso e por `UNIQUE` no banco |
| Regras de negócio espalhadas | Concentradas no domínio (transições de status, política de revisão por valor) |
| Falhas temporárias de banco, broker ou rede | Retry com backoff e DLQ nas rotas Camel |
| Acoplamento à tecnologia | Portas e adaptadores: trocar RabbitMQ por Kafka, ou JPA por outra persistência, não altera o core |

**O que o hub não é.** Não é um gateway de pagamento: não cobra, não captura e não armazena dados de cartão. Ele só recebe e consolida o resultado informado pelos provedores. Também é um projeto de estudo, sem pretensão de uso em produção.

## Como executar localmente

**Pré-requisitos:** JDK 21, Maven 3.9+, Docker com Compose.

```bash
# 1. variáveis de ambiente (credenciais apenas para uso local)
cp env.example .env

# 2. infraestrutura padrão: PostgreSQL e RabbitMQ
docker compose -f docker-compose.yml up -d

# 3. opcionais
docker compose -f docker-compose.yml --profile quality up -d   # SonarQube
docker compose -f docker-compose.yml --profile cache up -d     # Redis

# 4. build e testes
mvn clean verify
```

Os testes do core (`domain` e `application`) rodam sem Docker e em milissegundos. Os testes de integração dos adaptadores usarão Testcontainers.

| Serviço | Endereço | Observação |
|---|---|---|
| PostgreSQL | `localhost:5432` | Banco, usuário e senha definidos no `.env` |
| RabbitMQ (AMQP) | `localhost:5672` | |
| RabbitMQ (painel) | http://localhost:15672 | Usuário e senha definidos no `.env` |
| SonarQube | http://localhost:9000 | Login inicial `admin` / `admin`, o Sonar pede para trocar |
| Redis | `localhost:6379` | Só com o profile `cache` |

**SonarQube no Linux.** O Elasticsearch embutido exige ajustes no kernel do host, senão o container não sobe:

```bash
sudo tee /etc/sysctl.d/99-sonarqube.conf <<'EOF'
vm.max_map_count=524288
fs.file-max=131072
EOF
sudo sysctl --system
```

## Roadmap

Roteiro em fatias verticais: cada story entrega algo que roda e é testável. Pode mudar ao longo do estudo.

| Story | Entrega | Status |
|---|---|---|
| PH-0 | Ambiente local: JDK 21, Docker Compose (Postgres, RabbitMQ, SonarQube, Redis), `pom.xml` com BOM do Camel e MapStruct | ✅ |
| PH-1 | Domínio puro e caso de uso `ReceivePayment`, com portas e fakes em memória | 🚧 |
| PH-2 | Persistência: migration Flyway, `PaymentEntity`, MapStruct, `JpaPaymentRepositoryAdapter`, testes com Testcontainers | 🔜 |
| PH-3 | Entrada HTTP: webhook, validação, `ProblemDetail`, OpenAPI e wiring em `config` | 🔜 |
| PH-4 | Camel: rota do Provedor A, publisher de eventos no RabbitMQ, retry e DLQ | 🔜 |
| PH-5 | Provedor B (SFTP e CSV) e Provedor C (fila) | 🔜 |
| PH-6 | Qualidade: ArchUnit, JaCoCo, Spotless ou Checkstyle, análise no SonarQube | 🔜 |
| PH-7 | CI com GitHub Actions e Dockerfile multi-stage | 🔜 |
| PH-8 | Segurança (Spring Security) e observabilidade (Micrometer, Prometheus, Grafana) | 🔜 |
| PH-9 | Outbox pattern | 🔜 |

## Documentação

| Assunto | Documento | Conteúdo |
|---|---|---|
| Arquitetura | [Arquitetura](docs/arquitetura/ARQUITETURA.md) | Hexagonal, camadas, princípios, decisões, limitações e pacotes |
| | [Mapa do sistema](docs/arquitetura/MAPA_SISTEMA.md) | Visão geral, portas e adaptadores, regra de dependência, classes do core |
| | [Stack](docs/arquitetura/STACK.md) | Tecnologias e versões, atuais e planejadas |
| Fluxos | [Fluxos de entrada](docs/fluxos/FLUXOS_ENTRADA.md) | Webhook HTTP, SFTP e fila |
| | [Processamento](docs/fluxos/PROCESSAMENTO.md) | Caso de uso, ciclo de vida do pagamento e tratamento de erros |
| Dados | [Banco de dados](docs/dados/BANCO_DE_DADOS.md) | Convenções, Flyway e modelo de dados |
| Integrações | [Mensageria](docs/integracoes/MENSAGERIA.md) | Convenções de Camel e topologia do RabbitMQ |
| | [API REST](docs/integracoes/API_REST.md) | Convenções e mapeamento de erros HTTP |
| Infraestrutura | [Ambiente local](docs/infraestrutura/AMBIENTE_LOCAL.md) | Serviços do Docker Compose e configuração |
| Padrões | [Código](docs/padroes/CODIGO.md) | Glossário, nomenclatura e regras por camada |
| | [Testes](docs/padroes/TESTES.md) | Nomes, estrutura, fakes e Testcontainers |
| | [Git](docs/padroes/GIT.md) | Commits, branches e stories |
| Stories | [PH-1: domínio de pagamentos](docs/stories/PH-1-dominio-pagamentos.md) | Detalhamento da story em andamento |
| | [PH-2 a PH-9](docs/stories/README.md) | Índice das próximas stories, uma por arquivo |
| Apoio | [Referências](docs/REFERENCIAS.md) | Links externos |
