-- Integração (V9): TODAS as chaves estrangeiras entre módulos, num só ficheiro.
-- Ao separar um módulo em microsserviço, as linhas em que ele aparece deixam de existir (integridade passa a ser da aplicação).


-- activity -> outros módulos
ALTER TABLE learning_activity ADD CONSTRAINT fk_learning_activity_import_batch_id FOREIGN KEY (import_batch_id) REFERENCES import_batch(import_batch_id);  -- activity -> core
ALTER TABLE learning_activity ADD CONSTRAINT fk_learning_activity_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- activity -> people
ALTER TABLE learning_activity ADD CONSTRAINT fk_learning_activity_course_id FOREIGN KEY (course_id) REFERENCES course(course_id);  -- activity -> catalog
ALTER TABLE learning_activity ADD CONSTRAINT fk_learning_activity_request_id FOREIGN KEY (request_id) REFERENCES training_request(request_id);  -- activity -> training
ALTER TABLE platform_access ADD CONSTRAINT fk_platform_access_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- activity -> people

-- catalog -> outros módulos
ALTER TABLE course ADD CONSTRAINT fk_course_deactivated_by FOREIGN KEY (deactivated_by) REFERENCES employee(employee_id);  -- catalog -> people

-- core -> outros módulos
ALTER TABLE app_config ADD CONSTRAINT fk_app_config_updated_by FOREIGN KEY (updated_by) REFERENCES employee(employee_id);  -- core -> people
ALTER TABLE audit_log ADD CONSTRAINT fk_audit_log_actor_employee_id FOREIGN KEY (actor_employee_id) REFERENCES employee(employee_id);  -- core -> people
ALTER TABLE import_batch ADD CONSTRAINT fk_import_batch_imported_by FOREIGN KEY (imported_by) REFERENCES employee(employee_id);  -- core -> people
ALTER TABLE import_diagnostic ADD CONSTRAINT fk_import_diagnostic_ifcam_sync_run_id FOREIGN KEY (ifcam_sync_run_id) REFERENCES ifcam_sync_run(run_id) ON DELETE CASCADE;  -- core -> ifcam
ALTER TABLE import_diagnostic ADD CONSTRAINT fk_import_diagnostic_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- core -> people
ALTER TABLE notification ADD CONSTRAINT fk_notification_recipient_employee_id FOREIGN KEY (recipient_employee_id) REFERENCES employee(employee_id);  -- core -> people
ALTER TABLE notification ADD CONSTRAINT fk_notification_created_by FOREIGN KEY (created_by) REFERENCES employee(employee_id);  -- core -> people

-- ifcam -> outros módulos
ALTER TABLE ifcam_change_report ADD CONSTRAINT fk_ifcam_change_report_movement_id FOREIGN KEY (movement_id) REFERENCES employee_movement(movement_id);  -- ifcam -> people
ALTER TABLE ifcam_directory_export ADD CONSTRAINT fk_ifcam_directory_export_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- ifcam -> people
ALTER TABLE ifcam_quarantine ADD CONSTRAINT fk_ifcam_quarantine_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- ifcam -> people
ALTER TABLE ifcam_sync_run ADD CONSTRAINT fk_ifcam_sync_run_run_by FOREIGN KEY (run_by) REFERENCES employee(employee_id);  -- ifcam -> people

-- learningpath -> outros módulos
ALTER TABLE learning_path_assignment ADD CONSTRAINT fk_learning_path_assignment_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- learningpath -> people
ALTER TABLE learning_path_module ADD CONSTRAINT fk_learning_path_module_course_id FOREIGN KEY (course_id) REFERENCES course(course_id);  -- learningpath -> catalog

-- training -> outros módulos
ALTER TABLE approver_config ADD CONSTRAINT fk_approver_config_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- training -> people
ALTER TABLE approver_config ADD CONSTRAINT fk_approver_config_configured_by FOREIGN KEY (configured_by) REFERENCES employee(employee_id);  -- training -> people
ALTER TABLE certification ADD CONSTRAINT fk_certification_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- training -> people
ALTER TABLE certification ADD CONSTRAINT fk_certification_validated_by FOREIGN KEY (validated_by) REFERENCES employee(employee_id);  -- training -> people
ALTER TABLE training_approval ADD CONSTRAINT fk_training_approval_approver_employee_id FOREIGN KEY (approver_employee_id) REFERENCES employee(employee_id);  -- training -> people
ALTER TABLE training_assignment ADD CONSTRAINT fk_training_assignment_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- training -> people
ALTER TABLE training_assignment ADD CONSTRAINT fk_training_assignment_course_id FOREIGN KEY (course_id) REFERENCES course(course_id);  -- training -> catalog
ALTER TABLE training_assignment ADD CONSTRAINT fk_training_assignment_assigned_by FOREIGN KEY (assigned_by) REFERENCES employee(employee_id);  -- training -> people
ALTER TABLE training_obligation ADD CONSTRAINT fk_training_obligation_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- training -> people
ALTER TABLE training_obligation ADD CONSTRAINT fk_training_obligation_course_id FOREIGN KEY (course_id) REFERENCES course(course_id);  -- training -> catalog
ALTER TABLE training_obligation ADD CONSTRAINT fk_training_obligation_pifor_code FOREIGN KEY (pifor_code) REFERENCES pifor_course_mapping(pifor_code);  -- training -> catalog
ALTER TABLE training_request ADD CONSTRAINT fk_training_request_employee_id FOREIGN KEY (employee_id) REFERENCES employee(employee_id);  -- training -> people
ALTER TABLE training_request ADD CONSTRAINT fk_training_request_course_id FOREIGN KEY (course_id) REFERENCES course(course_id);  -- training -> catalog
