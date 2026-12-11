-- Módulo core: esquema (V4). Só FKs internas ao módulo; as FKs entre módulos estão em integration/V9.

CREATE TYPE diagnostic_severity AS ENUM ('INFO', 'WARNING', 'ERROR');

CREATE TYPE notification_type AS ENUM ('MANDATORY_ASSIGNMENT', 'RECOMMENDATION', 'AT_RISK', 'NON_COMPLIANT', 'APPROVAL_PENDING', 'APPROVAL_APPROVED', 'APPROVAL_REJECTED', 'MANAGER_REMINDER');

CREATE TABLE import_batch (
  import_batch_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  file_name       text NOT NULL,
  file_kind       text NOT NULL,
  file_sha256     text,
  row_count       integer,
  imported_at     timestamptz NOT NULL DEFAULT now(),
  imported_by     bigint,
  is_initial_load boolean NOT NULL DEFAULT false,            -- carga inicial: sem notificações retroativas
  status          text NOT NULL DEFAULT 'completed'
);

CREATE TABLE app_config (
  key           text PRIMARY KEY,
  value         jsonb NOT NULL,
  default_value jsonb NOT NULL,
  description   text,
  updated_by    bigint,
  updated_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE import_diagnostic (
  diagnostic_id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  severity           diagnostic_severity NOT NULL,
  code               text NOT NULL,
  message            text NOT NULL,
  import_batch_id    bigint REFERENCES import_batch(import_batch_id),
  source_row         integer,                                -- linha no ficheiro de origem
  ifcam_sync_run_id  bigint,
  external_id        text,                                   -- ExternalId IFCAM afetado
  employee_id        bigint,
  raw_record         jsonb,
  resolved           boolean NOT NULL DEFAULT false,
  created_at         timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE notification (
  notification_id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  recipient_employee_id bigint NOT NULL,
  recipient_role        app_role NOT NULL,
  type                  notification_type NOT NULL,
  entity_type           text,
  entity_id             text,
  dedup_key             text UNIQUE,                         -- ex.: 'transition:<obligation_id>:<status>:<target_date>'
  message               text NOT NULL,
  created_by            bigint,
  created_at            timestamptz NOT NULL DEFAULT now(),
  read_at               timestamptz
);

CREATE TABLE audit_log (
  audit_id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  occurred_at       timestamptz NOT NULL DEFAULT now(),
  actor_employee_id bigint,
  actor_role        app_role,
  action            text NOT NULL,
  entity_type       text,
  entity_id         text,
  import_batch_id   bigint REFERENCES import_batch(import_batch_id),
  source_row        integer,
  before_value      jsonb,
  after_value       jsonb,
  details           jsonb
);

CREATE INDEX import_diagnostic_batch_idx ON import_diagnostic(import_batch_id);

CREATE INDEX notification_recipient_idx ON notification(recipient_employee_id, read_at);

CREATE INDEX audit_log_entity_idx ON audit_log(entity_type, entity_id);
