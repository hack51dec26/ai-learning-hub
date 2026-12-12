# KLX Learning Hub — Roadmap e plano de desenvolvimento

Baseado no Functional Design V4.0 (17 áreas obrigatórias, testes AT01–AT17) e no estado atual do repositório.
Estimativas em tamanhos relativos (**S** ≈ meio dia, **M** ≈ 1 dia, **L** ≈ 2–3 dias, **XL** ≈ 4+ dias, por pessoa). Não há datas
fixas: o FD descreve um PoC de 24h, por isso a ordem e o corte de escopo importam mais do que o calendário.

## 1. Onde estamos (Fase 0 — concluída)

| Pronto | Detalhe |
|---|---|
| Modelo de dados | 36 tabelas, 17 enums, validado num Postgres real |
| Projeto | Spring Boot 4.2, Java 25, Lombok, monólito modular (`people`, `catalog`, `training`, `activity`, `learningpath`, `ifcam`, `core`, `shared`) |
| Entidades JPA | 36 entidades + 3 chaves compostas, `ddl-auto: validate` passa |
| Flyway | V1–V9 (esquema por módulo + FKs entre módulos), V101–V107 (cargas de dados reais do pacote) |
| Ambiente | `docker compose up` (Postgres 5433 + app 8080), actuator, DBeaver ligado |

**Fase 1 (concluída):** ver §4 — sessões demo + RBAC no servidor, parâmetros (AT05), auditoria append-only, modelo de erro,
OpenAPI, Testcontainers (27 testes) e fluxo de baseline.

**Fase 2 (concluída):** identidade, população ativa, hierarquia, movimentos de RH e PIFOR.

**Fase 3 (concluída):** catálogo, importadores dos 3 fornecedores e acesso a plataformas.

**Ainda não existe:** compliance, diretório IFCAM, notificações, aprovações, frontend ligado e IA.

## 2. Princípios de arquitetura (valem para todas as fases)

1. **Por módulo**: `domain` (já existe) → `repository` → `service` → `api` (controllers + DTOs). Um módulo só fala com outro por uma
   **interface pública** (`<modulo>.api.*Facade` ou eventos), nunca por repositório alheio. É isto que permite o corte em microsserviços.
2. **Motor determinístico primeiro, IA por cima.** Compliance, KPIs e IFCAM são código puro e testável. O assistente de IA só chama
   essas funções (tool calling) e explica o resultado. Assim o AT12 e o AT13 concordam com os dashboards por construção.
3. **Data de referência sempre injetada** (`app_config.reference_date`), nunca `now()`. Todo o cálculo recebe um `Clock`/`LocalDate`.
4. **Idempotência em tudo que importa**: `import_batch` + `row_fingerprint`, `movement_id`, `dedup_key` de notificações.
5. **Autorização no servidor** (dados, ações e IA), não na navegação. Uma sessão = um role, nunca combinados.
6. **Auditar na escrita**: toda mutação relevante passa por um `AuditService` (actor, role, antes/depois, lote/linha de origem).
7. **Migrações imutáveis**: qualquer mudança de esquema é uma nova versão Flyway.

## 3. Mapa de funcionalidades e dependências

| AT | Funcionalidade | Módulo(s) | Depende de | Tam. |
|---|---|---|---|---|
| — | Fundação: sessão/roles, config, auditoria, erros, testes | `core`, `shared` | — | L |
| AT15 | Roles e acesso (RBAC) | `people`, `core` | Fundação | M |
| AT05 | Parâmetros configuráveis | `core` | Fundação | S |
| — | Identidade, população ativa, hierarquia, movimentos | `people` | Fundação | L |
| AT10 | Catálogo (CRUD, desativação) | `catalog` | Fundação | M |
| AT02 | Importadores IFCAM / LinkedIn / Pluralsight | `activity`, `core` | Identidade | XL |
| AT11 | Acesso a plataformas | `activity` | AT02 | S |
| AT04 | Compliance e estados | `training` | Identidade, AT02, PIFOR | XL |
| AT01 | Atribuições e recomendações | `training` | AT04 (parcial), Catálogo | M |
| AT08 | Certificações | `training` | AT04 | L |
| AT09 | Aprovação orçamental | `training` | Catálogo, AT08 | L |
| AT06 | Notificações | `core` | AT01, AT04, AT09 | M |
| AT17 | Learning paths | `learningpath` | AT02 | M |
| AT03 | Automação IFCAM (CSV + Change Report) | `ifcam` | Identidade, PIFOR | XL |
| AT07 | Dashboards pessoas/manager | `training` + API | AT04, AT15 | L |
| AT13 | Dashboard executivo e KPIs | API | AT04, AT09, AT02 | L |
| AT14 | Auditoria, relatórios e exportações | `core` | Todas | M |
| AT12 | Assistente de IA | novo módulo `assistant` | AT04, AT13, AT15 | XL |
| AT16 | Relatório de testes + baseline/snapshot | transversal | Todas | M |

## 4. Fases

