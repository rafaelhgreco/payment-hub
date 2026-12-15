#!/usr/bin/env bash
# ============================================================
# Script: Inspecionar dados no PostgreSQL (Docker Compose local)
# Uso: ./scripts/inspect-db.sh
# ============================================================

set -euo pipefail

# Detecta container PostgreSQL do docker-compose (pode ser payment-hub-postgres ou payment-hub-postgres-1)
CONTAINER=$(docker ps --filter "name=payment-hub-postgres" --format "{{.Names}}" | head -1)

DB_USER="${POSTGRES_USER:-paymenthub}"
DB_NAME="${POSTGRES_DB:-paymenthub}"
DB_PASSWORD="${POSTGRES_PASSWORD:-paymenthub}"

if [[ -z "$CONTAINER" ]]; then
    echo "⚠️  Nenhum container 'payment-hub-postgres*' está rodando."
    echo ""
    echo "Suba a infraestrutura local:"
    echo "  docker compose up -d postgres"
    echo ""
    echo "Ou rode os testes de integração (Testcontainers sobe PG temporário):"
    echo "  mvn test -Dtest=PaymentPersistenceIntegrationTest"
    exit 1
fi

echo "🔍 Inspecionando banco de dados ($CONTAINER)..."
echo ""
echo "✅ Container $CONTAINER está rodando"
echo ""

echo "=== TABELAS ==="
docker exec -i -e PGPASSWORD="$DB_PASSWORD" "$CONTAINER" psql -U "$DB_USER" -d "$DB_NAME" -c "\dt"

echo ""
echo "=== PAYMENTS (últimos 20) ==="
docker exec -i -e PGPASSWORD="$DB_PASSWORD" "$CONTAINER" psql -U "$DB_USER" -d "$DB_NAME" -c "
    SELECT id, provider, external_id, amount, currency, status, received_at, updated_at
    FROM payments
    ORDER BY received_at DESC
    LIMIT 20;
"

echo ""
echo "=== CONTAGEM POR STATUS ==="
docker exec -i -e PGPASSWORD="$DB_PASSWORD" "$CONTAINER" psql -U "$DB_USER" -d "$DB_NAME" -c "
    SELECT status, COUNT(*) as total
    FROM payments
    GROUP BY status
    ORDER BY total DESC;
"

echo ""
echo "=== CONTAGEM POR PROVIDER ==="
docker exec -i -e PGPASSWORD="$DB_PASSWORD" "$CONTAINER" psql -U "$DB_USER" -d "$DB_NAME" -c "
    SELECT provider, COUNT(*) as total
    FROM payments
    GROUP BY provider
    ORDER BY total DESC;
"

echo ""
echo "=== ESTRUTURA DA TABELA ==="
docker exec -i -e PGPASSWORD="$DB_PASSWORD" "$CONTAINER" psql -U "$DB_USER" -d "$DB_NAME" -c "
    SELECT column_name, data_type, is_nullable, column_default
    FROM information_schema.columns
    WHERE table_name = 'payments'
    ORDER BY ordinal_position;
"