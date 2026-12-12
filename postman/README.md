# Postman — testes das Fases 1 a 3

| Ficheiro | Conteúdo |
|---|---|
| `KLX-Learning-Hub-Fase1.postman_collection.json` | 34 pedidos com testes (65 asserções): sessão/RBAC, parâmetros, auditoria |
| `KLX-Learning-Hub-Fase2.postman_collection.json` | 27 pedidos (50 asserções): pessoas, identidade, hierarquia, movimentos. A pasta 2 altera dados: depois `scripts/baseline.sh restore` |
| `KLX-Learning-Hub-Fase3.postman_collection.json` | 26 pedidos (54 asserções): catálogo, importação dos 3 extratos (duas vezes), plataformas. Os uploads leem `data/`: defina *Settings → General → Working directory* = raiz do repositório. Depois `scripts/baseline.sh restore` |
| `KLX-Learning-Hub-Fase4.postman_collection.json` | 19 pedidos (38 asserções): estado e obrigações, equipa, empresa/BU, recalculação e parâmetros (AT05). Cria estados persistidos: depois `scripts/baseline.sh restore` |
| `KLX-Learning-Hub-Fase5.postman_collection.json` | 39 pedidos (67 asserções): atribuições, notificações e lembretes, pedidos e aprovações, certificações e learning paths. Correr sobre a baseline restaurada; depois `scripts/baseline.sh restore` |
| `KLX-Learning-Hub-Fase6.postman_collection.json` | 14 pedidos (32 asserções): sincronização IFCAM, os 9 cenários, exportações CSV e repetição idempotente. Correr em ordem sobre a baseline restaurada; depois `scripts/baseline.sh restore` |
| `KLX-Learning-Hub-Fase7.postman_collection.json` | 26 pedidos (49 asserções): KPIs executivos, painéis de pessoas, auditoria, rastreio IFCAM e exportações. Correr em ordem sobre a baseline restaurada; depois `scripts/baseline.sh restore` |
| `KLX-Learning-Hub-Fase8.postman_collection.json` | 20 pedidos (40 asserções): assistente por role, recusas de escopo, resistência a instruções, catálogo e perceções. Correr em ordem sobre a baseline restaurada; depois `scripts/baseline.sh restore` |
| `KLX-Learning-Hub-Assistente-Chat.postman_collection.json` | 81 pedidos: `POST /api/assistant/ask` por role (todas as intenções, PT/EN), recusas de escopo, injeção de instruções, validação de entrada, erros de sessão, `/insights` e auditoria. Só lê dados |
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
docker run --rm --network host -v "$PWD":/work -w /work postman/newman run postman/KLX-Learning-Hub-Fase1.postman_collection.json \
  -e postman/KLX-Learning-Hub-local.postman_environment.json --working-dir /work
```
