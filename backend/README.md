# KLX Learning Hub — backend (entidades + Flyway)

Monólito modular em Spring Boot 4.2 / Java 25 / Lombok. Por agora só há **entidades JPA**
(sem repositórios, serviços nem controllers). O esquema vem das migrações Flyway; o Hibernate só o confere (`ddl-auto: validate`).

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

## Convenções de mapeamento

- Enums Java = enums nativos do Postgres, com o **mesmo nome de constante** (`@Enumerated(STRING)` + `NAMED_ENUM`).
  `IfcamCategory.KLX_INT` escreve `KLx_Int` no CSV via `getDirectoryValue()`.
- `jsonb` -> `Map<String,Object>` (`AppConfig` usa `JsonNode`, porque o valor pode ser escalar).
- `training_obligation.sources` é `text[]` no banco e `List<ObligationSource>` no Java.
- Nomes de coluna: `CamelCaseToUnderscoresNamingStrategy` do Spring (`primaryEmail` -> `primary_email`).
