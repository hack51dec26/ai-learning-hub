-- Módulo shared: esquema (V1). Só FKs internas ao módulo; as FKs entre módulos estão em integration/V9.

CREATE TYPE provider AS ENUM ('IFCAM', 'LINKEDIN', 'PLURALSIGHT');

CREATE TYPE app_role AS ENUM ('EMPLOYEE', 'MANAGER', 'TRAINING', 'FINANCE');
