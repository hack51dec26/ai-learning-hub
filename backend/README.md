# KLX Learning Hub — backend

Monólito modular em Spring Boot 4.2 / Java 25 / Lombok. Fases 1 a 3 concluídas (fundação; pessoas e movimentos; catálogo, importadores e plataformas). O esquema vem das migrações Flyway; o Hibernate só o confere (`ddl-auto: validate`).

## Módulos (`com.klx.learninghub.<modulo>.domain`)

| Módulo | Entidades |
|---|---|
| `people` | Employee, EmployeeSecondaryBu, EmployeeEmailAlias, EmployeeContractHistory, EmployeeMovement, BusinessUnit, BuAlias, AppUserRole |
| `catalog` | Course, PiforTargetGroup, PiforRule, PiforCourseMapping |
| `training` | TrainingAssignment, TrainingObligation, ObligationStatusState, TrainingRequest, TrainingApproval, ApproverConfig, Certification |
| `activity` | LearningActivity, PlatformAccess |
| `learningpath` | LearningPath, LearningPathModule, LearningPathAssignment |
| `ifcam` | IfcamOutputColumn, IfcamHeaderRename, IfcamDirectoryPrevious, IfcamSyncRun, IfcamDirectoryExport, IfcamChangeReport, IfcamQuarantine |
| `core` | ImportBatch, ImportDiagnostic, AppConfig, Notification, AuditLog |
| `shared` | Só os enums partilhados (`AppRole`, `Provider`) |

## Regra de ouro para separar em microsserviços

- **Dentro de um módulo**: relações JPA normais (`@ManyToOne`).
- **Entre módulos**: **só o id** (`Long employeeId`, `String courseId`, ...). Nunca `@ManyToOne` para outro módulo.
  As FKs continuam no banco (um só schema por agora) e deixam de existir se um módulo ganhar a sua própria base.
- Um módulo não importa classes `domain` de outro. A exceção é `shared`.

## Base de dados: Flyway por módulo

```
src/main/resources/db/
├── migration/                      # ESTRUTURA (sempre)
│   ├── shared/V1__shared_enums.sql         # enums partilhados (app_role, provider)
│   ├── people/V2__people_schema.sql
│   ├── catalog/V3__catalog_schema.sql
│   ├── core/V4__core_schema.sql
│   ├── training/V5__training_schema.sql
│   ├── activity/V6__activity_schema.sql
│   ├── learningpath/V7__learningpath_schema.sql
│   ├── ifcam/V8__ifcam_schema.sql
│   └── integration/V9__cross_module_foreign_keys.sql   # TODAS as FKs entre módulos
└── seed/                           # DADOS (opcional; ver application.yml)
    ├── people/V101__people_seed.sql        # 2360 colaboradores, BUs, histórico, movimentos, roles demo
    ├── catalog/V102__catalog_seed.sql      # 385 cursos, grupos e regras PIFOR, mapeamento
    ├── core/V103__core_seed.sql            # import_batch (SHA-256 real), parâmetros, auditoria, diagnósticos
    ├── training/V104__training_seed.sql    # atribuições, pedidos, aprovações, certificações
    ├── activity/V105__activity_seed.sql    # acessos às plataformas e atividade suplementar
    ├── learningpath/V106__learningpath_seed.sql
    └── ifcam/V107__ifcam_seed.sql          # 28 colunas, renomeações, diretório anterior normalizado
```

- As versões são **globais** (o Flyway ordena por número em todos os diretórios).
- Cada módulo só tem FKs **internas**. As FKs entre módulos estão todas em `V9`: ao separar um módulo em
  microsserviço, apaga-se o que o toca nesse ficheiro e a integridade passa a ser da aplicação.
- Os dados vêm do pacote do hackathon (pseudonimizado). Os valores que não existem nos ficheiros (parâmetros, regras PIFOR,
  utilizadores demo, `validated_at` das certificações) seguem o FD e estão comentados nos scripts.
- **Não** se semeiam: `training_obligation` / `obligation_status_state` (a aplicação calcula-as para a data de referência),
  as extrações IFCAM/LinkedIn/Pluralsight (carregadas pelo importador, AT02, com diagnósticos de identidade)
  nem `ifcam_sync_run` (a 1.ª sincronização é feita pela aplicação). Os 9 movimentos ficam por aplicar (`applied_at` NULL).
- Para um ambiente sem dados iniciais, retire os `classpath:db/seed/*` de `spring.flyway.locations`.
- Migrações já aplicadas são imutáveis (checksum): alterações novas entram numa nova versão.

