export type Role = 'Employee' | 'Manager' | 'Training' | 'Finance'
export type Provider = 'IFCAM' | 'LinkedIn' | 'Pluralsight'
export type Compliance = 'Compliant' | 'At Risk' | 'Non-Compliant' | 'Unresolved' | 'Not Applicable'
export type TrainingStatus = 'Completed' | 'Not Completed' | 'In Progress' | 'Not Started'
export type Stage = Exclude<Role, 'Employee'>

export interface Session { role: Role; personId: string; name: string; email: string }
export interface Person {
  id: string; name: string; company: string; bu: string | null; department: string;
  job: string; kind: 'Internal' | 'External'; compliance: Compliance | null; nextDeadline: string | null;
}
export interface Course {
  id: string; title: string; description: string; category: string;
  provider: Provider; hours: number | null; cost: number; url: string; active: boolean;
}
export interface Learning {
  id: string; personId: string; courseId: string; title: string; provider: Provider;
  url: string; type: 'Mandatory' | 'Recommendation' | 'Voluntary';
  target: string | null; progress: number; status: TrainingStatus | null;
  compliance: Compliance | null; recommendedBy?: string; accepted?: boolean;
}
export interface Certification {
  id: string; personId: string; personName: string; name: string; issuer: string;
  obtained: string; expiry: string; relevant: boolean; evidence: string; renews: string | null;
  state: 'Pending' | 'Validated' | 'Rejected'; compliance: Compliance | null;
}
export interface Decision { stage: Stage; decision: 'Approved' | 'Rejected'; comment: string; at: string }
export interface Request {
  id: string; personId: string; personName: string; title: string; kind: 'Course' | 'Certification';
  courseId: string | null; cost: number; hours: number; justification: string; costCentre: string;
  submitted: string; status: 'Pending' | 'Approved' | 'Rejected'; stage: Stage | null; decisions: Decision[];
}
export interface Path {
  id: string; personId: string; title: string; progress: number | null;
  modules: { id: string; title: string; mandatory: boolean; status: TrainingStatus; evidence?: string }[];
}
export interface Platform { personId: string; provider: Provider; associated: boolean; entitlement: 'Active' | 'Inactive' | 'Unknown' }
export interface Notification { id: string; title: string; detail: string; at: string; read: boolean }
export interface Audit { id: string; actor: string; action: string; target: string; detail: string; at: string }
export interface Settings {
  referenceDate: string; reportingStart: string; movementDate: string;
  shortHours: number; shortWarning: number; longWarning: number; certificationWarning: number;
  trainingApprover: string; financeApprover: string;
}
export interface ImportRun {
  id: string; provider: Provider; file: string; at: string; added: number;
  completed: number; observedHours: number | null;
  diagnostics: { row: number; severity: string; detail: string }[];
}
export interface SyncRun {
  id: string; referenceDate: string; changes: {
    id: string; action: string; externalId: string; field: string; previous: string; current: string;
  }[];
}
export interface ScopeFilter { company: string; bu: string; kind: string; personId: string }
export interface Metric {
  id: string; label: string; value: number | null; format: 'count' | 'percent' | 'hours';
  detail?: string;
}
export interface Dashboard {
  coverage: string; metrics: Metric[];
  byBu: { id: string; name: string; numerator: number; denominator: number; rate: number | null }[];
}
export interface Evidence {
  columns: { key: string; label: string }[]; rows: { id: string; values: Record<string, string | number | null> }[];
}
export interface Snapshot {
  referenceDate: string; people: Person[]; courses: Course[]; learning: Learning[]; paths: Path[];
  platforms: Platform[]; certifications: Certification[]; requests: Request[];
  notifications: Notification[]; audit: Audit[]; settings: Settings | null; imports: ImportRun[]; sync: SyncRun | null;
}
export type Command =
  | { type: 'assign'; personIds: string[]; courseId: string; kind: 'Mandatory' | 'Recommendation'; target: string | null }
  | { type: 'accept'; ids: string[] }
  | { type: 'enrol'; courseId: string }
  | { type: 'remind'; learningId: string }
  | { type: 'request'; input: Pick<Request, 'kind' | 'courseId' | 'title' | 'cost' | 'hours' | 'justification' | 'costCentre'> }
  | { type: 'decide'; id: string; decision: Decision['decision']; comment: string }
  | { type: 'certify'; input: Pick<Certification, 'name' | 'issuer' | 'obtained' | 'expiry' | 'relevant' | 'evidence' | 'renews'> }
  | { type: 'validate'; id: string; state: Exclude<Certification['state'], 'Pending'> }
  | { type: 'course'; input: Omit<Course, 'id'> & { id?: string } }
  | { type: 'deactivate'; id: string }
  | { type: 'settings'; input: Settings | null }
  | { type: 'readNotifications' }
  | { type: 'sync' }

export interface Gateway {
  demo: boolean;
  session(signal?: AbortSignal): Promise<Session>;
  snapshot(session: Session, signal?: AbortSignal): Promise<Snapshot>;
  command(session: Session, command: Command): Promise<Snapshot>;
  dashboard(session: Session, scope: ScopeFilter, signal?: AbortSignal): Promise<Dashboard>;
  evidence(session: Session, scope: ScopeFilter, id: string): Promise<Evidence>;
  ask(session: Session, question: string, scope?: ScopeFilter, signal?: AbortSignal): Promise<string>;
  importFile(session: Session, provider: Provider, file: File): Promise<Snapshot>;
  download(session: Session, kind: 'directory' | 'changes' | 'learning' | 'audit', runId?: string): Promise<Blob>;
}
export const emptyScope: ScopeFilter = { company: '', bu: '', kind: '', personId: '' }
export const providers: Provider[] = ['IFCAM', 'LinkedIn', 'Pluralsight']
export const stages: Stage[] = ['Manager', 'Training', 'Finance']
export const roleNames: Record<Role, string> = { Employee: 'Colaborador', Manager: 'Gestor', Training: 'Formação', Finance: 'Financeiro' }
