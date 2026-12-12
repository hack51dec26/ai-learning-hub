export const configLabels: Record<string, string> = {
  reference_date: 'Reference date', reporting_interval: 'Reporting period', movement_effective_date: 'HR movement date',
  short_course_max_hours: 'Maximum duration for a short course', warning_window_short_days: 'Short-course warning window',
  warning_window_long_days: 'Long-course warning window', certification_warning_days: 'Certification expiry warning window',
  currency: 'Currency', ifcam_default_language: 'Default IFCAM language', ifcam_domain_external_id: 'IFCAM external domain',
  ifcam_new_external_id_prefix: 'Prefix for new IFCAM identifiers', pifor_initial_deadline_days: 'Initial PIFOR deadline',
  at_risk_counts_as_compliant: 'Count at-risk training as compliant', zero_denominator_display: 'Label for rates with no data',
  rate_decimals: 'Decimal places for rates', hours_decimals: 'Decimal places for hours',
}

export const auditActions: Record<string, string> = {
  INITIAL_LOAD: 'Initial load', APPROVERS_CONFIGURED: 'Approvers configured', ASSIGNMENT_CREATED: 'Training assigned',
  ASSISTANT_QUESTION: 'Assistant question', CERTIFICATION_REGISTERED: 'Certification registered', CERTIFICATION_VALIDATED: 'Certification validated',
  CERTIFICATION_REJECTED: 'Certification rejected', COURSE_CREATED: 'Course created', COURSE_DEACTIVATED: 'Course deactivated',
  COURSE_REACTIVATED: 'Course reactivated', COURSE_UPDATED: 'Course updated', EXPORT_GENERATED: 'Export generated',
  IFCAM_SYNC_RUN: 'IFCAM directory synchronised', LEARNING_PATH_ASSIGNED: 'Learning path assigned', MOVEMENT_APPLIED: 'Movement applied',
  NOTIFICATION_CREATED: 'Notification created', RECOMMENDATION_ACCEPTED: 'Recommendation accepted', REMINDER_SENT: 'Reminder sent',
  REQUEST_DECISION: 'Decision recorded', REQUEST_SUBMITTED: 'Request submitted', VOLUNTARY_ENROLMENT: 'Voluntary enrolment',
  IMPORT_COMPLETED: 'Import completed', CONFIG_UPDATED: 'Parameter updated', CONFIG_RESET: 'Parameter reset',
  COMPLIANCE_RECALCULATED: 'Compliance recalculated',
}

export const auditEntities: Record<string, string> = {
  import_batch: 'Import', course: 'Training', certification: 'Certification', training_request: 'Request',
  training_assignment: 'Assignment', app_config: 'Parameter', notification: 'Notification', approver_config: 'Approvers',
  employee: 'Employee', employee_movement: 'HR movement', ifcam_sync: 'IFCAM synchronisation', ifcam_sync_run: 'IFCAM synchronisation',
  assistant: 'Assistant', export: 'Export', learning_path_assignment: 'Learning path',
}

export const movementLabels: Record<string, string> = {
  'New Joiner': 'New joiner', Departure: 'Departure', Internalization: 'Internalisation', 'Manager Change': 'Manager change',
  'BU Change': 'Business unit change', 'Employee Data Change': 'Employee data change', 'Internal Mobility': 'Internal mobility',
  'PIFOR Recalculation': 'PIFOR recalculation', Unchanged: 'No changes',
}
export const fieldLabels: Record<string, string> = {
  'Full Name': 'Full name', 'Short Name': 'Preferred name', 'Employee Type': 'Employment type', 'Internal KLx': 'Internal code',
  'External KLx': 'External code', 'Business Unit': 'Business Unit', Team: 'Team', Manager: 'Manager', 'Manager Email': 'Manager email',
  'Email K Lx': 'E-mail KLX', 'Is Active': 'Activity status', Role: 'Role', 'Job Title': 'Role',
  'Entry Date': 'Start date', 'Leave Date': 'Leaving date', 'Internalization Date': 'Internalisation date',
  Organization: 'Organisation', 'Date Of Birth': 'Date of birth', Profile: 'Profile', Seniority: 'Experience level',
}
