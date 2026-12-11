# Postman — testes das Fases 1 e 2

| Ficheiro | Conteúdo |
|---|---|
| `KLX-Learning-Hub-Fase1.postman_collection.json` | 34 pedidos com testes (65 asserções): sessão/RBAC, parâmetros, auditoria |
| `KLX-Learning-Hub-Fase2.postman_collection.json` | 27 pedidos (50 asserções): pessoas, identidade, hierarquia, movimentos. A pasta 2 altera dados: depois `scripts/baseline.sh restore` |
| `KLX-Learning-Hub-local.postman_environment.json` | `baseUrl` e os e-mails das sessões demo |

## Importar no Postman
1. **Import** → selecione os dois ficheiros (ou arraste-os).
2. Escolha o ambiente **KLX Learning Hub – local** (canto superior direito).
3. Clique com o botão direito na coleção → **Run collection** → **Run**.

## Pré-requisitos
`docker compose up` e a base na baseline (`scripts/baseline.sh restore`). A coleção desfaz as alterações que faz
(restaura `reference_date` no fim), mas a auditoria é append-only e acumula eventos: para voltar ao estado inicial, `scripts/baseline.sh restore`.

## Sem interface (CI)
```bash
docker run --rm --network host -v "$PWD":/etc/newman postman/newman run KLX-Learning-Hub-Fase1.postman_collection.json \
  -e KLX-Learning-Hub-local.postman_environment.json
```
