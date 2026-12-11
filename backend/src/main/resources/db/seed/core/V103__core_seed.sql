-- Módulo core: carga inicial (ficheiros importados, parâmetros por defeito, auditoria e diagnósticos).
-- A carga inicial (is_initial_load = true) estabelece a baseline: NÃO gera notificações retroativas.

-- Um import_batch por ficheiro de origem (SHA-256 real do ficheiro do pacote)
INSERT INTO import_batch (file_name, file_kind, file_sha256, row_count, is_initial_load, status) VALUES
  ('KLx360_Employee_ 18 Nov 2026 15_15.xlsx', 'HR_REGISTER', '63dba3ab45bed313717180b51bc7b6faec9ed9ae4f24b347a4133ddff89a05a9', 2360, true, 'completed'),
  ('Referencial_IFCAM_Structure_2026.xlsx', 'IFCAM_STRUCTURE', '699483d4aebc4256395c35ae644a78630a7d7205fdef40165aed0bd009c34046', 19, true, 'completed'),
  ('IFCAM_PIFOR_Training_List_2026.xlsx', 'PIFOR_LIST', '3263bce60e876a6cfe57bcc90717c41d8f355431df52f5539d576045cb56ef07', 9, true, 'completed'),
  ('DetailsColonnes_FichierFluxAnnuaireIFCAM.xlsx', 'IFCAM_SPEC', '5a559e82071859974fe5fccdb72c0edbe625086ee30819c5c7d933a8e5d9574d', 28, true, 'completed'),
  ('generic_KLx_AC_PIFOR_20261106.csv', 'IFCAM_DIRECTORY_PREVIOUS', 'd89687c389297810a3482234904e6b8569719379e13ead57df1740fff3986d71', 1155, true, 'completed'),
  ('Employee_Contract_History.csv', 'CONTRACT_HISTORY', 'ab07a0fd49cb648dc726e4c93858f320c492a49362e494398eb5b269908cc42d', 321, true, 'completed'),
  ('Employee_Movements.csv', 'MOVEMENTS', 'da5b7be292500cec70cc855b86238f4f1a626d1f9760aa6ce4706d2cea61b7b9', 9, true, 'completed'),
  ('Training_Catalogue.csv', 'CATALOGUE', 'fb02b56d45d165f74c462ead7c1e67e97aa9e6fe0a11ecb1a88e7d36aaca20c5', 385, true, 'completed'),
  ('PIFOR_Course_Mapping.csv', 'PIFOR_MAPPING', 'c20881140b296d0a7504a69d16a1c3dccc2da7acbeb92581cbb6c47f854cee00', 13, true, 'completed'),
  ('Training_Assignments.csv', 'ASSIGNMENTS', '21d268d13533ec69f9b96665d570b79fe31d462efa9bb5d61f6d92b2539299bd', 300, true, 'completed'),
  ('Training_Requests.csv', 'REQUESTS', '36832e9332161bae87e114debe62c553dddb67e2c397b0215d91204869474eaa', 100, true, 'completed'),
  ('Training_Approvals.csv', 'APPROVALS', '7b23e09fbfa36c00e1164d121d14ba1f75c18edb5782ebb97e22eff610fac1fc', 160, true, 'completed'),
  ('Certifications.csv', 'CERTIFICATIONS', '1818a86bd6a6737c62ca333ae542db83db4d6976c34b3c57c94fb188c16fad13', 60, true, 'completed'),
  ('Platform_Access.csv', 'PLATFORM_ACCESS', '1e79476408a12d5affbd8cd31767d268da6d22414696df4c4edd2414d9e44e8c', 100, true, 'completed'),
  ('Supplementary_Learning_Activity.csv', 'SUPPLEMENTARY_ACTIVITY', '864bce042b9ec911e6d87e4200bcdc9779c148480efa9fa06fb34c907383e58d', 190, true, 'completed'),
  ('Learning_Paths.csv', 'LEARNING_PATHS', '0ee27937b2e18321bcd1001f7b87f78a0edad4d22e96788730a99564dc443124', 5, true, 'completed'),
  ('Learning_Path_Assignments.csv', 'LEARNING_PATH_ASSIGNMENTS', 'da85d4c833a51b8cfb744b1c41c18143d0d96dbd35161c75921737049b722c87', 30, true, 'completed');

