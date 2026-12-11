# Esquema do banco — diagramas Mermaid

Alinhado com as migrações Flyway (`backend/src/main/resources/db/migration`), incluindo as correções C1–C5. Cole cada bloco em https://mermaid.live ou num Markdown com suporte a Mermaid.

## Visão geral

```mermaid
flowchart LR
  subgraph pessoas["Pessoas e perfis"]
    direction TB
    employee[employee]
    employee_secondary_bu[employee_secondary_bu]
    employee_email_alias[employee_email_alias]
    employee_contract_history[employee_contract_history]
    employee_movement[employee_movement]
    business_unit[business_unit]
    bu_alias[bu_alias]
    app_user_role[app_user_role]
    approver_config[approver_config]
  end
  subgraph catalogo["Catálogo e PIFOR"]
    direction TB
    course[course]
    pifor_target_group[pifor_target_group]
    pifor_rule[pifor_rule]
    pifor_course_mapping[pifor_course_mapping]
  end
  subgraph atividade["Atividade e acesso"]
    direction TB
    learning_activity[learning_activity]
    platform_access[platform_access]
  end
  subgraph fluxos["Atribuições, pedidos e certificações"]
    direction TB
    training_assignment[training_assignment]
    training_obligation[training_obligation]
    obligation_status_state[obligation_status_state]
    training_request[training_request]
    training_approval[training_approval]
    certification[certification]
  end
  subgraph trilhas["Trilhas de aprendizagem"]
    direction TB
    learning_path[learning_path]
    learning_path_module[learning_path_module]
    learning_path_assignment[learning_path_assignment]
  end
  subgraph ifcam["Diretório IFCAM"]
    direction TB
    ifcam_output_column[ifcam_output_column]
    ifcam_header_rename[ifcam_header_rename]
    ifcam_directory_previous[ifcam_directory_previous]
    ifcam_sync_run[ifcam_sync_run]
    ifcam_directory_export[ifcam_directory_export]
    ifcam_change_report[ifcam_change_report]
    ifcam_quarantine[ifcam_quarantine]
  end
  subgraph sistema["Sistema: importação, config, notificações, auditoria"]
    direction TB
    import_batch[import_batch]
    import_diagnostic[import_diagnostic]
    app_config[app_config]
    notification[notification]
    audit_log[audit_log]
  end
  bu_alias --> business_unit
  employee --> business_unit
  employee_secondary_bu --> employee
  employee_email_alias --> employee
  employee_contract_history --> employee
  employee_movement --> employee
  app_user_role --> employee
  approver_config --> employee
  pifor_rule --> pifor_target_group
  pifor_course_mapping --> course
  learning_activity --> employee
  learning_activity --> course
  platform_access --> employee
  training_assignment --> employee
  training_assignment --> course
  training_obligation --> employee
  training_obligation --> course
  training_obligation --> pifor_course_mapping
  training_obligation --> training_assignment
  training_request --> employee
  training_request --> course
  training_request --> training_assignment
  learning_activity --> training_request
  training_approval --> training_request
  certification --> employee
  training_request --> certification
  learning_path_module --> learning_path
  learning_path_module --> course
  learning_path_assignment --> employee
  learning_path_assignment --> learning_path
  ifcam_header_rename --> ifcam_output_column
  ifcam_directory_export --> ifcam_sync_run
  ifcam_directory_export --> employee
  ifcam_change_report --> ifcam_sync_run
  ifcam_change_report --> employee_movement
  notification --> employee
  certification --> training_obligation
  training_obligation --> obligation_status_state
  learning_activity --> import_batch
  audit_log --> import_batch
  import_diagnostic --> import_batch
  import_diagnostic --> ifcam_sync_run
  ifcam_quarantine --> ifcam_sync_run
  ifcam_quarantine --> employee
```

## Pessoas e perfis