### Fase 1 — Fundação (pré-requisito de tudo) ✅ concluída
**Objetivo:** infraestrutura transversal e esqueleto de cada módulo.

- Repositórios Spring Data em todos os módulos (apenas as queries realmente necessárias).
- **Contexto de sessão**: autenticação "demo" (FD 3.9): cabeçalho/seleção de utilizador + role (`EMPLOYEE|MANAGER|TRAINING|FINANCE`);
  `CurrentSession` injetável; filtro que rejeita combinação de roles. Sem credenciais reais.
- `ConfigService` sobre `app_config` (leitura tipada, cache com invalidação, `reference_date`, janelas, limiares) + audita alterações (AT05).
- `AuditService` (append-only) e **trigger no banco** que impede `UPDATE/DELETE` em `audit_log` (e `DELETE` em `training_approval` e `notification`).
- Modelo de erro único (`ProblemDetail`), validação e paginação.
- Testes: Testcontainers (Postgres) com as migrações reais; utilitário para recarregar a baseline entre testes.
- **Fluxo de baseline (FD 4.1)**: script para guardar/restaurar o estado inicializado (`pg_dump`/template DB) e rodar testes numa cópia.
- Fechar o contrato REST (OpenAPI) para destravar o frontend.

**Pronto quando:** um endpoint protegido responde de forma diferente por role, grava auditoria e lê a data de referência do banco. ✅

**Entregue:** repositórios das 36 entidades; `SessionInterceptor` (`X-Session-Email` + `X-Session-Role`, um só role, `@RequireRole`);
`PeopleSessionResolver`; `ConfigService`/`ConfigKey` (16 parâmetros validados por tipo, auditados, com `ConfigChangedEvent` para recalcular);
`AuditService` + triggers append-only (V10–V12); `ProblemDetail` com `code`; `PageResponse`; CORS; OpenAPI em `docs/openapi.yaml`
e Swagger UI; `scripts/baseline.sh`; 27 testes de integração (Postgres real com as migrações verdadeiras).
**Decisões:** sem cache de parâmetros (tabela minúscula; evita invalidação e inconsistência em testes); `EMPLOYEE` é implícito para
qualquer colaborador ativo, os restantes roles vêm de `app_user_role`.

### Fase 2 — Pessoas, identidade e hierarquia ✅ concluída
**Objetivo:** responder "quem é esta pessoa, está ativa, quem são os subordinados diretos".

- `IdentityResolver`: email (trim, case-insensitive) contra `email_klx`/`email`/`client_email`, aliases e movimentos; ambíguo/ausente → diagnóstico, nunca por nome (FD 3.3).
- `ActivePopulationService`: ativo na data de referência (flag + entrada + saída); recalcula ao mudar a data.
- `HierarchyService`: subordinados diretos, deteção de auto-ligação e ciclos; gestor externo nunca dá acesso.
- `MovementService`: aplica os 9 movimentos uma vez por `movement_id` (internalização preserva identidade, cria alias; novo ingresso cria pessoa; saída).
- `PiforRuleEngine`: categoria + BU primária + regex do cargo, prioridade ascendente → códigos (ordenados, sem duplicados).
- API: perfil próprio, lista de subordinados, população por BU (para Training).

**Testes:** matriz de identidade (casa, ambíguo, ausente), ciclos, idempotência dos movimentos, as 9 regras PIFOR.
**Pronto quando:** reaplicar os movimentos não altera nada e a Adriana Ramos devolve exatamente os 78 subordinados. ✅

**Entregue:** `IdentityResolver` (email aparado/sem maiúsculas contra Email K Lx/Email/Client Email + aliases de movimentos + PersonReference do histórico;
várias moradas têm de concordar, senão `AMBIGUOUS`); `ActivePopulationService` (regra do FD 3.3, bucket `Unknown`); `HierarchyService`
(auto-ligações, ciclos, gestor externo e gestor por resolver, tudo reportado e removido do grafo efetivo); `MovementService` (uma vez por `movement_id`
com lock pessimista, só se a data efetiva ≤ data de referência, uma transação por movimento, auditado, alias do email antigo na internalização);
`PiforRuleEngine` (módulo catalog); API `/api/people/**` e `/api/people/movements/**`; 31 testes novos (58 no total) e coleção Postman da Fase 2.
**Descobertas:** a RoleRegex do PIFOR aplica-se ao **HR Role**, não ao cargo (FD 3.9); só 2 dos 1246 ativos não têm BU primária (os 927 sem BU são sobretudo inativos);
Adriana Ramos tem 78 subordinados diretos, dos quais 57 ativos; o banco já impede auto-ligações (`CHECK employee_no_self_manager`), o código defende-se mesmo assim.
**Decisões:** movimentos não são aplicados no arranque (a baseline mantém os 9 por aplicar; Training aplica-os via API); um movimento rejeitado não grava nada e não bloqueia os outros.