-- Parâmetros por defeito (FD 3.4); 'default_value' permite restaurar a baseline (AT05)
INSERT INTO app_config (key, value, default_value, description) VALUES
  ('reference_date', '"2026-12-10"'::jsonb, '"2026-12-10"'::jsonb, 'Data de referência dos cálculos (editável pela Training)'),
  ('reporting_interval', '{"start": "2026-01-01", "end": "2026-12-10"}'::jsonb, '{"start": "2026-01-01", "end": "2026-12-10"}'::jsonb, 'Intervalo de reporte; limitado à cobertura real dos providers'),
  ('movement_effective_date', '"2026-12-02"'::jsonb, '"2026-12-02"'::jsonb, 'Data efetiva dos movimentos de RH fornecidos'),
  ('short_course_max_hours', '20'::jsonb, '20'::jsonb, 'Curso curto: duração <= 20h; duração em falta usa a janela curta'),
  ('warning_window_short_days', '15'::jsonb, '15'::jsonb, 'Janela At Risk para cursos curtos (dias)'),
  ('warning_window_long_days', '30'::jsonb, '30'::jsonb, 'Janela At Risk para cursos > 20h (dias)'),
  ('certification_warning_days', '60'::jsonb, '60'::jsonb, 'Janela At Risk antes de expirar uma certificação (dias)'),
  ('currency', '"EUR"'::jsonb, '"EUR"'::jsonb, 'Moeda'),
  ('ifcam_default_language', '2'::jsonb, '2'::jsonb, 'Língua por defeito no diretório IFCAM (2 = inglês)'),
  ('ifcam_domain_external_id', '"462"'::jsonb, '"462"'::jsonb, 'Import_DomainExternalId para novos registos'),
  ('ifcam_new_external_id_prefix', '"NEW-"'::jsonb, '"NEW-"'::jsonb, 'Prefixo do ExternalId de novos colaboradores'),
  ('pifor_initial_deadline_days', '30'::jsonb, '30'::jsonb, 'Prazo inicial PIFOR (dias) quando não há End of registration'),
  ('at_risk_counts_as_compliant', 'true'::jsonb, 'true'::jsonb, 'At Risk conta como conforme nas taxas; mostrado em separado'),
  ('zero_denominator_display', '"N/A"'::jsonb, '"N/A"'::jsonb, 'Denominador zero devolve N/A, nunca 0%'),
  ('rate_decimals', '2'::jsonb, '2'::jsonb, 'Casas decimais nas taxas (cálculo com precisão total)'),
  ('hours_decimals', '4'::jsonb, '4'::jsonb, 'Casas decimais nas horas');

-- Auditoria da carga inicial
INSERT INTO audit_log (action, entity_type, entity_id, import_batch_id, details) VALUES
  ('INITIAL_LOAD', 'import_batch', 'KLx360_Employee_ 18 Nov 2026 15_15.xlsx', (SELECT import_batch_id FROM import_batch WHERE file_name = 'KLx360_Employee_ 18 Nov 2026 15_15.xlsx'), '{"file_kind": "HR_REGISTER", "rows": 2360}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Referencial_IFCAM_Structure_2026.xlsx', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Referencial_IFCAM_Structure_2026.xlsx'), '{"file_kind": "IFCAM_STRUCTURE", "rows": 19}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'IFCAM_PIFOR_Training_List_2026.xlsx', (SELECT import_batch_id FROM import_batch WHERE file_name = 'IFCAM_PIFOR_Training_List_2026.xlsx'), '{"file_kind": "PIFOR_LIST", "rows": 9}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'DetailsColonnes_FichierFluxAnnuaireIFCAM.xlsx', (SELECT import_batch_id FROM import_batch WHERE file_name = 'DetailsColonnes_FichierFluxAnnuaireIFCAM.xlsx'), '{"file_kind": "IFCAM_SPEC", "rows": 28}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'generic_KLx_AC_PIFOR_20261106.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'generic_KLx_AC_PIFOR_20261106.csv'), '{"file_kind": "IFCAM_DIRECTORY_PREVIOUS", "rows": 1155}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Employee_Contract_History.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Employee_Contract_History.csv'), '{"file_kind": "CONTRACT_HISTORY", "rows": 321}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Employee_Movements.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Employee_Movements.csv'), '{"file_kind": "MOVEMENTS", "rows": 9}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Training_Catalogue.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Training_Catalogue.csv'), '{"file_kind": "CATALOGUE", "rows": 385}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'PIFOR_Course_Mapping.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'PIFOR_Course_Mapping.csv'), '{"file_kind": "PIFOR_MAPPING", "rows": 13}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Training_Assignments.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Training_Assignments.csv'), '{"file_kind": "ASSIGNMENTS", "rows": 300}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Training_Requests.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Training_Requests.csv'), '{"file_kind": "REQUESTS", "rows": 100}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Training_Approvals.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Training_Approvals.csv'), '{"file_kind": "APPROVALS", "rows": 160}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Certifications.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Certifications.csv'), '{"file_kind": "CERTIFICATIONS", "rows": 60}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Platform_Access.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Platform_Access.csv'), '{"file_kind": "PLATFORM_ACCESS", "rows": 100}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Supplementary_Learning_Activity.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Supplementary_Learning_Activity.csv'), '{"file_kind": "SUPPLEMENTARY_ACTIVITY", "rows": 190}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Learning_Paths.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Learning_Paths.csv'), '{"file_kind": "LEARNING_PATHS", "rows": 5}'::jsonb),
  ('INITIAL_LOAD', 'import_batch', 'Learning_Path_Assignments.csv', (SELECT import_batch_id FROM import_batch WHERE file_name = 'Learning_Path_Assignments.csv'), '{"file_kind": "LEARNING_PATH_ASSIGNMENTS", "rows": 30}'::jsonb);

-- Diagnósticos da carga do RH (hierarquia de managers)
INSERT INTO import_diagnostic (severity, code, message, import_batch_id, source_row, employee_id, raw_record) VALUES
  ('INFO', 'MANAGER_NOT_IN_HR', '181 colaboradores com Manager Email ausente do registo de RH (manager externo/não resolvido; nunca concede acesso)', (SELECT import_batch_id FROM import_batch WHERE file_name = 'KLx360_Employee_ 18 Nov 2026 15_15.xlsx'), NULL, NULL, '{"count": 181}'::jsonb);
