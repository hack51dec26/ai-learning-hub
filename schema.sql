-- KLX Learning Hub — PostgreSQL schema (reconstruído a partir de schema-diagram.md + 5 correções)
-- Correções aplicadas em relação ao diagrama original:
--   [C1] Proveniência de linha: import_batch_id + source_row em learning_activity, import_diagnostic e audit_log
--   [C2] Obrigações de certificação: training_obligation.certification_id (XOR com course_id)
--   [C3] Exceções IFCAM: import_diagnostic.ifcam_sync_run_id/external_id + tabela ifcam_quarantine
--   [C4] Fallback PRM por BU: business_unit.prm_fallback_external_id / prm_fallback_email
--   [C5] Transições de compliance: obligation_status_state (+ convenção de dedup_key em notification)

BEGIN;

-- ───────────────────────── Enums ─────────────────────────
-- Labels em UPPER_SNAKE = nomes das constantes Java (mapeamento @Enumerated(STRING) + NAMED_ENUM)
CREATE TYPE employee_type        AS ENUM ('INTERNAL', 'EXTERNAL');
CREATE TYPE provider             AS ENUM ('IFCAM', 'LINKEDIN', 'PLURALSIGHT');
CREATE TYPE activity_source      AS ENUM ('IFCAM', 'LINKEDIN', 'PLURALSIGHT', 'SUPPLEMENTARY');
CREATE TYPE identity_status      AS ENUM ('RESOLVED', 'UNRESOLVED', 'AMBIGUOUS');
CREATE TYPE assignment_type      AS ENUM ('MANDATORY', 'RECOMMENDATION', 'VOLUNTARY');
CREATE TYPE request_state        AS ENUM ('PENDING', 'APPROVED', 'REJECTED');
CREATE TYPE approval_role        AS ENUM ('MANAGER', 'TRAINING', 'FINANCE');
CREATE TYPE approval_decision    AS ENUM ('APPROVED', 'REJECTED');
CREATE TYPE validation_state     AS ENUM ('PENDING', 'VALIDATED', 'REJECTED');
CREATE TYPE access_state         AS ENUM ('ACTIVE', 'INACTIVE');            -- ausência de registo = Unknown
CREATE TYPE app_role             AS ENUM ('EMPLOYEE', 'MANAGER', 'TRAINING', 'FINANCE');
CREATE TYPE ifcam_category       AS ENUM ('KLX_INT', 'KLX_EXT');            -- no CSV IFCAM: KLx_Int / KLx_Ext
CREATE TYPE change_action        AS ENUM ('ADDED', 'REMOVED', 'MODIFIED');
CREATE TYPE compliance_status    AS ENUM ('COMPLIANT', 'AT_RISK', 'NON_COMPLIANT');
CREATE TYPE diagnostic_severity  AS ENUM ('INFO', 'WARNING', 'ERROR');
CREATE TYPE notification_type    AS ENUM ('MANDATORY_ASSIGNMENT', 'RECOMMENDATION', 'AT_RISK', 'NON_COMPLIANT',
                                          'APPROVAL_PENDING', 'APPROVAL_APPROVED', 'APPROVAL_REJECTED', 'MANAGER_REMINDER');

-- ───────────────────────── Pessoas e perfis ─────────────────────────
CREATE TABLE business_unit (
  bu_code                  text PRIMARY KEY,
  ifcam_structure          text NOT NULL UNIQUE,
  -- [C4] fallback PRM do manager por BU (referência de diretório; não concede permissões RBAC)
  prm_fallback_external_id text,
  prm_fallback_email       text
);

CREATE TABLE bu_alias (
  source_name text PRIMARY KEY,
  bu_code     text NOT NULL REFERENCES business_unit(bu_code)
);

CREATE TABLE employee (
  employee_id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  primary_email       text NOT NULL UNIQUE,            -- = "Email K Lx" (único preenchido no RH)
  full_name           text NOT NULL,
  short_name          text,
  employee_type       employee_type,
  internal_klx_code   text,
  external_klx_code   text,
  organization        text,
  primary_bu          text REFERENCES business_unit(bu_code),   -- NULL = Unknown/Unresolved
  primary_bu_raw      text,
  team                text,
  email               text,
  email_klx           text,
  client_email        text,
  profile             text,
  seniority           text,
  entry_date          date,
  internalization_date date,
  leave_date          date,
  hr_role             text,
  job_title           text,
  manager_name_raw    text,
  manager_email_raw   text,
  manager_id          bigint REFERENCES employee(employee_id),
  gender              text,
  date_of_birth       date,
  nationality         text,
  is_active_flag      boolean NOT NULL DEFAULT true,
  is_invited          boolean,
  ifcam_external_id   text UNIQUE,
  hr_extra            jsonb NOT NULL DEFAULT '{}'::jsonb,   -- Other Team, Windows, idiomas, skills, commentary
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT employee_no_self_manager CHECK (manager_id IS DISTINCT FROM employee_id)
);
CREATE INDEX employee_manager_idx ON employee(manager_id);
CREATE INDEX employee_primary_bu_idx ON employee(primary_bu);

