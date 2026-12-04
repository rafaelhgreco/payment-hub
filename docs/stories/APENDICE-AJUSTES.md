# Apêndice: ajustes sugeridos na documentação

[← Índice das stories](README.md)

Para a documentação ficar consistente com estas stories:

| Onde | Mudança |
|---|---|
| [Stack](../arquitetura/STACK.md#planejado), dependências planejadas | O starter Jackson 3 do Camel é o **`camel-jackson3-starter`** (nome confirmado). Remover o "a confirmar" |
| [Modelo de dados](../dados/BANCO_DE_DADOS.md#modelo-de-dados) | `currency` é `varchar(3)` (não `char`), por causa da validação do Hibernate. Acrescentar a tabela `outbox_events` (PH-9) |
| [Roadmap](../../README.md#roadmap), linha da PH-4 | Trocar "rota do Provedor A" por "publisher de eventos no RabbitMQ (rota de saída), topologia, retry e DLQ". O Provedor A continua HTTP (PH-3) |
| [Roadmap](../../README.md#roadmap), PH-6 a PH-9 | Descrições: PH-6 qualidade (ArchUnit, JaCoCo, Spotless, SonarQube); PH-7 CI + Dockerfile; PH-8 segurança (HMAC) e observabilidade (Micrometer, Prometheus, Grafana); PH-9 outbox |
| [Limitações conhecidas](../arquitetura/ARQUITETURA.md#limitações-conhecidas) | Ao concluir a PH-9, marcar "salvar + publicar não é atômico" como **resolvida** pelo outbox |
| [Topologia do RabbitMQ](../integracoes/MENSAGERIA.md#topologia-do-rabbitmq) | Acrescentar `payments.in` (exchange direct) com a fila `payments.incoming` e o DLX `payments.dlx` |
| [Como executar](../../README.md#como-executar-localmente) | Perfis do compose: `quality` (SonarQube), `cache` (Redis), `sftp` (PH-5), `observability` (PH-8) e `app` (PH-7) |
