-- Módulo activity: esquema (V6). Só FKs internas ao módulo; as FKs entre módulos estão em integration/V9.

CREATE TYPE activity_source AS ENUM ('IFCAM', 'LINKEDIN', 'PLURALSIGHT', 'SUPPLEMENTARY');

CREATE TYPE identity_status AS ENUM ('RESOLVED', 'UNRESOLVED', 'AMBIGUOUS');

CREATE TYPE access_state AS ENUM ('ACTIVE', 'INACTIVE');

CREATE TABLE learning_activity (
  activity_id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  source              activity_source NOT NULL,
  provider            provider NOT NULL,
  source_record_id    text,
  row_fingerprint     text NOT NULL,
  import_batch_id     bigint,
  source_row          integer,
  raw_email           text,
  employee_id         bigint,
  identity_status     identity_status NOT NULL DEFAULT 'UNRESOLVED',
  provider_content_id text,
  grouping_code       text,
  course_id           text,
  content_name        text,
  content_type        text,
  registration_start  date,
  registration_end    date,
  started_at          timestamptz,
  last_access_at      timestamptz,
  completed_at        timestamptz,
  activity_date       date,
  progress_percent    numeric(6,2) CHECK (progress_percent BETWEEN 0 AND 100),
  observed_hours      numeric(16,10),                         -- NULL = em falta (≠ 0)
  estimated_hours     numeric(16,10),
  is_completed        boolean NOT NULL DEFAULT false,
  request_id          text,
  period_label        text,
  raw_record          jsonb,
  UNIQUE (source, row_fingerprint)                           -- fingerprint deve incluir a ocorrência da linha idêntica
);

CREATE TABLE platform_access (
  access_id    text PRIMARY KEY,
  employee_id  bigint NOT NULL,
  provider     provider NOT NULL,
  state        access_state NOT NULL,
  renewal_date date,
  provenance   text,
  UNIQUE (employee_id, provider)
);

CREATE INDEX learning_activity_course_idx ON learning_activity(course_id);