### Fase 3 — Catálogo e importadores (AT10, AT02, AT11) ✅ concluída
**Objetivo:** dados de aprendizagem normalizados e rastreáveis.

- **Catálogo (AT10):** CRUD, pesquisa/filtros, desativar (bloqueia novas inscrições/atribuições, mantém obrigações existentes), validação de campos obrigatórios.
- **Importadores (AT02)** — um `Importer` por provider sobre uma base comum (`import_batch`, fingerprint, diagnósticos com linha):
  - IFCAM: conclusão por *Date de la première complétude* (fallback *1ère complétude*, nunca só `Success`); minutos ÷ 60; várias inscrições legítimas.
  - LinkedIn: conclusão por timestamp ou 100%; horas `hh:mm:ss` ou decimal; preservar PST/PDT.
  - Pluralsight: `CompletionPercentage` 0–1 → ×100; `TotalHours` como horas observadas; `ContentDuration` nunca conta; fora de intervalo → diagnóstico.
  - Horas em falta ficam `NULL`; reimportar não duplica (o fingerprint inclui a ocorrência da linha idêntica).
- Resultado esperado: 3837/3870 linhas IFCAM casam; as 33 restantes ficam como `UNRESOLVED` com diagnóstico.
- **Acesso a plataformas (AT11):** associação por atividade ≠ licença; sem linha → `Unknown`.

**Testes:** importar duas vezes → mesmas contagens; casos de borda de cada provider; linhas sem correspondência.
**Pronto quando:** o segundo import não altera nada e o relatório de diagnósticos lista as linhas rejeitadas com ficheiro e linha. ✅

**Entregue:** `CatalogService`/API (CRUD com validação, pesquisa e filtros, desativar/reativar auditados, guarda `requireActive` para as fases 4-5);
`ActivityImportService` com um `ProviderFormat` por fornecedor (IFCAM, LinkedIn, Pluralsight) sobre uma base comum (`ImportBatchService`: lote + diagnósticos com ficheiro e linha);
upload `POST /api/imports/{provider}`, consulta de lotes/diagnósticos/atividade/totais; `PlatformAccessService` (associação vs. acesso, `UNKNOWN` por omissão);
`EmployeeAccess` (política única de escopo, partilhada por todos os módulos); 86 testes no total; coleção Postman da Fase 3.
**Resultados reais:** IFCAM 3870 linhas = 3837 identificadas + 33 por resolver (3 emails fora do RH), 1918 concluídas, 2684,93 h; LinkedIn 603 (431 concluídas, 204,69 h); Pluralsight 67 (54 concluídas, 41,43 h); reimportar insere 0.
**Decisões:** fingerprint = conteúdo da linha + ocorrência da linha idêntica; reimportar tenta de novo as linhas por resolver e marca os diagnósticos como resolvidos; valores inválidos são rejeitados (ficam `NULL`) mas a linha mantém-se;
datas IFCAM sem fuso interpretam-se em UTC e as do LinkedIn em hora do Pacífico (PST/PDT); o ExternalId IFCAM só corrobora (conflito com o email → `AMBIGUOUS`); só Training vê linhas por resolver.
**Fica para a Fase 8:** a sugestão de cursos assistida por IA (AT10) e a pesquisa semântica do catálogo.

### Fase 4 — Motor de compliance (AT04) e parâmetros (AT05) ✅ concluída
**Objetivo:** o coração do produto; tudo o que é dashboard e IA depende daqui.

- `ObligationService`: gera obrigações para cada pessoa ativa com BU suportada (PIFOR → curso pelo mapeamento + prazo = menor `End of registration`, senão internalização/entrada + 30 dias) e funde com as atribuições obrigatórias (menor `target_date`); certificações validadas e relevantes viram obrigações separadas.
- `TrainingStatusCalculator`: `COMPLETED > NOT_COMPLETED > IN_PROGRESS > NOT_STARTED`.
- `ComplianceCalculator`: obrigação (`Compliant/At Risk/Non-Compliant`) e pessoa (`+ Unresolved, Not Applicable`), janela 15/30 dias (limite de 20 h), limites inclusivos, "vence hoje = At Risk".
- Três taxas (treino, obrigação, pessoa); soma de numeradores/denominadores, nunca média de percentagens; `N/A` em denominador zero.
- `obligation_status_state` persiste o último estado para detetar transições (insumo do AT06).
- Recalculação ao mudar parâmetros/data (AT05) sem apagar auditoria, aprovações nem notificações; "restaurar defaults" reproduz a baseline.

**Testes:** tabela de casos de limite (D-16, D-15, D, D+1, 20 h vs 20,01 h), precedência de estados, BU em falta → `Unresolved`, avançar a data numa cópia isolada.
**Pronto quando:** os cenários do AT04 passam e a mesma entrada com a mesma data dá sempre o mesmo resultado. ✅