```mermaid
erDiagram
  employee {
    int8 employee_id PK
    text primary_email UK
    text full_name
    text short_name
    employee_type employee_type
    text internal_klx_code
    text external_klx_code
    text organization
    text primary_bu FK
    text primary_bu_raw
    text team
    text email
    text email_klx
    text client_email
    text profile
    text seniority
    date entry_date
    date internalization_date
    date leave_date
    text hr_role
    text job_title
    text manager_name_raw
    text manager_email_raw
    int8 manager_id FK
    text gender
    date date_of_birth
    text nationality
    bool is_active_flag
    bool is_invited
    text ifcam_external_id UK
    jsonb hr_extra
    timestamptz created_at
    timestamptz updated_at
  }
  employee_secondary_bu {
    int8 employee_id PK,FK
    text bu_name PK
  }
  employee_email_alias {
    text email PK
    int8 employee_id FK
    text origin
  }
  employee_contract_history {
    int8 contract_history_id PK
    text person_reference
    int8 employee_id FK
    int4 hr_source_row
    text full_name
    employee_type employee_type
    text internal_klx_code
    text external_klx_code
    text business_unit
    text email
    text email_klx
    date entry_date
    date internalization_date
    date leave_date
    text hr_role
    text manager_email
    bool is_active
    jsonb raw_record
  }
  employee_movement {
    text movement_id PK
    text scenario
    date effective_date
    text employee_email_before
    text employee_external_id_before
    jsonb before_json
    jsonb after_json
    int8 employee_id FK
    timestamptz applied_at
    text provenance
  }
  business_unit {
    text bu_code PK
    text ifcam_structure UK
    text prm_fallback_external_id
    text prm_fallback_email
  }
  bu_alias {
    text source_name PK
    text bu_code FK
  }
  app_user_role {
    int8 employee_id PK,FK
    app_role role PK
  }
  approver_config {
    int8 approver_config_id PK
    approval_role role
    int8 employee_id FK
    int8 configured_by FK
    timestamptz configured_at
    bool active
  }
  business_unit ||--o{ bu_alias : "bu_code"
  business_unit |o--o{ employee : "primary_bu"
  employee |o--o{ employee : "manager_id"
  employee ||--o{ employee_secondary_bu : "employee_id"
  employee ||--o{ employee_email_alias : "employee_id"
  employee |o--o{ employee_contract_history : "employee_id"
  employee |o--o{ employee_movement : "employee_id"
  employee ||--o{ app_user_role : "employee_id"
  employee ||--o{ approver_config : "employee_id"
  employee ||--o{ approver_config : "configured_by"
```

## Atribuições, pedidos e certificações

```mermaid
erDiagram
  training_assignment {
    text assignment_id PK
    int8 employee_id FK
    text course_id FK
    assignment_type type
    date assigned_date
    date target_date
    int8 assigned_by FK
    timestamptz accepted_at
    uuid bulk_batch_id
    text provenance
    timestamptz created_at
  }
  training_obligation {
    int8 obligation_id PK
    int8 employee_id FK,UK
    text course_id FK,UK "XOR certification_id"
    text certification_id FK,UK "XOR course_id"
    date target_date
    obligation_source[] sources
    text pifor_code FK
    text assignment_id FK
    timestamptz created_at
  }
  training_request {
    text request_id PK
    int8 employee_id FK
    text course_id FK
    text certification_id FK
    date request_date
    numeric cost_eur
    bpchar currency
    numeric duration_hours
    text justification
    text cost_centre
    request_state state
    text resulting_assignment_id FK
    text provenance
    timestamptz created_at
  }
  training_approval {
    text approval_id PK
    text request_id FK,UK
    int2 sequence UK
    approval_role role UK
    approval_decision decision
    date decision_date
    int8 approver_employee_id FK
    text comment
    text provenance
  }
  certification {
    text certification_id PK
    int8 employee_id FK
    text name
    text issuer
    date obtained_date
    date expiration_date
    bool role_relevant
    validation_state validation_state
    text evidence_reference
    numeric cost_eur
    text replaces_certification_id FK
    int8 validated_by FK
    date validated_at
    text provenance
    timestamptz created_at
  }
  obligation_status_state {
    int8 obligation_id PK,FK
    compliance_status compliance_status
    date evaluated_on
    date status_since
    compliance_status last_notified_status
    timestamptz updated_at
  }
  course {
    text course_id PK
  }
  employee {
    int8 employee_id PK
  }
  pifor_course_mapping {
    text pifor_code PK
  }
  employee ||--o{ training_assignment : "employee_id"
  course ||--o{ training_assignment : "course_id"
  employee |o--o{ training_assignment : "assigned_by"
  employee ||--o{ training_obligation : "employee_id"
  course ||--o{ training_obligation : "course_id"
  pifor_course_mapping |o--o{ training_obligation : "pifor_code"
  training_assignment |o--o{ training_obligation : "assignment_id"
  employee ||--o{ training_request : "employee_id"
  course |o--o{ training_request : "course_id"
  training_assignment |o--o{ training_request : "resulting_assignment_id"
  training_request ||--o{ training_approval : "request_id"
  employee |o--o{ training_approval : "approver_employee_id"
  employee ||--o{ certification : "employee_id"
  certification |o--o{ certification : "replaces_certification_id"
  employee |o--o{ certification : "validated_by"
  certification |o--o{ training_request : "certification_id"
  certification |o--o{ training_obligation : "certification_id"
  training_obligation ||--o| obligation_status_state : "obligation_id"
```