## Correr (Docker)

```bash
docker compose up --build        # Postgres 16 (porta 5433) + aplicação (porta 8080)
curl localhost:8080/actuator/health
curl localhost:8080/actuator/flyway
docker compose down -v           # apaga também os dados
```

Sem Docker: `mvn spring-boot:run` com `DB_URL`, `DB_USER` e `DB_PASSWORD` apontando para um Postgres vazio.

## API e sessões demo (Fase 1)

Não há login: cada pedido a `/api/**` envia **dois cabeçalhos** (FD 3.9 — sessões, não credenciais):

```
X-Session-Email: pedro.almeida.luar.00030@example.invalid
X-Session-Role:  TRAINING          # exatamente UM role; "TRAINING,FINANCE" -> 400
```

- Qualquer colaborador **ativo** pode atuar como `EMPLOYEE`. `MANAGER`, `TRAINING` e `FINANCE` exigem o role em `app_user_role`.
- `@RequireRole(...)` restringe controllers/handlers; sem anotação, qualquer sessão válida. A verificação é no servidor.
- Erros em `ProblemDetail` (RFC 9457) com `code` estável (`UNAUTHORIZED`, `FORBIDDEN`, `ROLE_COMBINATION`, `INVALID_CONFIG_VALUE`…).
- Público: `GET /api/session/demo-users` (alimenta o seletor de sessão do frontend).

| Endpoint | Role | Função |
|---|---|---|
| `GET /api/me` | qualquer | perfil da sessão |
| `GET/PUT /api/config[/{key}]`, `POST /api/config/{key}/reset` | TRAINING | parâmetros (AT05) |
| `GET /api/audit` | TRAINING | trilho de auditoria com filtros e paginação |

Fase 2:

| Endpoint | Role | Função |
|---|---|---|
| `GET /api/people/me/direct-reports[?includeInactive]` | MANAGER | subordinados diretos (57 ativos / 78 no total para a Adriana Ramos) |
| `GET /api/people/{id}` | TRAINING: todos; MANAGER: subordinados; EMPLOYEE/FINANCE: o próprio | perfil + PIFOR aplicável |
| `GET /api/people/population` | TRAINING | ativos na data de referência por BU (`Unknown` explícito) |
| `GET /api/people/identity?email=` | TRAINING | `FOUND` / `AMBIGUOUS` / `NOT_FOUND` |
| `GET /api/people/hierarchy/issues` | TRAINING | auto-ligações, ciclos, gestores externos ou por resolver |
| `GET /api/people/movements`, `POST /api/people/movements/apply`, `POST .../{id}/apply` | TRAINING | movimentos de RH, idempotentes |

Fase 3:

| Endpoint | Role | Função |
|---|---|---|
| `GET /api/catalog/courses?q&provider&category&active`, `GET .../{id}`, `GET /api/catalog/categories` | todos (só TRAINING vê desativados) | pesquisa e filtros |
| `POST/PUT /api/catalog/courses[/{id}]`, `POST .../{id}/deactivate`, `.../reactivate` | TRAINING | criar, editar, desativar (nunca apagar) |
| `POST /api/imports/{ifcam\|linkedin\|pluralsight}` (multipart `file`) | TRAINING | importa o extrato; idempotente; devolve o relatório |
| `GET /api/imports`, `GET /api/imports/{id}`, `GET /api/imports/diagnostics` | TRAINING | lotes e linhas rejeitadas com ficheiro e linha |
| `GET /api/activity`, `GET /api/activity/summary` | escopo por role / TRAINING | atividade normalizada e totais por fornecedor |
| `GET /api/platform-access/me`, `.../employees/{id}`, `GET /api/platform-access` | escopo por role / TRAINING | associação por atividade vs. acesso (Active/Inactive/Unknown) |

Fase 4:

| Endpoint | Role | Função |
|---|---|---|
| `GET /api/compliance/me`, `GET /api/compliance/employees/{id}` | próprio / MANAGER (subordinados diretos) / TRAINING | estado da pessoa e obrigações com prazo, estado de formação e conformidade |
| `GET /api/compliance/employees?status&businessUnit&internal` | TRAINING, MANAGER | lista paginada com estado por pessoa |
| `GET /api/compliance/team` | MANAGER | contagens, três taxas e pessoas em risco da equipa |
| `GET /api/compliance/summary?businessUnit&internal`, `GET /api/compliance/trainings` | TRAINING | empresa, por BU (com `Unknown`) e por curso |
| `POST /api/compliance/recalculate` | TRAINING | materializa obrigações e estados e deteta transições (idempotente) |