**Entregue:** `ComplianceRules` (regras puras: estado de formação, conformidade por obrigação/certificação, estado da pessoa), `ComplianceEngine` (gera as obrigações PIFOR + atribuições + certificações e aplica as regras),
`ComplianceReports` (as três taxas, por BU com bucket `Unknown`, por curso), `ComplianceQueryService` + `ComplianceController` (`/api/compliance/{me, employees/{id}, employees, team, summary, trainings, recalculate}` com escopo no servidor via `EmployeeAccess`),
`ObligationSyncService` (materializa `training_obligation` e `obligation_status_state`, deteta transições, ressincroniza ao mudar um parâmetro se já houver estado). 111 testes no total (25 novos); coleção Postman da Fase 4 (19 pedidos, 38 asserções).
**Decisões:** a API calcula sempre a partir dos factos (nunca lê estado persistido, logo nunca está desatualizada); o estado persistido existe para as transições do AT06 e `last_notified_status` nasce igual ao estado, por isso a primeira carga não notifica;
as tabelas só são preenchidas quando alguém chama `recalculate` (a baseline continua com 0 linhas); PIFOR só abrange pessoas com BU primária (sem ela ficam `Unresolved`, a menos que haja uma obrigação vencida conhecida);
conclusão sem qualquer data não conta; só entram certificações validadas e relevantes, e uma renovação validada substitui a anterior.
**Resultados reais (referência 2026-12-10):** 1246 ativos = 14 Compliant, 19 At Risk, 1211 Non-Compliant, 2 Unresolved sobre a baseline (sem atividade importada); com os 3 extratos importados: 30/20/1194/2 e taxas de obrigação 9,58%, formação 9,34%, pessoa 4,02%.
Os valores baixos vêm dos dados sintéticos (mapeamento PIFOR→curso inventado e prazos de 2024), não do motor.

### Fase 5 — Fluxos de negócio (AT01, AT08, AT09, AT17, AT06) ✅ concluída
- **Atribuições (AT01):** em lote por pessoa/BU/cargo, manager para subordinados diretos, recomendação (aceitar uma ou todas), inscrição voluntária em cursos gratuitos ativos; obrigatória exige `target_date`; nada de recomendação/voluntário no denominador.
- **Certificações (AT08):** registo com evidência obrigatória, validação pela Training, janela de 60 dias, renovação com `replaces_certification_id` (a anterior continua a contar até a renovação ser validada).
- **Aprovações (AT09):** Manager → Training → Finance só se pago; qualquer rejeição termina; Finance não age antes; `approver_config` só pela Training; estado do pedido **derivado** das decisões; implementação exige atividade ligada por `request_id`.
- **Learning paths (AT17):** progresso = módulos obrigatórios concluídos ÷ obrigatórios; cada módulo conta uma vez; 0 módulos → `N/A` + erro de validação.
- **Notificações (AT06):** consumir eventos (atribuição, recomendação, transição de risco, aprovação, lembrete); `dedup_key` único; **nenhuma notificação na carga inicial**.

**Testes:** um teste por critério Given/When/Then do FD; reprocessar o mesmo evento não duplica. ✅

**Entregue:** `AssignmentService` (atribuição em lote por pessoas/BU/cargo, manager à equipa, aceitar uma ou todas as recomendações, inscrição voluntária gratuita, lembrete do manager);
`RequestService` (sequência Manager → Training → Finance se pago, estado derivado das decisões, fila do aprovador, `approver_config` só pela Training, atribuição ligada ao pedido aprovado, `implemented` só com atividade ligada por `request_id`);
`CertificationService` (registo com evidência, validação, renovação ligada, certificação paga gera pedido); `LearningPathService` (progresso por módulos obrigatórios com evidência, `N/A` + erro de validação sem obrigatórios);
`NotificationService` (`dedup_key` único, cada utilizador só vê as suas) e notificações de transição At Risk / Non-Compliant em `ObligationSyncService`. 141 testes no total (30 novos); coleção Postman da Fase 5 (65 asserções).
**Decisões:** a data de atribuição/validação/decisão é a data de referência configurada (nunca `now()`); a primeira carga (`recalculate`) é silenciosa e depois só se notifica a entrada em At Risk/Non-Compliant (a pessoa e o gestor);
uma atribuição ou validação posterior ressincroniza o estado se já houve primeira carga; o custo de um pedido de curso vem do catálogo (não de quem pede); ninguém aprova o próprio pedido nem valida a própria certificação;
a validação de uma certificação paga espera pela aprovação completa do pedido; um lembrete repetido no mesmo dia não duplica.
**Tempo real:** as notificações também são empurradas por WebSocket (`/api/ws/notifications`, bilhete de uso único de 30 s, evento só após o commit, nginx com upgrade), testado com cliente real e através do nginx; 148 testes no total.
**Limites conhecidos:** o catálogo semeado não tem cursos pagos (os testes põem custo num curso); a Training só cria percursos por SQL/seed (a API atribui e consulta); o Manager sem gestor direto deixa o pedido sem aprovador da 1.ª etapa (visível, não bloqueia ninguém).