CREATE TABLE employee_secondary_bu (
  employee_id bigint NOT NULL REFERENCES employee(employee_id) ON DELETE CASCADE,
  bu_name     text   NOT NULL,                              -- sem FK: pode ser BU não suportada
  PRIMARY KEY (employee_id, bu_name)
);

CREATE TABLE employee_email_alias (
  email       text PRIMARY KEY,
  employee_id bigint NOT NULL REFERENCES employee(employee_id) ON DELETE CASCADE,
  origin      text
);

CREATE TABLE employee_contract_history (
  contract_history_id  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  person_reference     text NOT NULL,                       -- no dataset = email da pessoa
  employee_id          bigint REFERENCES employee(employee_id),
  hr_source_row        integer,
  full_name            text,
  employee_type        employee_type,
  internal_klx_code    text,
  external_klx_code    text,
  business_unit        text,
  email                text,
  email_klx            text,
  entry_date           date,
  internalization_date date,
  leave_date           date,
  hr_role              text,
  manager_email        text,
  is_active            boolean,
  raw_record           jsonb
);
CREATE INDEX employee_contract_history_person_idx ON employee_contract_history(person_reference);

CREATE TABLE employee_movement (
  movement_id                 text PRIMARY KEY,             -- chave de idempotência
  scenario                    text NOT NULL,
  effective_date              date NOT NULL,
  employee_email_before       text,
  employee_external_id_before text,
  before_json                 jsonb NOT NULL DEFAULT '{}'::jsonb,
  after_json                  jsonb NOT NULL DEFAULT '{}'::jsonb,
  employee_id                 bigint REFERENCES employee(employee_id),
  applied_at                  timestamptz,
  provenance                  text
);

CREATE TABLE app_user_role (
  employee_id bigint   NOT NULL REFERENCES employee(employee_id) ON DELETE CASCADE,
  role        app_role NOT NULL,
  PRIMARY KEY (employee_id, role)
);

CREATE TABLE approver_config (
  approver_config_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  role               approval_role NOT NULL,
  employee_id        bigint NOT NULL REFERENCES employee(employee_id),
  configured_by      bigint NOT NULL REFERENCES employee(employee_id),
  configured_at      timestamptz NOT NULL DEFAULT now(),
  active             boolean NOT NULL DEFAULT true
);

-- ───────────────────────── Catálogo e PIFOR ─────────────────────────
CREATE TABLE course (
  course_id           text PRIMARY KEY,
  provider            provider NOT NULL,
  provider_content_id text NOT NULL,
  title               text NOT NULL,
  description         text,
  category            text,
  duration_hours      numeric(10,4),
  cost_eur            numeric(12,2) NOT NULL DEFAULT 0,
  active              boolean NOT NULL DEFAULT true,
  external_url        text,
  url_provenance      text,
  deactivated_at      timestamptz,
  deactivated_by      bigint REFERENCES employee(employee_id),
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now(),
  UNIQUE (provider, provider_content_id),
  CONSTRAINT course_active_requires_url CHECK (NOT active OR external_url IS NOT NULL)
);

CREATE TABLE pifor_target_group (
  target_group text PRIMARY KEY,
  int_or_ext   text NOT NULL,                                -- INT | EXT (ver mapeamento para ifcam_category)
  pifor_codes  text[] NOT NULL DEFAULT '{}'
);

CREATE TABLE pifor_rule (
  priority     integer PRIMARY KEY,
  category     ifcam_category NOT NULL,
  primary_bu   text NOT NULL,                                -- '*' = qualquer BU
  role_regex   text NOT NULL,
  target_group text NOT NULL REFERENCES pifor_target_group(target_group)
);

CREATE TABLE pifor_course_mapping (
  pifor_code            text PRIMARY KEY,
  course_id             text NOT NULL REFERENCES course(course_id),
  provider_content_id   text,
  initial_deadline_days integer NOT NULL DEFAULT 30,
  provenance            text
);

