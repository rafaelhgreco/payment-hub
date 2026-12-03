# Padrões de testes

[← Voltar ao README](../../README.md)

| Tema | Padrão |
|---|---|
| Nome da classe | `<Classe>Test` (unitário) e `<Classe>IT` (integração) |
| Nome do método | `should<ResultadoEsperado>[When<Condição>]`, por exemplo `shouldSendToReviewAboveTheThreshold` |
| Estrutura | Arrange, Act, Assert |
| Portas nos testes do core | **Fakes em memória** (`InMemoryPaymentRepository`, `RecordingPaymentEventPublisher`) em vez de mocks |
| Core | Teste unitário puro, sem Spring e sem container |
| Adaptadores | Testcontainers com PostgreSQL e RabbitMQ reais. Sem H2 |
| Cobertura mínima de cenários | Caminho feliz, fronteiras (valor igual ao limite), duplicidade e entrada inválida |
| Arquitetura | Teste ArchUnit para a regra de dependência 🔜 |
