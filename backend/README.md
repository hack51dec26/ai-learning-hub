# KLX Learning Hub — backend (fase 1: apenas entidades)

Monólito modular em Spring Boot 4.2 / Java 25 / Lombok. Por agora só há **entidades JPA**
(sem repositórios, serviços nem controllers). O esquema vem de `../schema.sql`; o Hibernate não o cria (`ddl-auto: none`).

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

## Correr

```bash
createdb klx_learning_hub && psql klx_learning_hub -f ../schema.sql
DB_URL=jdbc:postgresql://localhost:5432/klx_learning_hub DB_USER=... DB_PASSWORD=... mvn spring-boot:run
```

## Convenções de mapeamento

- Enums Java = enums nativos do Postgres, com o **mesmo nome de constante** (`@Enumerated(STRING)` + `NAMED_ENUM`).
  `IfcamCategory.KLX_INT` escreve `KLx_Int` no CSV via `getDirectoryValue()`.
- `jsonb` -> `Map<String,Object>` (`AppConfig` usa `JsonNode`, porque o valor pode ser escalar).
- `training_obligation.sources` é `text[]` no banco e `List<ObligationSource>` no Java.
- Nomes de coluna: `CamelCaseToUnderscoresNamingStrategy` do Spring (`primaryEmail` -> `primary_email`).