-- ───────────────────────── Sistema: importação / config ─────────────────────────
CREATE TABLE import_batch (
  import_batch_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  file_name       text NOT NULL,
  file_kind       text NOT NULL,
  file_sha256     text,
  row_count       integer,
  imported_at     timestamptz NOT NULL DEFAULT now(),
  imported_by     bigint REFERENCES employee(employee_id),
  is_initial_load boolean NOT NULL DEFAULT false,            -- carga inicial: sem notificações retroativas
  status          text NOT NULL DEFAULT 'completed'
);

CREATE TABLE app_config (
  key           text PRIMARY KEY,
  value         jsonb NOT NULL,
  default_value jsonb NOT NULL,
  description   text,
  updated_by    bigint REFERENCES employee(employee_id),
  updated_at    timestamptz NOT NULL DEFAULT now()
);

-- ───────────────────────── Diretório IFCAM ─────────────────────────
CREATE TABLE ifcam_output_column (
  position    smallint PRIMARY KEY,
  column_name text NOT NULL UNIQUE,
  spec        jsonb
);

CREATE TABLE ifcam_header_rename (
  previous_header  text PRIMARY KEY,
  canonical_header text NOT NULL REFERENCES ifcam_output_column(column_name)
);

CREATE TABLE ifcam_directory_previous (
  external_id text PRIMARY KEY,
  row_order   integer NOT NULL UNIQUE,
  fields      jsonb NOT NULL,
  raw_record  jsonb
);

CREATE TABLE ifcam_sync_run (
  run_id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  reference_date     date NOT NULL,
  run_by             bigint REFERENCES employee(employee_id),
  started_at         timestamptz NOT NULL DEFAULT now(),
  finished_at        timestamptz,
  output_csv_path    text,
  change_report_path text,
  summary            jsonb
);

CREATE TABLE ifcam_directory_export (
  run_id      bigint  NOT NULL REFERENCES ifcam_sync_run(run_id) ON DELETE CASCADE,
  row_order   integer NOT NULL,
  external_id text    NOT NULL,
  employee_id bigint REFERENCES employee(employee_id),
  fields      jsonb   NOT NULL,
  PRIMARY KEY (run_id, external_id),
  UNIQUE (run_id, row_order)
);

CREATE TABLE ifcam_change_report (
  change_id    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  run_id       bigint NOT NULL REFERENCES ifcam_sync_run(run_id) ON DELETE CASCADE,
  external_id  text   NOT NULL,
  action       change_action NOT NULL,
  field        text   NOT NULL,                              -- '*' em Added/Removed
  before_value text,
  after_value  text,
  movement_id  text REFERENCES employee_movement(movement_id)
);
CREATE INDEX ifcam_change_report_run_idx ON ifcam_change_report(run_id);

-- [C3] registos novos com BU desconhecida ficam em quarentena (não entram no export)
CREATE TABLE ifcam_quarantine (
  quarantine_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  run_id        bigint NOT NULL REFERENCES ifcam_sync_run(run_id) ON DELETE CASCADE,
  external_id   text,
  employee_id   bigint REFERENCES employee(employee_id),
  reason        text   NOT NULL,                             -- ex.: UNKNOWN_BU
  fields        jsonb,
  created_at    timestamptz NOT NULL DEFAULT now()
);