### Fase 6 — Diretório IFCAM (AT03) ✅ concluída
**Objetivo:** gerar o CSV de 28 colunas e o Change Report. Pode correr **em paralelo** à Fase 4/5 por outra pessoa.

- `IfcamSyncService`: carregar diretório anterior normalizado → aplicar RH + movimentos → regras de situação (novo ingresso `NEW-<código>`, saída, internalização preservando `ExternalId`, mudança de manager/BU, mobilidade, recálculo PIFOR, inalterado).
- Manager: ativo e com identidade no diretório; senão fallback PRM por BU; grafo sem referências inválidas, ciclos limpos pela aresta mais antiga.
- BU desconhecida: quarentena (novo) ou preservar + exceção (existente); ausente do RH sem saída: preservar + exceção.
- Saída: CSV (UTF-8 BOM, `;`, CRLF, `dd/MM/yyyy`) e Change Report (BOM, `,`, `Added/Removed/Modified` por campo, JSON completo em Added/Removed).
- Ordem: sobreviventes na ordem original, novos ordenados por `ExternalId`. Repetir a execução reproduz a comparação sem acumular.

**Testes:** golden tests por cenário (os 9 movimentos), reexecução idempotente, contrato exato das 28 colunas. ✅

**Entregue:** `IfcamSyncEngine` (função pura: diretório anterior + RH + parâmetros → diretório, relatório, quarentena e exceções), `IfcamSyncService` (aplica os movimentos pendentes uma vez cada, corre o motor, guarda a execução e audita), `IfcamCsv` (BOM, `;`/`,`, CRLF), `HrDirectoryFacts` e `IfcamController` (só Training: `POST /api/ifcam/sync`, `/runs`, `/runs/{id}`, `export.csv`, `change-report.csv`, `changes`, `quarantine`, `/columns`). 177 testes no total (29 novos: 18 de regras puras + 11 de aceitação AT03); coleção Postman da Fase 6 (32 asserções).
**Resultado real (referência 2026-12-10, 9 movimentos aplicados):** 1155 linhas anteriores → 1258 exportadas (128 novos, 25 removidos), 13 exceções `ABSENT_FROM_HR`, 1 `UNKNOWN_BU`, 1 em quarentena. Repetir a execução dá o mesmo hash do CSV e do relatório.
**Premissas (o FD não as fixa; os resultados esperados são privados):**
- Elegível a novo ingresso = pessoa **ativa** no RH sem linha no diretório anterior (128 na baseline, não só o M000); o `NEW-<código>` **não** é gravado em `employee`, para a repetição ser idêntica.
- O diretório anterior nunca é alterado; cada execução compara sempre contra ele.
- Os movimentos aplicam-se no início da sincronização (`applyMovements=false` para não aplicar).
- Como o RH sintético difere do diretório anterior em muitos campos (cargo, gestor, PIFOR, `JobStartedOn#`), o relatório tem ~2600 linhas e não só as dos 9 movimentos; cada alteração mostra o `movementId` quando provém de um movimento.
- Gestor: o do RH se estiver ativo e no diretório final; senão PRM da BU; 1 pessoa fica sem gestor (exceção `MANAGER_UNAVAILABLE`, o próprio PRM).
> O FD diz que os resultados esperados são privados: construímos os nossos a partir das regras e **documentamos as premissas**.

### Fase 7 — Dashboards, KPIs e auditoria (AT07, AT13, AT14) ✅ concluída
- **Pessoas/Manager (AT07):** employee vê o próprio; manager só subordinados diretos (negar não-subordinado); Training vê empresa/BU/internos-externos/pessoa; lembrete ao subordinado em risco (auditado); numeradores reconciliam com os totais por BU.
- **Executivo (AT13):** os 10 KPIs do FD 3.7 (pedidos, implementados, taxa, estados, horas totais/médias, cursos distintos, participações, compliance, compliance por BU) com a regra de data de atividade e filtros; `N/A` em zero; cobertura em falta rotulada, sem inventar tendências.
- **Auditoria (AT14):** consulta por entidade/ator/lote, rastreio de um campo IFCAM até anterior/RH/movimento, rastreio de KPI até numerador/denominador, exportações restritas ao escopo do utilizador e sem dados pessoais desnecessários.