## Atividade e acesso

```mermaid
erDiagram
  learning_activity {
    int8 activity_id PK
    activity_source source UK
    provider provider
    text source_record_id
    text row_fingerprint UK
    int8 import_batch_id FK
    int4 source_row
    text raw_email
    int8 employee_id FK
    identity_status identity_status
    text provider_content_id
    text grouping_code
    text course_id FK
    text content_name
    text content_type
    date registration_start
    date registration_end
    timestamptz started_at
    timestamptz last_access_at
    timestamptz completed_at
    date activity_date
    numeric progress_percent
    numeric observed_hours
    numeric estimated_hours
    bool is_completed
    text request_id FK
    text period_label
    jsonb raw_record
  }
  platform_access {
    text access_id PK
    int8 employee_id FK,UK
    provider provider UK
    access_state state
    date renewal_date
    text provenance
  }
  course {
    text course_id PK
  }
  employee {
    int8 employee_id PK
  }
  training_request {
    text request_id PK
  }
  import_batch {
    int8 import_batch_id PK
  }
  employee |o--o{ learning_activity : "employee_id"
  course |o--o{ learning_activity : "course_id"
  employee ||--o{ platform_access : "employee_id"
  training_request |o--o{ learning_activity : "request_id"
  import_batch |o--o{ learning_activity : "import_batch_id"
```

## Catálogo e PIFOR

```mermaid
erDiagram
  course {
    text course_id PK
    provider provider UK
    text provider_content_id UK
    text title
    text description
    text category
    numeric duration_hours
    numeric cost_eur
    bool active
    text external_url
    text url_provenance
    timestamptz deactivated_at
    int8 deactivated_by FK
    timestamptz created_at
    timestamptz updated_at
  }
  pifor_target_group {
    text target_group PK
    text int_or_ext
    text[] pifor_codes
  }
  pifor_rule {
    int4 priority PK
    ifcam_category category
    text primary_bu
    text role_regex
    text target_group FK
  }
  pifor_course_mapping {
    text pifor_code PK
    text course_id FK
    text provider_content_id
    int4 initial_deadline_days
    text provenance
  }
  employee {
    int8 employee_id PK
  }
  employee |o--o{ course : "deactivated_by"
  pifor_target_group ||--o{ pifor_rule : "target_group"
  course ||--o{ pifor_course_mapping : "course_id"
```

## Trilhas de aprendizagem

```mermaid
erDiagram
  learning_path {
    text path_id PK
    text path_name
  }
  learning_path_module {
    text module_id PK
    text path_id FK,UK
    text course_id FK
    bool mandatory
    int4 sequence UK
  }
  learning_path_assignment {
    text path_assignment_id PK
    int8 employee_id FK,UK
    text path_id FK,UK
    date assigned_date
    date target_date
    text provenance
  }
  course {
    text course_id PK
  }
  employee {
    int8 employee_id PK
  }
  learning_path ||--o{ learning_path_module : "path_id"
  course ||--o{ learning_path_module : "course_id"
  employee ||--o{ learning_path_assignment : "employee_id"
  learning_path ||--o{ learning_path_assignment : "path_id"
```

