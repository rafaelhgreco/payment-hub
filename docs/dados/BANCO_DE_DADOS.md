# Banco de dados

[← Voltar ao README](../../README.md)

## Convenções de banco e Flyway

| Elemento | Convenção | Exemplo |
|---|---|---|
| Tabela | `snake_case`, plural | `payments` |
| Coluna | `snake_case` | `external_id`, `received_at` |
| Chave primária | `pk_<tabela>` | `pk_payments` |
| Unicidade | `uk_<tabela>_<colunas>` | `uk_payments_provider_external_id` |
| Chave estrangeira | `fk_<tabela>_<referência>` | |
| Índice | `idx_<tabela>_<colunas>` | |
| Migration | `V<n>__<descricao_em_snake_case>.sql`, dois underscores, nunca editada depois de aplicada | `V1__create_payments.sql` |
| Local | `src/main/resources/db/migration` | |
| Tipos | `UUID` para ids, `NUMERIC` para valores, `TIMESTAMPTZ` para datas | |

## Modelo de dados

Proposta para a migration `V1__create_payments.sql` (PH-2). A restrição `UNIQUE (provider, external_id)` fecha a corrida entre eventos duplicados simultâneos. O histórico das migrations fica na tabela `flyway_schema_history`, gerenciada pelo Flyway.

```mermaid
erDiagram
    PAYMENTS {
        uuid id PK
        varchar provider UK "unique junto com external_id"
        varchar external_id UK "unique junto com provider"
        numeric amount "escala normalizada pela moeda"
        char currency "código ISO 4217"
        varchar status "RECEIVED, UNDER_REVIEW, CONFIRMED, FAILED"
        timestamptz received_at
        timestamptz updated_at
    }
```