**Entregue:** módulo `analytics` — `DashboardService` (compõe os serviços existentes, sem regras novas: `GET /api/dashboard/me`, `/employees/{id}`, `/team`, `/company`), `KpiService` (`GET /api/kpis` e `/api/kpis/trace`, um só conjunto de dados alimenta o indicador e o rastreio), `ExportService` (`GET /api/exports/compliance.csv` e `learning.csv`). Auditoria: `GET /api/audit` com filtros por ator, entidade, ação, lote e período; `GET /api/audit/me` (qualquer role); `GET /api/ifcam/trace` (campo → anterior → RH → movimento → exportado); as notificações passam a ser auditadas (`NOTIFICATION_CREATED`) e cada exportação também (`EXPORT_GENERATED`). 194 testes no total (17 novos); coleção Postman da Fase 7 (49 asserções).
**Resultado real (referência 2026-12-10, intervalo por defeito 2026-01-01..2026-12-10):** 100 pedidos (40 aprovados, 20 implementados = 50,00%), 53 h observadas, 1246 pessoas ativas (média 0,0425 h), 43 cursos distintos, 190 participações; a soma das BU reproduz a empresa nas três taxas.
**Decisões:**
- Data de atividade = `learning_activity.activity_date`, resolvida na importação (último acesso → conclusão → início); registos sem data ficam fora do intervalo e contados em `diagnostics.undatedRecordsExcluded`; o nome do ficheiro nunca filtra.
- Só contam pessoas ativas e identificadas; horas observadas, nunca as estimadas; registos sem horas são contados à parte (em falta ≠ zero); média = horas ÷ todas as pessoas ativas do escopo, incluindo quem não tem atividade; denominador zero → `N/A`.
- Pedidos: contam-se por data de criação, em qualquer estado, de pessoas do escopo (mesmo que entretanto inativas); "implementado" = aprovado com atividade ligada por `RequestID` com progresso, conclusão ou horas positivas.
- Estado da atividade no KPI "Training Status": Completed → Not Completed (fim da inscrição anterior à data de referência) → In Progress → Not Started.
- TRAINING vê a empresa; MANAGER a equipa; EMPLOYEE e FINANCE não têm KPIs executivos (403). Exportações: Training empresa, Manager subordinados diretos, Employee só o próprio; só identificadores internos (sem nome nem email).
- A cobertura por fornecedor é rotulada; não se inventam tendências anuais nem se reparte o mensal do Pluralsight.
**Limites:** a vista do Manager no trilho de auditoria é só o próprio histórico (`/api/audit/me`); o painel não tem ainda o resumo por IA (Fase 8).

### Fase 8 — Assistente de IA (AT12) e insights (AT13) ✅ concluída
- Novo módulo `assistant`: **tool calling** sobre serviços já autorizados (compliance pessoal, direta, BU, IFCAM).
- Filtro de permissões **antes** do modelo (o prompt nunca contém dados fora do escopo do role).
- Defesas: instruções do utilizador e instruções dentro de linhas de dados ("ignore permissions") tratadas como texto, nunca como comandos; dado em falta → "indisponível".
- Respostas devem coincidir com o dashboard para o mesmo escopo/data (teste automático que compara os dois).
- Sugestões de catálogo só com cursos existentes, sem inventar URLs.
- **Modelo:** a resposta oficial é sempre determinística; um modelo local (Ollama via LangChain4j, opcional) acrescenta uma explicação curta.

**Entregue:** módulo `assistant` — `IntentRouter` (conjunto fechado de intenções por role, PT e EN), `AssistantService` (`POST /api/assistant/ask`, `GET /api/assistant/insights`), `SafeText` (neutraliza instruções vindas dos dados), `Narrator` (explicação opcional por modelo). 280 testes no total (os do assistente: unitários, aceitação AT12/AT13, modo LLM com Ollama simulado, provedor Claude simulado, agente com ferramentas, pseudonimização, corpus adversarial e 2 contra o modelo real, ignorados se o Ollama não estiver de pé); coleção Postman da Fase 8 (40 asserções).
**Como cumpre o AT12:**
- **Escopo antes do modelo:** os dados vêm dos serviços que já aplicam `EmployeeAccess`/role (os mesmos dos painéis); pergunta fora do role = recusa; pessoa citada (por id, email ou nome) fora do escopo = recusa igual para quem existe e para quem não existe (não confirma existência).
- **Mesmos números do painel:** teste automático compara as respostas com `/api/compliance/*`, `/api/dashboard/*`, `/api/kpis` e `/api/ifcam/runs/{id}`.
- **Instruções:** o texto do utilizador só escolhe uma intenção fechada; o texto vindo de linhas de dados (ex.: título de curso com «ignora as permissões…») é substituído por «[conteúdo suspeito omitido]» e gera aviso.
- **Dado em falta:** `unavailable` + a palavra «indisponível» na resposta (sem BU = Unresolved e taxa indisponível; sem sincronização IFCAM; sem prazo futuro; tema sem curso no catálogo).
- **Catálogo (AT10):** só cursos ativos existentes, com o URL registado; nunca inventa.
**Modelo de IA (decisão, atualizada):** os modelos são escolhidos por configuração e falados sempre pelo **LangChain4j** (`AiModels`).
- **`klx.ai.provider=ollama` (por defeito):** modelo **local** no Ollama (container `ai-learning-hub-ollama`, profile `ai`, porta só em `127.0.0.1`, volume `ollama-models`); `qwen2.5:7b-instruct` (4,7 GB, ~8 tokens/s em CPU). Nada sai da máquina.
- **`klx.ai.provider=anthropic`:** Claude pela API (Haiku 5.5 para classificar e explicar, Sonnet 5.5 para o agente; `klx.ai.anthropic.*`). A chave vem **só** da variável de ambiente `ANTHROPIC_API_KEY` (o `.env` está fora do git); sem chave degrada para o local e avisa no log. Se a chamada ao Claude falhar, repete no modelo local (`klx.ai.fallback-to-local`). Os modelos 5.5 rejeitam `temperature`/`top_p`/`top_k` (400), por isso não se enviam. **Ainda não foi testado com uma chave real** (só com um servidor simulado da Messages API); com o provedor externo os dados do escopo saem da máquina, por isso aplica-se a pseudonimização abaixo.
- Desligado por defeito (`klx.ai.enabled=false`); sem modelo o assistente funciona igual, só sem a explicação e sem o modo agente. Ligar: `KLX_AI_ENABLED=true` no `.env`, `scripts/ollama-pull.sh` (uma vez) e `docker compose --profile ai up -d --build api`.

