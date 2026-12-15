# HTTP Requests - Payment Hub

Coleção de requests HTTP para testar a API do Payment Hub usando formato **REST Client** (`.http`).

## Arquivos

| Arquivo | Descrição |
|---------|-----------|
| `payments-webhooks.http` | Testes completos do endpoint `/webhooks/payments/{provider}` |

## Como Executar

### VS Code
1. Instale a extensão **"REST Client"** (Huachao Mao)
2. Abra `payments-webhooks.http`
3. Clique em **"Send Request"** acima de cada request

### IntelliJ IDEA / GoLand / PyCharm / WebStorm
1. Abra o arquivo `.http`
2. Clique no ícone **▶️** (play) ao lado de cada request
3. Ou use `Ctrl+Alt+R` (Run)

### JetBrains HTTP Client (Standalone)
Mesmo funcionamento das IDEs JetBrains.

### Linha de Comando (httpYac)
```bash
# Instalar
npm install -g httpyac

# Executar arquivo completo
httpyac send docs/http/payments-webhooks.http

# Executar request específico (por nome)
httpyac send docs/http/payments-webhooks.http --match="Criar Payment - CONFIRMED"
```

### curl (manual)
```bash
# Health check
curl http://localhost:8080/actuator/health

# Criar payment
curl -X POST http://localhost:8080/webhooks/payments/stripe \
  -H "Content-Type: application/json" \
  -d '{"externalId":"evt_123","amount":"100.00","currency":"BRL"}'
```

## Pré-requisitos

```bash
# 1. Subir infraestrutura
docker compose up -d postgres

# 2. Rodar aplicação (com ddl-auto=create para criar tabelas)
SPRING_JPA_HIBERNATE_DDL_AUTO=create mvn spring-boot:run

# 3. Verificar se está no ar
curl http://localhost:8080/actuator/health
```

## Variáveis de Ambiente

O arquivo usa variáveis no topo:
```
@baseUrl = http://localhost:8080
@provider = stripe
@contentType = application/json
```

Para testar em outro ambiente, altere `@baseUrl` ou defina variável de ambiente:
```bash
export BASE_URL=http://staging.paymenthub.com
```

## Estrutura dos Testes

1. **Health Checks** - Verifica disponibilidade
2. **Cenários de Sucesso** - Pagamentos válidos (CONFIRMED, UNDER_REVIEW)
3. **Idempotência** - Mesmo externalId retorna duplicate=true
4. **Regras de Negócio** - Threshold valor, currency mismatch
5. **Multi-provider** - Isolamento por provider
6. **Validações** - Campos obrigatórios, valores inválidos
7. **Fluxo Completo** - Lote simulado

## Response Esperados

| Cenário | Status HTTP | Status Payment | duplicate |
|---------|-------------|----------------|-----------|
| Novo payment (< 10k BRL) | 201 | CONFIRMED | false |
| Novo payment (> 10k BRL) | 201 | UNDER_REVIEW | false |
| Novo payment (moeda ≠ BRL) | 201 | UNDER_REVIEW | false |
| Duplicado (mesmo provider+extId) | 200 | (original) | true |
| Validação falhou | 400 | - | - |

## Inspecionar Banco de Dados

Após executar requests, verifique os dados persistidos:

```bash
# Via script
./scripts/inspect-db.sh

# Ou direto no psql
docker exec -it payment-hub-postgres psql -U paymenthub -d paymenthub -c "SELECT * FROM payments ORDER BY received_at DESC;"
```