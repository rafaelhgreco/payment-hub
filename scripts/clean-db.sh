#!/usr/bin/env bash
# ============================================================
# Script: Limpar dados do banco de dados (truncar tabela payments)
# Uso: ./scripts/clean-db.sh
# ============================================================

set -euo pipefail

# Detecta container PostgreSQL do docker-compose
CONTAINER=$(docker ps --filter "name=payment-hub-postgres" --format "{{.Names}}" | head -1)

DB_USER="${POSTGRES_USER:-paymenthub}"
DB_NAME="${POSTGRES_DB:-paymenthub}"
DB_PASSWORD="${POSTGRES_PASSWORD:-paymenthub}"

if [[ -z "$CONTAINER" ]]; then
    echo "⚠️  Nenhum container 'payment-hub-postgres*' está rodando."
    echo ""
    echo "Suba a infraestrutura local:"
    echo "  docker compose up -d postgres"
    exit 1
fi

echo "🧹 Limpando banco de dados ($CONTAINER)..."
echo ""

# Truncar tabela payments (remove todos os dados, reseta sequences se houver)
docker exec -i -e PGPASSWORD="$DB_PASSWORD" "$CONTAINER" psql -U "$DB_USER" -d "$DB_NAME" -c "
    TRUNCATE TABLE payments RESTART IDENTITY CASCADE;
"

echo ""
echo "✅ Tabela 'payments' truncada com sucesso!"

# Verificar se está vazia
echo ""
echo "=== Verificação ==="
docker exec -i -e PGPASSWORD="$DB_PASSWORD" "$CONTAINER" psql -U "$DB_USER" -d "$DB_NAME" -c "
    SELECT COUNT(*) as total_registros FROM payments;
"