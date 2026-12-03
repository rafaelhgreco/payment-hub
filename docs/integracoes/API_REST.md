# API REST

[← Voltar ao README](../../README.md)

| Elemento | Convenção |
|---|---|
| Caminho | Substantivos em `kebab-case`, no plural quando for coleção: `/webhooks/{provider}` |
| JSON | Campos em `camelCase` |
| Erros | `ProblemDetail` (RFC 9457) |
| Documentação | OpenAPI via springdoc |

Mapeamento planejado de exceções para HTTP (PH-3):

| Situação | Status |
|---|---|
| Payload malformado ou inválido (Bean Validation) | 400 |
| `InvalidMoneyException`, `InvalidPaymentException` | 422 |
| `IllegalPaymentTransitionException` | 409 |
| Evento duplicado | 200, com `duplicate: true` no corpo |
| Erro inesperado | 500 |