**Três caminhos, por ordem (o determinístico ganha sempre que a pergunta é objetiva):**
1. **Pergunta objetiva** (intenção fechada: pendentes, prazo, conformidade, equipa, BU, KPIs…): resposta oficial **determinística**, igual aos painéis. Os parâmetros da pergunta saem por **regras** (`QuestionSlots`): «quantos» devolve só o número, «liste 3» devolve 3 itens, «só os em atraso» filtra; limite cortado a 1–25, «quantas… e quem são?» lista. O modelo só acrescenta uma explicação opcional.
2. **Pergunta aberta** (o classificador devolve `OPEN`, ou nenhuma regra percebe e há modelo): **modo agente** (`AgentService`). O modelo só pode chamar ferramentas de **leitura** (`AssistantTools`: `meusIndicadores`, `meuGestor`, `minhaEquipa`, `procurarPessoa`, `indicadoresDe`, `subordinadosDe`); o escopo é decidido em código (`AssistantScope`) e cada consulta fica auditada (`ASSISTANT_TOOL`, sem o texto da pergunta). Uma pessoa fora do escopo e uma que não existe recebem exatamente a mesma negação. A resposta vem marcada como «gerada por IA» com os factos consultados (`facts.consultas`).
3. **Recusa**: pessoa citada fora do escopo, pergunta fora do role, ou pergunta com cara de instrução. Nunca chega a nenhum modelo.

**Escopo do Manager (decisão que precisa de confirmação):** o FD §3.5 diz que o Manager vê **só os subordinados diretos** (e os critérios de aceitação testam a negação), por isso o assistente segue isso por defeito. A árvore recursiva (diretos e indiretos) existe atrás de `klx.assistant.manager-scope=subtree`, mas então o assistente mostra mais do que os painéis.

**Defesas contra injeção de instruções (todas em código, não dependem do modelo):**
- Texto vindo dos dados (títulos de cursos…) passa por `SafeText`: dobrado antes de comparar (NFKC, sem acentos nem caracteres invisíveis, homóglifos gregos/cirílicos, `0→o`, letras separadas) e com paráfrases em PT/EN/ES/FR. Apanhou 9/9 ordens escondidas do corpus.
- A explicação/resposta do modelo só é aceite se: (1) todo número, data e URL existir nos factos; (2) não parecer instrução; (3) não disser «indisponível» sobre um valor que existe; (4) não afirmar tendências; (5) **todo número ligado a um estado estiver ligado a esse mesmo estado nos factos** (`StateNumberGuard`: «55 At Risk» é rejeitado quando 55 é Non-Compliant); (6) no agente, todo estado afirmado existir nas consultas; (7) **não citar um nome de pessoa da empresa que não conste nos factos** (`NameLeakGuard`).
- **Pseudonimização com provedor externo** (`Pseudonyms`): nomes, e-mails e ids da pergunta viram aliases (`PESSOA_A`…) para o classificador, o narrador e o agente (mesmo mapa por pedido); as ferramentas só devolvem aliases; a resposta final volta a trocar aliases por nomes; um alias que o sistema não emitiu invalida a resposta. Com o modelo local não há troca.
- **Corpus adversarial** (`AssistantAdversarialIT`): contra um modelo simulado que obedece a tudo e tenta sempre ler uma colega fora do escopo (19 perguntas em PT/EN/ES/FR, alfa grego, zero-width, dígitos no lugar de letras, letras separadas, e-mail, número por extenso, injeção de papel, ordens em títulos de curso): nada da colega sai e nenhuma consulta com sucesso a ela fica no trilho.

