-- Módulo ifcam: esquema (V8). Só FKs internas ao módulo; as FKs entre módulos estão em integration/V9.

CREATE TYPE change_action AS ENUM ('ADDED', 'REMOVED', 'MODIFIED');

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
  run_by             bigint,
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
  employee_id bigint,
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
  movement_id  text
);

CREATE TABLE ifcam_quarantine (
  quarantine_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  run_id        bigint NOT NULL REFERENCES ifcam_sync_run(run_id) ON DELETE CASCADE,
  external_id   text,
  employee_id   bigint,
  reason        text   NOT NULL,                             -- ex.: UNKNOWN_BU
  fields        jsonb,
  created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX ifcam_change_report_run_idx ON ifcam_change_report(run_id);
