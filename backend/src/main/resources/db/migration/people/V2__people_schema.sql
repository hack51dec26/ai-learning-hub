-- Módulo people: esquema (V2). Só FKs internas ao módulo; as FKs entre módulos estão em integration/V9.

CREATE TYPE employee_type AS ENUM ('INTERNAL', 'EXTERNAL');

CREATE TABLE business_unit (
  bu_code                  text PRIMARY KEY,
  ifcam_structure          text NOT NULL UNIQUE,
  -- fallback PRM do manager por BU (referência de diretório; não concede permissões RBAC)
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

CREATE INDEX employee_manager_idx ON employee(manager_id);

CREATE INDEX employee_primary_bu_idx ON employee(primary_bu);

CREATE INDEX employee_contract_history_person_idx ON employee_contract_history(person_reference);