-- [C1][C3] diagnóstico com proveniência de linha e ligação opcional a uma execução IFCAM
CREATE TABLE import_diagnostic (
  diagnostic_id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  severity           diagnostic_severity NOT NULL,
  code               text NOT NULL,
  message            text NOT NULL,
  import_batch_id    bigint REFERENCES import_batch(import_batch_id),
  source_row         integer,                                -- [C1] linha no ficheiro de origem
  ifcam_sync_run_id  bigint REFERENCES ifcam_sync_run(run_id) ON DELETE CASCADE,   -- [C3]
  external_id        text,                                   -- [C3] ExternalId IFCAM afetado
  employee_id        bigint REFERENCES employee(employee_id),                      -- [C3]
  raw_record         jsonb,
  resolved           boolean NOT NULL DEFAULT false,
  created_at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX import_diagnostic_batch_idx ON import_diagnostic(import_batch_id);
CREATE INDEX import_diagnostic_run_idx   ON import_diagnostic(ifcam_sync_run_id);

-- ───────────────────────── Atribuições, pedidos e certificações ─────────────────────────
CREATE TABLE training_assignment (
  assignment_id text PRIMARY KEY,
  employee_id   bigint NOT NULL REFERENCES employee(employee_id),
  course_id     text   NOT NULL REFERENCES course(course_id),
  type          assignment_type NOT NULL,
  assigned_date date NOT NULL,
  target_date   date,
  assigned_by   bigint REFERENCES employee(employee_id),
  accepted_at   timestamptz,
  bulk_batch_id uuid,
  provenance    text,
  created_at    timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT mandatory_requires_target CHECK (type <> 'MANDATORY' OR target_date IS NOT NULL)
);
CREATE INDEX training_assignment_emp_idx ON training_assignment(employee_id);

CREATE TABLE certification (
  certification_id           text PRIMARY KEY,
  employee_id                bigint NOT NULL REFERENCES employee(employee_id),
  name                       text NOT NULL,
  issuer                     text,
  obtained_date              date,
  expiration_date            date,
  role_relevant              boolean NOT NULL DEFAULT false,
  validation_state           validation_state NOT NULL DEFAULT 'PENDING',
  evidence_reference         text NOT NULL,
  cost_eur                   numeric(12,2) NOT NULL DEFAULT 0,
  replaces_certification_id  text REFERENCES certification(certification_id),
  validated_by               bigint REFERENCES employee(employee_id),
  validated_at               date,
  provenance                 text,
  created_at                 timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT cert_no_self_replace CHECK (replaces_certification_id IS DISTINCT FROM certification_id)
);
CREATE INDEX certification_emp_idx ON certification(employee_id);

CREATE TABLE training_request (
  request_id               text PRIMARY KEY,
  employee_id              bigint NOT NULL REFERENCES employee(employee_id),
  course_id                text REFERENCES course(course_id),          -- anulável: pedido de certificação
  certification_id         text REFERENCES certification(certification_id),
  request_date             date NOT NULL,
  cost_eur                 numeric(12,2) NOT NULL DEFAULT 0,
  currency                 char(3) NOT NULL DEFAULT 'EUR',
  duration_hours           numeric(10,4),
  justification            text,
  cost_centre              text,
  state                    request_state NOT NULL DEFAULT 'PENDING',   -- cache derivado das aprovações
  resulting_assignment_id  text REFERENCES training_assignment(assignment_id),
  provenance               text,
  created_at               timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT request_has_target CHECK (course_id IS NOT NULL OR certification_id IS NOT NULL)
);
CREATE INDEX training_request_emp_idx ON training_request(employee_id);

CREATE TABLE training_approval (
  approval_id          text PRIMARY KEY,
  request_id           text NOT NULL REFERENCES training_request(request_id),
  sequence             smallint NOT NULL CHECK (sequence BETWEEN 1 AND 3),
  role                 approval_role NOT NULL,
  decision             approval_decision NOT NULL,
  decision_date        date,
  approver_employee_id bigint REFERENCES employee(employee_id),   -- NULL no seed: só o role é conhecido
  comment              text,
  provenance           text,
  UNIQUE (request_id, sequence),
  UNIQUE (request_id, role)
);

-- [C2] obrigação de curso OU de certificação (exatamente uma das duas)
CREATE TABLE training_obligation (
  obligation_id    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  employee_id      bigint NOT NULL REFERENCES employee(employee_id),
  course_id        text REFERENCES course(course_id),
  certification_id text REFERENCES certification(certification_id),
  target_date      date,                                     -- certificação: expiration_date da validada vigente
  sources          text[] NOT NULL,                          -- PIFOR | ASSIGNMENT | CERTIFICATION (enum Java ObligationSource)
  pifor_code       text REFERENCES pifor_course_mapping(pifor_code),
  assignment_id    text REFERENCES training_assignment(assignment_id),
  created_at       timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT obligation_course_xor_cert CHECK (num_nonnulls(course_id, certification_id) = 1),
  CONSTRAINT obligation_sources_valid CHECK (sources <@ ARRAY['PIFOR','ASSIGNMENT','CERTIFICATION'] AND cardinality(sources) > 0)
);
CREATE UNIQUE INDEX training_obligation_emp_course_uk ON training_obligation(employee_id, course_id)
  WHERE course_id IS NOT NULL;
CREATE UNIQUE INDEX training_obligation_emp_cert_uk ON training_obligation(employee_id, certification_id)
  WHERE certification_id IS NOT NULL;

-- [C5] último estado de compliance conhecido por obrigação, para detetar transições (AT06).
-- A carga inicial semeia esta tabela SEM gerar notificações (import_batch.is_initial_load).
-- Fluxo: recalcular → se compliance_status mudou para AT_RISK / NON_COMPLIANT → inserir notification
-- com dedup_key = 'transition:<obligation_id>:<status>:<target_date>' (ON CONFLICT DO NOTHING) → atualizar esta linha.
CREATE TABLE obligation_status_state (
  obligation_id          bigint PRIMARY KEY REFERENCES training_obligation(obligation_id) ON DELETE CASCADE,
  compliance_status      compliance_status NOT NULL,
  evaluated_on           date NOT NULL,                      -- data de referência da última avaliação
  status_since           date NOT NULL,
  last_notified_status   compliance_status,
  updated_at             timestamptz NOT NULL DEFAULT now()
);

-- ───────────────────────── Atividade e acesso ─────────────────────────
CREATE TABLE learning_activity (
  activity_id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  source              activity_source NOT NULL,
  provider            provider NOT NULL,
  source_record_id    text,
  row_fingerprint     text NOT NULL,
  import_batch_id     bigint REFERENCES import_batch(import_batch_id),     -- [C1]
  source_row          integer,                                             -- [C1]
  raw_email           text,
  employee_id         bigint REFERENCES employee(employee_id),
  identity_status     identity_status NOT NULL DEFAULT 'UNRESOLVED',
  provider_content_id text,
  grouping_code       text,
  course_id           text REFERENCES course(course_id),
  content_name        text,
  content_type        text,
  registration_start  date,
  registration_end    date,
  started_at          timestamptz,
  last_access_at      timestamptz,
  completed_at        timestamptz,
  activity_date       date,
  progress_percent    numeric(6,2) CHECK (progress_percent BETWEEN 0 AND 100),
  observed_hours      numeric(12,4),                         -- NULL = em falta (≠ 0)
  estimated_hours     numeric(12,4),
  is_completed        boolean NOT NULL DEFAULT false,
  request_id          text REFERENCES training_request(request_id),
  period_label        text,
  raw_record          jsonb,
  UNIQUE (source, row_fingerprint)                           -- fingerprint deve incluir a ocorrência da linha idêntica
);
CREATE INDEX learning_activity_emp_idx    ON learning_activity(employee_id);
CREATE INDEX learning_activity_course_idx ON learning_activity(course_id);
CREATE INDEX learning_activity_batch_idx  ON learning_activity(import_batch_id);

CREATE TABLE platform_access (
  access_id    text PRIMARY KEY,
  employee_id  bigint NOT NULL REFERENCES employee(employee_id),
  provider     provider NOT NULL,
  state        access_state NOT NULL,
  renewal_date date,
  provenance   text,
  UNIQUE (employee_id, provider)
);

-- ───────────────────────── Trilhas de aprendizagem ─────────────────────────
CREATE TABLE learning_path (
  path_id   text PRIMARY KEY,
  path_name text NOT NULL
);

CREATE TABLE learning_path_module (
  module_id text PRIMARY KEY,
  path_id   text NOT NULL REFERENCES learning_path(path_id),
  course_id text NOT NULL REFERENCES course(course_id),
  mandatory boolean NOT NULL DEFAULT true,
  sequence  integer NOT NULL,
  UNIQUE (path_id, sequence)
);

CREATE TABLE learning_path_assignment (
  path_assignment_id text PRIMARY KEY,
  employee_id        bigint NOT NULL REFERENCES employee(employee_id),
  path_id            text   NOT NULL REFERENCES learning_path(path_id),
  assigned_date      date,
  target_date        date,
  provenance         text,
  UNIQUE (employee_id, path_id)
);

-- ───────────────────────── Notificações e auditoria ─────────────────────────
CREATE TABLE notification (
  notification_id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  recipient_employee_id bigint NOT NULL REFERENCES employee(employee_id),
  recipient_role        app_role NOT NULL,
  type                  notification_type NOT NULL,
  entity_type           text,
  entity_id             text,
  dedup_key             text UNIQUE,                         -- ex.: 'transition:<obligation_id>:<status>:<target_date>'
  message               text NOT NULL,
  created_by            bigint REFERENCES employee(employee_id),
  created_at            timestamptz NOT NULL DEFAULT now(),
  read_at               timestamptz
);
CREATE INDEX notification_recipient_idx ON notification(recipient_employee_id, read_at);

CREATE TABLE audit_log (
  audit_id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  occurred_at       timestamptz NOT NULL DEFAULT now(),
  actor_employee_id bigint REFERENCES employee(employee_id),
  actor_role        app_role,
  action            text NOT NULL,
  entity_type       text,
  entity_id         text,
  import_batch_id   bigint REFERENCES import_batch(import_batch_id),   -- [C1]
  source_row        integer,                                           -- [C1]
  before_value      jsonb,
  after_value       jsonb,
  details           jsonb
);
CREATE INDEX audit_log_entity_idx ON audit_log(entity_type, entity_id);

COMMIT;