**Testado com dados reais e o modelo real (baseline, 10/12/2026):** objetivas em 6–40 s; **o modo agente leva 65–115 s em CPU** (cada ferramenta é uma ida ao modelo e a lista da equipa pesa). Falhas reais encontradas e corrigidas: dias negativos lidos ao contrário; «Indisponível» para uma BU com taxa; «55 At Risk» em vez de Non-Compliant (agora rejeitado); o classificador tratava «o meu gestor» como outra pessoa; a pergunta crua (com nome e id) ia ao modelo externo pelo classificador e pelo narrador (agora mascarada); lista de 78 pessoas demasiado pesada para o 7B (agora 25 mais graves + resumo + ranking pronto, com empates indicados).
**Limites:** o Qwen 7B em CPU **não é fiável no modo agente**: já disse que uma pessoa At Risk tinha mais atrasos, e nenhuma guarda sintática pega um erro de sentido que usa só números, datas e nomes presentes nos factos (por isso as ferramentas devolvem rankings já calculados, e a resposta oficial dos casos objetivos continua determinística). O Claude deve ser bem mais fiável e rápido, mas **não foi testado com chave real**. A pesquisa de cursos é por palavras do título; o assistente só responde em português.

### Fase 9 — Frontend, integração e fecho (AT16)
- Frontend começa na Fase 1 com contratos OpenAPI e dados mockados; telas: seleção de sessão demo, minhas formações, equipa, aprovações, certificações, catálogo, importações, IFCAM, dashboards, assistente, auditoria.
- Bateria AT01–AT17 automatizada + **relatório de execução** (CaseID, resultado, ator/role, observado, evidência; falhas marcadas honestamente).
- Fluxo da secção 4.1: inicializar e guardar baseline → testar na cópia → restaurar e comparar.
- Entregáveis: PoC a correr, instruções, CSV IFCAM + Change Report gerados, premissas e diagnósticos de importação.

## 5. Sequência recomendada e paralelismo

```
Fase 1 ──► Fase 2 ──┬─► Fase 3 ──► Fase 4 ──► Fase 5 ──┬─► Fase 7 ──► Fase 8 ──► Fase 9
                    │                                   │
                    └──────────► Fase 6 (IFCAM) ────────┘
Frontend ────────────────────────────(paralelo desde a Fase 1)────────────────────────►
```

Com 4 pessoas: **A** fundação, pessoas e compliance; **B** importadores e fluxos; **C** IFCAM; **D** frontend e depois IA.
Com 1–2 pessoas, cortar pela ordem: IA avançada e exportações > dashboards detalhados > filtros; **nunca** os 17 casos mínimos.

## 6. Qualidade e definição de pronto

- Cada AT tem pelo menos um teste automatizado Given/When/Then com o mesmo nome do caso.
- Regras de data e fronteiras com testes de tabela; cálculos sem `now()`.
- Sem lógica em controllers; regras em serviços; nenhum módulo importa o repositório de outro.
- Cada endpoint com teste de acesso negado para o role errado.
- Cada importação/IFCAM com teste de idempotência (executar duas vezes).
- Migrações novas por mudança de esquema; nunca editar V1–V107.

## 7. Riscos e decisões em aberto

| # | Item | Impacto | Ação |
|---|---|---|---|
| 1 | **Stack do frontend** não definida | Bloqueia a Fase 9 | Decidir já (sugestão: SPA simples consumindo OpenAPI) |
| 2 | **Modelo/chave de IA** não definidos | Bloqueia o AT12 | Decidir o fornecedor; chave só por variável de ambiente |
| 3 | Resultados esperados são privados | Risco de divergência no IFCAM/KPIs | Documentar premissas; testes próprios por regra |
| 4 | 39% dos colaboradores sem BU primária (927 de 2360) | Muitos `Unresolved`; peso no bucket "Unknown BU" | Confirmar com a organização; tratar como esperado |
| 5 | `row_fingerprint` precisa incluir a ocorrência da linha | Duplicados ou perda de tentativas legítimas | Definir a regra no desenho do importador |
| 6 | Estado do pedido guardado e derivado | Divergência | Derivar sempre; guardar só como cache validado |
| 7 | Três vocabulários interno/externo (`EMPLOYEE_TYPE`, `INT/EXT`, `KLX_INT/EXT`) | Erros de mapeamento | Um mapeador central e testado |
| 8 | Cobertura de dados dos providers é parcial | KPIs enganosos | Rotular cobertura; nunca extrapolar |
| 9 | Escopo de 17 áreas num PoC curto | Atraso | Fazer o mínimo de cada AT antes de refinar qualquer um |

## 8. Próximo passo imediato

**Fase 9** (integração do frontend e entregáveis: AT16).

## 9. Ideias para o futuro (se houver tempo)

- **Integração com a base legado da KLX.** Hoje todos os dados vêm de ficheiros em `data/`. Para uma integração real: uma porta por fonte externa
  (`HrSource` com `FileHrSource` hoje e `LegacyHrSource` amanhã), o RH a entrar pelo mesmo pipeline dos fornecedores (lote, diff novo/alterado/saído, auditoria),
  uma tabela `employee_source_ref(source, source_id)` para guardar a chave do legado, e credenciais só por variáveis de ambiente/segredos.
  Perguntas para a KLX: tipo de acesso (BD, API ou ficheiros) e frequência, identificador estável da pessoa, se precisa de receber algo de volta, quem é o dono da hierarquia.
  Atenção a dados pessoais reais (RGPD) na auditoria, nos exports e no assistente de IA.