Fase 5:

| Endpoint | Role | Função |
|---|---|---|
| `POST /api/assignments` | TRAINING, MANAGER | atribuir obrigatória (com prazo) ou recomendação a pessoas/BU/cargo; manager só à equipa |
| `POST /api/assignments/{id}/accept`, `/accept-all`, `/voluntary` | qualquer sessão (a própria) | aceitar recomendações; inscrição voluntária em curso gratuito ativo |
| `GET /api/assignments/me`, `/employees/{id}`, `/{id}`, `GET /api/assignments` | escopo / TRAINING | histórico de atribuições |
| `POST /api/assignments/reminders` | MANAGER | lembrete a um subordinado direto (visível e auditado) |
| `GET /api/notifications`, `/unread-count`, `POST /{id}/read` | a própria sessão | notificações na aplicação |
| `POST /api/notifications/ws-ticket` | a própria sessão | bilhete de uso único (30 s) para abrir o WebSocket |
| `POST /api/requests`, `GET /api/requests[/{id}]`, `GET /api/requests/pending-for-me` | escopo por role | pedidos de curso/certificação |
| `POST /api/requests/{id}/decisions` | MANAGER, TRAINING, FINANCE | aprovar/rejeitar na etapa atual |
| `GET/PUT /api/approvers[/{role}]` | TRAINING | aprovadores de Training e Finance |
| `POST /api/certifications`, `GET .../me`, `/employees/{id}`, `/{id}`, `GET /api/certifications` | escopo / TRAINING | registo e consulta |
| `POST /api/certifications/{id}/validation` | TRAINING | validar ou rejeitar (renovação substitui a anterior ao validar) |
| `GET /api/learning-paths[/{id}]`, `/me`, `/employees/{id}`, `/{id}/assignments`; `POST /{id}/assignments` | escopo / TRAINING | percursos e progresso |

Fase 6 (todos só TRAINING):

| Endpoint | Função |
|---|---|
| `POST /api/ifcam/sync?applyMovements=true` | aplica os movimentos pendentes, reconcilia com o diretório anterior e guarda a execução |
| `GET /api/ifcam/runs`, `/runs/{id}` | execuções, contagens, hash do conteúdo, exceções e normalização de esquema |
| `GET /api/ifcam/runs/{id}/export.csv` | diretório de 28 colunas (UTF-8 BOM, `;`, CRLF, `dd/MM/yyyy`) |
| `GET /api/ifcam/runs/{id}/change-report.csv` | `ExternalId,Action,Field,Before,After` (BOM, `,`, CRLF) |
| `GET /api/ifcam/runs/{id}/changes?action&externalId&field`, `/quarantine`, `GET /api/ifcam/columns` | consulta paginada/filtrável, quarentena e contrato de colunas |

Fase 7:

| Endpoint | Role | Função |
|---|---|---|
| `GET /api/dashboard/me`, `/employees/{id}` | a própria sessão / escopo | obrigações, recomendações, certificações, acessos, pedidos e histórico |
| `GET /api/dashboard/team?windowDays` | MANAGER | estado da equipa, taxas, em atraso e a vencer; o lembrete é `POST /api/assignments/reminders` |
| `GET /api/dashboard/company?businessUnit&internal` | TRAINING | empresa, internos/externos, população e reconciliação das BU |
| `GET /api/kpis?from&to&businessUnit&internal&employeeId` | TRAINING (empresa), MANAGER (equipa) | os 10 KPIs do FD 3.7, cobertura e diagnósticos |
| `GET /api/kpis/trace?kpi=…` | TRAINING, MANAGER | registos do numerador e do denominador de um KPI |
| `GET /api/exports/compliance.csv`, `/learning.csv` | escopo da sessão | exportações sem dados pessoais, auditadas |
| `GET /api/audit?actorEmployeeId&entityType&entityId&action&importBatchId&from&to` | TRAINING | trilho de auditoria filtrável |
| `GET /api/audit/me` | qualquer | o histórico das próprias ações |
| `GET /api/ifcam/trace?externalId&field&runId` | TRAINING | campo IFCAM → anterior → RH → movimento → exportado |

Fase 8 (assistente de IA):

