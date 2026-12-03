# Padrões de Git

[← Voltar ao README](../../README.md)

| Elemento | Padrão | Exemplo |
|---|---|---|
| Commits | [Conventional Commits](https://www.conventionalcommits.org/): `tipo(escopo): descrição` | `feat(domain): receive payment use case with in-memory ports` |
| Tipos | `feat`, `fix`, `refactor`, `test`, `docs`, `chore`, `build`, `ci` | |
| Escopo | A camada ou área: `domain`, `application`, `persistence`, `web`, `camel`, `infra` | |
| Branch | `<tipo>/<chave>-<descrição-curta>` | `feat/ph-2-persistence` |
| Chave da story | `PH-<n>`, citada no PR | |