## Diretório IFCAM

```mermaid
erDiagram
  ifcam_output_column {
    int2 position PK
    text column_name UK
    jsonb spec
  }
  ifcam_header_rename {
    text previous_header PK
    text canonical_header FK
  }
  ifcam_directory_previous {
    text external_id PK
    int4 row_order UK
    jsonb fields
    jsonb raw_record
  }
  ifcam_sync_run {
    int8 run_id PK
    date reference_date
    int8 run_by FK
    timestamptz started_at
    timestamptz finished_at
    text output_csv_path
    text change_report_path
    jsonb summary
  }
  ifcam_directory_export {
    int8 run_id PK,FK,UK
    int4 row_order UK
    text external_id PK
    int8 employee_id FK
    jsonb fields
  }
  ifcam_change_report {
    int8 change_id PK
    int8 run_id FK
    text external_id
    change_action action
    text field
    text before_value
    text after_value
    text movement_id FK
  }
  ifcam_quarantine {
    int8 quarantine_id PK
    int8 run_id FK
    text external_id
    int8 employee_id FK
    text reason
    jsonb fields
    timestamptz created_at
  }
  employee {
    int8 employee_id PK
  }
  employee_movement {
    text movement_id PK
  }
  ifcam_output_column ||--o{ ifcam_header_rename : "canonical_header"
  employee |o--o{ ifcam_sync_run : "run_by"
  ifcam_sync_run ||--o{ ifcam_directory_export : "run_id"
  employee |o--o{ ifcam_directory_export : "employee_id"
  ifcam_sync_run ||--o{ ifcam_change_report : "run_id"
  employee_movement |o--o{ ifcam_change_report : "movement_id"
  ifcam_sync_run ||--o{ ifcam_quarantine : "run_id"
  employee |o--o{ ifcam_quarantine : "employee_id"
```

## Sistema: importação, config, notificações, auditoria

```mermaid
erDiagram
  import_batch {
    int8 import_batch_id PK
    text file_name
    text file_kind
    text file_sha256
    int4 row_count
    timestamptz imported_at
    int8 imported_by FK
    bool is_initial_load
    text status
  }
  import_diagnostic {
    int8 diagnostic_id PK
    diagnostic_severity severity
    text code
    text message
    int8 import_batch_id FK
    int4 source_row
    int8 ifcam_sync_run_id FK
    text external_id
    int8 employee_id FK
    jsonb raw_record
    bool resolved
    timestamptz created_at
  }
  app_config {
    text key PK
    jsonb value
    jsonb default_value
    text description
    int8 updated_by FK
    timestamptz updated_at
  }
  notification {
    int8 notification_id PK
    int8 recipient_employee_id FK
    app_role recipient_role
    notification_type type
    text entity_type
    text entity_id
    text dedup_key UK
    text message
    int8 created_by FK
    timestamptz created_at
    timestamptz read_at
  }
  audit_log {
    int8 audit_id PK
    timestamptz occurred_at
    int8 actor_employee_id FK
    app_role actor_role
    text action
    text entity_type
    text entity_id
    int8 import_batch_id FK
    int4 source_row
    jsonb before_value
    jsonb after_value
    jsonb details
  }
  ifcam_sync_run {
    int8 run_id PK
  }
  employee {
    int8 employee_id PK
  }
  import_batch |o--o{ import_diagnostic : "import_batch_id"
  employee |o--o{ import_batch : "imported_by"
  employee |o--o{ app_config : "updated_by"
  employee ||--o{ notification : "recipient_employee_id"
  employee |o--o{ notification : "created_by"
  employee |o--o{ audit_log : "actor_employee_id"
  import_batch |o--o{ audit_log : "import_batch_id"
  ifcam_sync_run |o--o{ import_diagnostic : "ifcam_sync_run_id"
  employee |o--o{ import_diagnostic : "employee_id"
```