| Endpoint | Role | Função |
|---|---|---|
| `POST /api/assistant/ask` `{"question": "…"}` | EMPLOYEE, MANAGER, TRAINING | responde só com dados do escopo do role; `answer` determinístico + `facts` (com a causa de cada estado: `reasonCode`/`reason`, `statusReason`, `rateReason`), `prioritizedActions` (máx. 3), `suggestedFollowUps` (2 a 3), `unavailable`, `warnings`, `explanation` (modelo, opcional) |
| `GET /api/assistant/insights` | TRAINING (empresa), MANAGER (equipa) | perceções com evidência dos mesmos KPIs/painéis e ação sugerida, mais `prioritizedActions` e `suggestedFollowUps` |

A **intenção** é decidida pelo significado da pergunta, não por palavras-chave: um classificador (o mesmo modelo local, sem dados, só a pergunta) escolhe UMA intenção de uma lista fechada e diz se a pergunta é sobre outra pessoa (`intentSource: MODEL`). As permissões continuam em código: um erro de escrita como "colaborado 2301" já não abre nenhuma porta, porque os ids de pessoas conhecidas e as palavras parecidas com "colaborador/employee/pessoa" são detetados sem depender da palavra exata, e uma pergunta sobre alguém que não se consegue identificar é recusada. Com o modelo desligado, em baixo ou a responder fora do formato, o assistente recorre ao router de palavras-chave (`intentSource: KEYWORD_FALLBACK`); nesse modo continua a recusar qualquer id conhecido, mas um número solto de 1 a 2 dígitos não é tratado como pessoa.

`prioritizedActions` é calculado no Java (nunca pelo modelo) e depende do role: **Employee** (1) obrigações Non-Compliant, (2) At Risk (certificações incluídas) pelo prazo mais próximo, (3) módulos obrigatórios de learning paths ou, sem eles, recomendações por aceitar; **Manager** (1) subordinados diretos Non-Compliant, (2) At Risk mais urgentes (todos elegíveis para `POST /api/assignments/reminders`), (3) pedidos pendentes na sua fila de aprovação; **Training** (1) BU com menor taxa por pessoa e mais atrasos, (2) certificações e renovações por validar (renovações primeiro: a anterior continua em vigor), (3) exceções IFCAM (`UNKNOWN_BU`, `MANAGER_UNAVAILABLE`, `ABSENT_FROM_HR`) e ciclos de gestor. Uma recusa ou pergunta não percebida não calcula ações, só devolve pontos de partida em `suggestedFollowUps`.

Sugestões de cursos (AT10): só cursos **ativos** com fornecedor e URL registados, ordenados por relevância (título > categoria > descrição) para a pergunta e, em segundo lugar, para as obrigações pendentes e learning paths do próprio utilizador. Cada curso traz `matchReason`, `matchedTerms`, `costNote` e `free` (gratuitos primeiro em empate), `enrolment` (voluntária sem aprovação, ou pedido) e a nota de que recomendações e inscrições voluntárias não alteram o denominador da conformidade. Sem correspondência: `catalogMatch` indisponível, nada se inventa.

O `Narrator` recebe a mesma causa e as mesmas prioridades (sem nomes nem e-mails) e só as parafraseia: a explicação é descartada se citar números, datas ou URLs que não estejam nos factos, se afirmar tendências, comparações com outros períodos ou previsões que os factos não contenham, ou se parecer uma instrução. Uma pergunta que pareça uma instrução é substituída por `[conteúdo suspeito omitido]` antes de ir ao modelo.

IA opcional (LangChain4j): `klx.ai.provider=ollama` (por defeito, modelo local em container, só em `127.0.0.1`) ou `anthropic` (Claude pela API; chave só em `ANTHROPIC_API_KEY`, nunca no código; sem chave degrada para o local). Ligar com `KLX_AI_ENABLED=true` no `.env`, `scripts/ollama-pull.sh` (uma vez) e `docker compose --profile ai up -d --build api`.

| Propriedade (variável) | Por defeito | Para quê |
|---|---|---|
| `klx.ai.enabled` (`KLX_AI_ENABLED`) | `false` | liga o modelo (explicação, classificador de intenções e modo agente) |
| `klx.ai.provider` (`KLX_AI_PROVIDER`) | `ollama` | `ollama` (local) ou `anthropic` |
| `klx.ai.base-url`, `klx.ai.model` | `http://ollama:11434`, `qwen2.5:7b-instruct` | modelo local |
| `klx.ai.anthropic.model`, `klx.ai.anthropic.agent-model` | `claude-haiku-5-5`, `claude-sonnet-5-5` | classificar/explicar e agente |
| `klx.ai.fallback-to-local` | `true` | se o Claude falhar, repete no modelo local |
| `klx.ai.timeout-seconds`, `klx.ai.agent-timeout-seconds` | `120`, `300` | tempos limite (o agente faz várias idas ao modelo) |
| `klx.assistant.manager-scope` | `direct` | `direct` (FD §3.5: só subordinados diretos) ou `subtree` (toda a árvore; mostra mais do que os painéis) |

