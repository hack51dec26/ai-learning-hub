-- Módulo catalog: esquema (V3). Só FKs internas ao módulo; as FKs entre módulos estão em integration/V9.

CREATE TYPE ifcam_category AS ENUM ('KLX_INT', 'KLX_EXT');

CREATE TABLE course (
  course_id           text PRIMARY KEY,
  provider            provider NOT NULL,
  provider_content_id text NOT NULL,
  title               text NOT NULL,
  description         text,
  category            text,
  duration_hours      numeric(14,10),
  cost_eur            numeric(12,2) NOT NULL DEFAULT 0,
  active              boolean NOT NULL DEFAULT true,
  external_url        text,
  url_provenance      text,
  deactivated_at      timestamptz,
  deactivated_by      bigint,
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
