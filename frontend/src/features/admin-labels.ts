export const configLabels: Record<string, string> = {
  reference_date: 'Data de referência', reporting_interval: 'Período dos relatórios', movement_effective_date: 'Data dos movimentos de RH',
  short_course_max_hours: 'Duração máxima de uma formação curta', warning_window_short_days: 'Aviso para formações curtas',
  warning_window_long_days: 'Aviso para formações longas', certification_warning_days: 'Aviso de expiração de certificações',
  currency: 'Moeda', ifcam_default_language: 'Idioma predefinido do IFCAM', ifcam_domain_external_id: 'Domínio externo do IFCAM',
  ifcam_new_external_id_prefix: 'Prefixo para novos identificadores IFCAM', pifor_initial_deadline_days: 'Prazo inicial PIFOR',
  at_risk_counts_as_compliant: 'Incluir formações em risco na taxa de compliance', zero_denominator_display: 'Etiqueta para taxas sem dados',
  rate_decimals: 'Casas decimais das taxas', hours_decimals: 'Casas decimais das horas',
}

export const auditActions: Record<string, string> = {
  INITIAL_LOAD: 'Carga inicial', APPROVERS_CONFIGURED: 'Responsáveis configurados', ASSIGNMENT_CREATED: 'Formação atribuída',
  ASSISTANT_QUESTION: 'Pergunta ao assistente', CERTIFICATION_REGISTERED: 'Certificação registada', CERTIFICATION_VALIDATED: 'Certificação validada',
  CERTIFICATION_REJECTED: 'Certificação rejeitada', COURSE_CREATED: 'Formação criada', COURSE_DEACTIVATED: 'Formação desativada',
  COURSE_REACTIVATED: 'Formação reativada', COURSE_UPDATED: 'Formação atualizada', EXPORT_GENERATED: 'Exportação gerada',
  IFCAM_SYNC_RUN: 'Diretório IFCAM sincronizado', LEARNING_PATH_ASSIGNED: 'Percurso atribuído', MOVEMENT_APPLIED: 'Movimento aplicado',
  NOTIFICATION_CREATED: 'Notificação criada', RECOMMENDATION_ACCEPTED: 'Recomendação aceite', REMINDER_SENT: 'Lembrete enviado',
  REQUEST_DECISION: 'Decisão registada', REQUEST_SUBMITTED: 'Pedido submetido', VOLUNTARY_ENROLMENT: 'Inscrição voluntária',
  IMPORT_COMPLETED: 'Importação concluída', CONFIG_UPDATED: 'Parâmetro atualizado', CONFIG_RESET: 'Parâmetro reposto',
  COMPLIANCE_RECALCULATED: 'Compliance recalculado',
}

export const auditEntities: Record<string, string> = {
  import_batch: 'Importação', course: 'Formação', certification: 'Certificação', training_request: 'Pedido',
  training_assignment: 'Atribuição', app_config: 'Parâmetro', notification: 'Notificação', approver_config: 'Responsáveis',
  employee: 'Colaborador', employee_movement: 'Movimento de RH', ifcam_sync: 'Sincronização IFCAM', ifcam_sync_run: 'Sincronização IFCAM',
  assistant: 'Assistente', export: 'Exportação', learning_path_assignment: 'Percurso de aprendizagem',
}

export const movementLabels: Record<string, string> = {
  'New Joiner': 'Admissão', Departure: 'Saída', Internalization: 'Integração interna', 'Manager Change': 'Mudança de chefia',
  'BU Change': 'Mudança de Business Unit', 'Employee Data Change': 'Atualização de dados', 'Internal Mobility': 'Mobilidade interna',
  'PIFOR Recalculation': 'Recálculo PIFOR', Unchanged: 'Sem alterações',
}
export const fieldLabels: Record<string, string> = {
  'Full Name': 'Nome completo', 'Short Name': 'Nome curto', 'Employee Type': 'Tipo de vínculo', 'Internal KLx': 'Código interno',
  'External KLx': 'Código externo', 'Business Unit': 'Business Unit', Team: 'Equipa', Manager: 'Chefia', 'Manager Email': 'E-mail da chefia',
  'Email K Lx': 'E-mail KLX', 'Is Active': 'Estado de atividade', Role: 'Função', 'Job Title': 'Função',
  'Entry Date': 'Data de entrada', 'Leave Date': 'Data de saída', 'Internalization Date': 'Data de integração',
  Organization: 'Organização', 'Date Of Birth': 'Data de nascimento', Profile: 'Perfil', Seniority: 'Nível de experiência',
}