Com o provedor externo, nomes, e-mails e ids são trocados por aliases antes de sair e o texto volta com os nomes; ligar o `anthropic` envia dados do escopo (pseudonimizados) para a Anthropic.

Exemplo (IFCAM): `curl -H 'X-Session-Email: pedro.almeida.luar.00030@example.invalid' -H 'X-Session-Role: TRAINING' -F 'file=@data/20261118_Extract_IFCAM - Copia.csv' localhost:8080/api/imports/ifcam`.
Depois de importar, `scripts/baseline.sh restore` repõe o estado inicial.

Os movimentos **não** são aplicados no arranque: a baseline tem os 9 por aplicar. Depois de os aplicar, `scripts/baseline.sh restore` repõe o estado inicial.

Contrato: `docs/openapi.yaml` (também em `/v3/api-docs` e `/swagger-ui.html`).

## Testes

86 testes de integração com **Postgres real** (Testcontainers) e as migrações Flyway verdadeiras (`*IT`). Precisam de Docker:

```bash
cd backend && mvn test
# sem JDK local, via Docker:
docker run --rm --network host -v /var/run/docker.sock:/var/run/docker.sock -v "$PWD":/app -v klx-m2:/root/.m2 \
  -w /app -e TESTCONTAINERS_HOST_OVERRIDE=localhost maven:3.9-eclipse-temurin-25 mvn test
```

## Baseline (FD 4.1)

```bash
scripts/baseline.sh save      # guarda o estado inicializado
# ... testar / alterar parâmetros ...
scripts/baseline.sh verify    # compara contagens com a baseline guardada
scripts/baseline.sh restore   # repõe a baseline (para e reinicia a app)
```

## Convenções de mapeamento

- Enums Java = enums nativos do Postgres, com o **mesmo nome de constante** (`@Enumerated(STRING)` + `NAMED_ENUM`).
  `IfcamCategory.KLX_INT` escreve `KLx_Int` no CSV via `getDirectoryValue()`.
- `jsonb` -> `Map<String,Object>` (`AppConfig` usa `JsonNode`, porque o valor pode ser escalar).
- `training_obligation.sources` é `text[]` no banco e `List<ObligationSource>` no Java.
- Nomes de coluna: `CamelCaseToUnderscoresNamingStrategy` do Spring (`primaryEmail` -> `primary_email`).

## Notificações em tempo real (WebSocket)

A tabela `notification` é a fonte da verdade; o WebSocket só **avisa** (canal servidor → cliente) e é enviado **depois do commit**.
Quem perdeu mensagens (ligação em baixo) recupera com `GET /api/notifications`.

O navegador não consegue enviar os cabeçalhos `X-Session-*` num WebSocket, por isso a ligação usa um bilhete de uso único:

```js
// 1) pedido HTTP normal, com os cabeçalhos de sessão
const { ticket, path } = await fetch('/api/notifications/ws-ticket', { method: 'POST', headers: { 'X-Session-Email': email, 'X-Session-Role': role } }).then(r => r.json());
// 2) o bilhete vale 30 s e só uma vez
const ws = new WebSocket(`${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}${path}?ticket=${ticket}`);
ws.onmessage = (e) => { const m = JSON.parse(e.data); /* m.event: 'connected' | 'notification'; m.unread; m.notification */ };
```

Mensagens: `{"event":"connected","unread":N,...}` ao ligar e `{"event":"notification","notification":{...},"unread":N}` por cada nova.
Cada ligação só recebe as notificações do seu utilizador **e do role da sessão**; no máximo 5 ligações por sessão; o servidor envia ping a cada 25 s
e responde `pong` a `ping`. Ao reconectar peça um bilhete novo e consulte `GET /api/notifications?unreadOnly=true`.
O nginx (`frontend/nginx.conf`, `location /api/ws/`) encaminha o upgrade e tem timeout de 1 h. O estado das ligações fica em memória: com mais de uma
instância da API seria preciso um broker. Origens: `klx.ws.allowed-origins` (por defeito `*`; a defesa é o bilhete).
