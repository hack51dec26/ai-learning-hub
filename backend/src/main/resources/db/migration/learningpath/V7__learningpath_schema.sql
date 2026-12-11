-- Módulo learningpath: esquema (V7). Só FKs internas ao módulo; as FKs entre módulos estão em integration/V9.

CREATE TABLE learning_path (
  path_id   text PRIMARY KEY,
  path_name text NOT NULL
);

CREATE TABLE learning_path_module (
  module_id text PRIMARY KEY,
  path_id   text NOT NULL REFERENCES learning_path(path_id),
  course_id text NOT NULL,
  mandatory boolean NOT NULL DEFAULT true,
  sequence  integer NOT NULL,
  UNIQUE (path_id, sequence)
);

CREATE TABLE learning_path_assignment (
  path_assignment_id text PRIMARY KEY,
  employee_id        bigint NOT NULL,
  path_id            text   NOT NULL REFERENCES learning_path(path_id),
  assigned_date      date,
  target_date        date,
  provenance         text,
  UNIQUE (employee_id, path_id)
);
