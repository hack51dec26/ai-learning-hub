-- Módulo training: esquema (V5). Só FKs internas ao módulo; as FKs entre módulos estão em integration/V9.

CREATE TYPE assignment_type AS ENUM ('MANDATORY', 'RECOMMENDATION', 'VOLUNTARY');

CREATE TYPE request_state AS ENUM ('PENDING', 'APPROVED', 'REJECTED');

CREATE TYPE approval_role AS ENUM ('MANAGER', 'TRAINING', 'FINANCE');

CREATE TYPE approval_decision AS ENUM ('APPROVED', 'REJECTED');

CREATE TYPE validation_state AS ENUM ('PENDING', 'VALIDATED', 'REJECTED');

CREATE TYPE compliance_status AS ENUM ('COMPLIANT', 'AT_RISK', 'NON_COMPLIANT');

CREATE TABLE approver_config (
  approver_config_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  role               approval_role NOT NULL,
  employee_id        bigint NOT NULL,
  configured_by      bigint NOT NULL,
  configured_at      timestamptz NOT NULL DEFAULT now(),
  active             boolean NOT NULL DEFAULT true
);

CREATE TABLE training_assignment (
  assignment_id text PRIMARY KEY,
  employee_id   bigint NOT NULL,
  course_id     text   NOT NULL,
  type          assignment_type NOT NULL,
  assigned_date date NOT NULL,
  target_date   date,
  assigned_by   bigint,
  accepted_at   timestamptz,
  bulk_batch_id uuid,
  provenance    text,
  created_at    timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT mandatory_requires_target CHECK (type <> 'MANDATORY' OR target_date IS NOT NULL)
);

CREATE TABLE certification (
  certification_id           text PRIMARY KEY,
  employee_id                bigint NOT NULL,
  name                       text NOT NULL,
  issuer                     text,
  obtained_date              date,
  expiration_date            date,
  role_relevant              boolean NOT NULL DEFAULT false,
  validation_state           validation_state NOT NULL DEFAULT 'PENDING',
  evidence_reference         text NOT NULL,
  cost_eur                   numeric(12,2) NOT NULL DEFAULT 0,
  replaces_certification_id  text REFERENCES certification(certification_id),
  validated_by               bigint,
  validated_at               date,
  provenance                 text,
  created_at                 timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT cert_no_self_replace CHECK (replaces_certification_id IS DISTINCT FROM certification_id)
);

CREATE TABLE training_request (
  request_id               text PRIMARY KEY,
  employee_id              bigint NOT NULL,
  course_id                text,          -- anulável: pedido de certificação
  certification_id         text REFERENCES certification(certification_id),
  request_date             date NOT NULL,
  cost_eur                 numeric(12,2) NOT NULL DEFAULT 0,
  currency                 char(3) NOT NULL DEFAULT 'EUR',
  duration_hours           numeric(14,10),
  justification            text,
  cost_centre              text,
  state                    request_state NOT NULL DEFAULT 'PENDING',   -- cache derivado das aprovações
  resulting_assignment_id  text REFERENCES training_assignment(assignment_id),
  provenance               text,
  created_at               timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT request_has_target CHECK (course_id IS NOT NULL OR certification_id IS NOT NULL)
);

CREATE TABLE training_approval (
  approval_id          text PRIMARY KEY,
  request_id           text NOT NULL REFERENCES training_request(request_id),
  sequence             smallint NOT NULL CHECK (sequence BETWEEN 1 AND 3),
  role                 approval_role NOT NULL,
  decision             approval_decision NOT NULL,
  decision_date        date,
  approver_employee_id bigint,   -- NULL no seed: só o role é conhecido
  comment              text,
  provenance           text,
  UNIQUE (request_id, sequence),
  UNIQUE (request_id, role)
);

CREATE TABLE training_obligation (
  obligation_id    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  employee_id      bigint NOT NULL,
  course_id        text,
  certification_id text REFERENCES certification(certification_id),
  target_date      date,                                     -- certificação: expiration_date da validada vigente
  sources          text[] NOT NULL,                          -- PIFOR | ASSIGNMENT | CERTIFICATION (enum Java ObligationSource)
  pifor_code       text,
  assignment_id    text REFERENCES training_assignment(assignment_id),
  created_at       timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT obligation_course_xor_cert CHECK (num_nonnulls(course_id, certification_id) = 1),
  CONSTRAINT obligation_sources_valid CHECK (sources <@ ARRAY['PIFOR','ASSIGNMENT','CERTIFICATION'] AND cardinality(sources) > 0)
);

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

CREATE INDEX training_assignment_emp_idx ON training_assignment(employee_id);

CREATE INDEX certification_emp_idx ON certification(employee_id);

CREATE INDEX training_request_emp_idx ON training_request(employee_id);

CREATE UNIQUE INDEX training_obligation_emp_course_uk ON training_obligation(employee_id, course_id)
  WHERE course_id IS NOT NULL;

CREATE UNIQUE INDEX training_obligation_emp_cert_uk ON training_obligation(employee_id, certification_id)
  WHERE certification_id IS NOT NULL;
