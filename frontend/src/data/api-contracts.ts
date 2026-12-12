export interface Page<T> { items: T[]; page: number; size: number; totalElements: number }
export type ProviderCode = 'IFCAM' | 'LINKEDIN' | 'PLURALSIGHT'
export type CourseInput = {
  title: string; provider: ProviderCode; providerContentId: string | null; description: string
  category: string; durationHours: number | null; costEur: number; externalUrl: string
}
export interface ApiCourse extends CourseInput { courseId: string; active: boolean }
export interface PlatformAccess {
  provider: ProviderCode
  association: { evidenced: boolean; activityRecords: number; lastActivityDate: string | null }
  entitlement: { state: string; renewalDate: string | null }
}
export interface Activity {
  activityId: number; source: string; contentName: string | null; courseId: string | null
  activityDate: string | null; observedHours: number | null; progressPercent: number | null; completed: boolean
}
export interface Obligation {
  courseId: string | null; certificationId: string | null; title: string
  targetDate: string | null; trainingStatus: string | null; compliance: string
}
export interface PersonalDashboard {
  courseUrls: Record<string, string>
  compliance: { status: string; referenceDate: string; obligations: Obligation[] }
}
export interface Deadline {
  employeeId: number; fullName: string; courseId: string | null; certificationId: string | null
  title: string; targetDate: string; compliance: string
}
export interface TeamPerson {
  employeeId: number; fullName: string; businessUnit: string | null; status: string
  mandatoryTrainings: number; completedTrainings: number; overdue: number; atRisk: number; nextDeadline: string | null
}
export interface TeamDashboard {
  remindedEmployees: number[]
  team: { rates: { employee: Rate }; employees: { atRisk: number; nonCompliant: number } }
  deadlines: { referenceDate: string; windowDays: number; overdue: Deadline[]; upcoming: Deadline[]; people: TeamPerson[] }
}
export interface Assignment {
  assignmentId: string; employeeId: number; courseId: string; courseTitle: string; type: string
  assignedDate: string; targetDate: string | null; acceptedAt: string | null
}
export interface CertificationInput {
  name: string; issuer: string; obtainedDate: string; expirationDate: string; roleRelevant: boolean
  evidenceReference: string; costEur: number; replacesCertificationId: string | null
}
export interface Certification extends CertificationInput {
  certificationId: string; employeeId: number; validationState: string; compliance: string | null; requestId: string | null
  employeeName: string; businessUnit: string | null; expiryStatus: string | null; daysToExpiry: number | null
}
export interface TrainingRequest {
  requestId: string; title: string; employeeId: number; requestDate: string; costEur: number; state: string
  currentStage: string | null; stages: string[]; justification: string; costCentre: string | null
  employeeName: string; businessUnit: string | null; provider: string | null
  approvals: { approvalId: string; role: string; decision: string; decisionDate: string }[]
}
export interface PathProgress {
  pathAssignmentId: string; pathName: string; display: string; mandatoryCompleted: number; mandatoryTotal: number
  modules: { moduleId: string; courseTitle: string; mandatory: boolean; status: string }[]
}
export interface Notice { notificationId: number; type?: string; message: string; createdAt: string; readAt: string | null }
export interface ImportBatch {
  importBatchId: number; fileName: string; fileKind: string; status: string; rowCount: number | null; importedAt: string; diagnosticsBySeverity: Record<string, number>
}
export interface ImportDiagnostic { diagnosticId: number; code: string; severity: string; message: string; sourceRow: number | null }
export interface ImportReport { importBatchId: number; rows: number; fileAlreadyImported: boolean }
export interface IfcamRun { runId: number; referenceDate: string; startedAt: string; summary: Record<string, unknown> }
export interface IfcamChange { externalId: string; action: string; field: string; before: string | null; after: string | null }
export interface Rate { percent: number | null; numerator: number | null; denominator: number | null; display: string }
export interface Kpis {
  referenceDate: string; from: string; to: string; activePeople: number; trainingRequests: number
  implementedTrainings: number; implementationRate: Rate; trainingStatus: Record<string, number>
  totalTrainingHours: { total: number | null }; averageTrainingHours: { display: string }
  distinctCourses: number; individualParticipations: number
  compliance: { rates: { employee: Rate }; byBusinessUnit: Record<string, { employee: Rate }> }
  coverage: { provider: string; records: number; firstActivity: string | null; lastActivity: string | null; note: string }[]
}
export interface AssistantAnswer {
  answer: string; refused: boolean; referenceDate: string | null
  sources: string[]; suggestedFollowUps: string[]; warnings: string[]
  prioritizedActions: { priority: number; code: string; title: string; reason: string; suggestedStep: string }[]
  explanation: { text: string | null; status: string } | null
}
