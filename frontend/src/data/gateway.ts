import type {
  Activity, ApiCourse, Assignment, AssistantAnswer, Certification, CertificationInput, CourseInput,
  IfcamChange, IfcamRun, ImportBatch, ImportDiagnostic, ImportReport, Kpis, Notice, Page, PathProgress,
  PersonalDashboard, PlatformAccess, ProviderCode, TeamDashboard, TrainingRequest,
} from './api-contracts'
import { roleNames, type Role } from './model'

type ApiRole = Uppercase<Role>
export type Json = null | boolean | number | string | Json[] | { [key: string]: Json }

export interface ApiSession {
  email: string
  fullName: string
  role: ApiRole
}

export interface ApiProfile extends ApiSession {
  employeeId: number
  businessUnit: string | null
  jobTitle: string | null
  managerEmail: string | null
  referenceDate: string
  shortCourseMaxHours: number
}

export interface EmployeeProfile {
  employeeId: number
  email: string
  fullName: string
  employeeType: 'INTERNAL' | 'EXTERNAL'
  businessUnit: string | null
  team: string | null
  jobTitle: string | null
  managerEmail: string | null
  activeOnReferenceDate: boolean
  pifor: { matched: boolean; targetGroup: string | null; codes: string[] }
}

export interface TeamMember {
  employeeId: number
  fullName: string
  businessUnit: string | null
  jobTitle: string | null
  activeOnReferenceDate: boolean
}

interface Population {
  referenceDate: string
  total: number
  internal: number
  external: number
  byBusinessUnit: { businessUnit: string; total: number; internal: number; external: number }[]
}

interface Movement {
  movementId: string
  scenario: string
  effectiveDate: string
  state: 'APPLIED' | 'PENDING' | 'NOT_YET_EFFECTIVE'
  appliedAt: string | null
  employeeName: string | null
  changedFields: string[]
}

export interface ConfigEntry {
  key: string
  value: Json
  defaultValue: Json
  modified: boolean
  description: string
}

export interface AuditEntry {
  auditId: number
  occurredAt: string
  actorEmployeeId: number | null
  actorRole: ApiRole | null
  action: string
  entityType: string
  entityId: string | null
  importBatchId: number | null
  sourceRow: number | null
  before: Json
  after: Json
  details: Json
}

interface AuditPage {
  items: AuditEntry[]
  page: number
  totalElements: number
  totalPages: number
}

const apiRoleNames: Record<ApiRole, string> = {
  EMPLOYEE: roleNames.Employee, MANAGER: roleNames.Manager, TRAINING: roleNames.Training, FINANCE: roleNames.Finance,
}
export const apiRoleName = (role: ApiRole) => apiRoleNames[role]
const apiBase = import.meta.env.VITE_API_BASE_URL?.trim().replace(/\/+$/, '') || '/api'

async function responseFor(path: string, session?: ApiSession, init?: RequestInit): Promise<Response> {
  const headers = new Headers(init?.headers)
  if (!headers.has('Accept')) headers.set('Accept', 'application/json')
  if (session) {
    headers.set('X-Session-Email', session.email)
    headers.set('X-Session-Role', session.role)
  }
  let response: Response
  try {
    response = await fetch(apiBase + path, { ...init, headers })
  } catch (error) {
    if (init?.signal?.aborted) throw error
    throw new Error('Could not reach the Learning Hub API.')
  }
  if (!response.ok) {
    if (response.status === 401) throw new Error('The API rejected the selected session.')
    if (response.status === 403) throw new Error('This resource is unavailable for the selected role.')
    if (response.status >= 500) throw new Error(`The service is unavailable (${response.status}).`)
    const problem = await response.json().catch(() => null) as { detail?: string } | null
    throw new Error(problem?.detail || `The request failed (${response.status}).`)
  }
  return response
}

async function request<T>(path: string, session?: ApiSession, init?: RequestInit): Promise<T> {
  const response = await responseFor(path, session, init)
  if (!response.headers.get('content-type')?.includes('application/json')) {
    throw new Error('The API returned an unexpected response. Check the API address.')
  }
  return response.json() as Promise<T>
}

function query(path: string, values: Record<string, string | number | boolean | string[] | undefined>) {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(values)) {
    if (Array.isArray(value)) {
      for (const item of value) params.append(key, item)
    } else if (value !== '' && value !== undefined) params.set(key, String(value))
  }
  return params.size ? path + '?' + params : path
}

function json(method: 'POST' | 'PUT', body?: unknown, signal?: AbortSignal): RequestInit {
  return body === undefined ? { method, signal }
    : { method, signal, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }
}

async function list<T>(path: string, session: ApiSession, signal: AbortSignal) {
  const values = await request<T[]>(path, session, { signal })
  if (!Array.isArray(values)) throw new Error('The service did not return the expected list.')
  return values
}

async function page<T>(path: string, session: ApiSession, signal: AbortSignal) {
  const value = await request<Page<T>>(path, session, { signal })
  if (!value || !Array.isArray(value.items) || !Number.isInteger(value.totalElements)) {
    throw new Error('The service did not return the expected paginated results.')
  }
  return value
}

async function allPages<T>(path: string, session: ApiSession, signal: AbortSignal) {
  const size = 100
  const first = await page<T>(query(path, { page: 0, size }), session, signal)
  const remaining = Math.ceil(first.totalElements / first.size) - 1
  const other = await Promise.all(Array.from({ length: Math.max(0, remaining) }, (_, index) =>
    page<T>(query(path, { page: index + 1, size }), session, signal)))
  return first.items.concat(other.flatMap(item => item.items))
}

const id = (value: string | number) => encodeURIComponent(value)
export const learningHubApi = {
  sessions: (signal: AbortSignal) => request<ApiSession[]>('/session/demo-users', undefined, { signal }),
  profile: (session: ApiSession, signal: AbortSignal) => request<ApiProfile>('/me', session, { signal }),
  employee: (session: ApiSession, id: number, signal: AbortSignal) =>
    request<EmployeeProfile>('/people/' + encodeURIComponent(id), session, { signal }),
  reports: (session: ApiSession, includeInactive: boolean, signal: AbortSignal) =>
    request<TeamMember[]>('/people/me/direct-reports?' + new URLSearchParams({ includeInactive: String(includeInactive) }), session, { signal }),
  population: (session: ApiSession, signal: AbortSignal) => request<Population>('/people/population', session, { signal }),
  movements: (session: ApiSession, signal: AbortSignal) => list<Movement>('/people/movements', session, signal),
  applyMovement: (session: ApiSession, movementId: string) =>
    request<{ status: string }>('/people/movements/' + id(movementId) + '/apply', session, json('POST')),
  config: (session: ApiSession, signal: AbortSignal) => request<ConfigEntry[]>('/config', session, { signal }),
  updateConfig(session: ApiSession, key: string, value: Json) {
    return request<ConfigEntry>('/config/' + encodeURIComponent(key), session, {
      method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ value }),
    })
  },
  resetConfig(session: ApiSession, key: string) {
    return request<ConfigEntry>('/config/' + encodeURIComponent(key) + '/reset', session, { method: 'POST' })
  },
  audit(session: ApiSession, page: number, filters: { action?: string; actorRole?: string; from?: string; to?: string }, signal: AbortSignal) {
    return request<AuditPage>(query('/audit', { page, size: 25, ...filters }), session, { signal })
  },
  dashboard: (session: ApiSession, signal: AbortSignal) => request<PersonalDashboard>('/dashboard/me', session, { signal }),
  teamDashboard: (session: ApiSession, signal: AbortSignal) => request<TeamDashboard>('/dashboard/team?windowDays=36500', session, { signal }),
  remind: (session: ApiSession, employeeId: number, courseId: string | null) =>
    request<{ created: boolean }>('/assignments/reminders', session, json('POST', { employeeId, courseId })),
  categories: (session: ApiSession, signal: AbortSignal) => list<string>('/catalog/categories', session, signal),
  courses: (session: ApiSession, filters: { q?: string; provider?: string; category?: string; active?: boolean; shortCourse?: boolean; courseIds?: string[]; page: number }, signal: AbortSignal) =>
    page<ApiCourse>(query('/catalog/courses', { ...filters, size: 12 }), session, signal),
  saveCourse: (session: ApiSession, input: CourseInput, courseId?: string) =>
    request<ApiCourse>(courseId ? '/catalog/courses/' + id(courseId) : '/catalog/courses', session, json(courseId ? 'PUT' : 'POST', input)),
  setCourseActive: (session: ApiSession, courseId: string, active: boolean) =>
    request<ApiCourse>('/catalog/courses/' + id(courseId) + (active ? '/reactivate' : '/deactivate'), session, json('POST')),
  enrol: (session: ApiSession, courseId: string) => request<Assignment>('/assignments/voluntary', session, json('POST', { courseId })),
  assignments: (session: ApiSession, signal: AbortSignal, employeeId?: number) =>
    list<Assignment>(employeeId ? '/assignments/employees/' + id(employeeId) : '/assignments/me', session, signal),
  assign: (session: ApiSession, input: {
    courseId: string; type: 'MANDATORY' | 'RECOMMENDATION'; targetDate: string | null; employeeIds: number[]; businessUnit?: string
  }) =>
    request<{ created: Assignment[]; skipped: { employeeId: number; reason: string }[] }>('/assignments', session, json('POST', input)),
  accept: (session: ApiSession, assignmentId?: string) =>
    request<unknown>(assignmentId ? '/assignments/' + id(assignmentId) + '/accept' : '/assignments/accept-all', session, json('POST')),
  platformAccess: (session: ApiSession, signal: AbortSignal) => list<PlatformAccess>('/platform-access/me', session, signal),
  activity: (session: ApiSession, pageIndex: number, signal: AbortSignal) =>
    page<Activity>(query('/activity', { page: pageIndex, size: 20 }), session, signal),
  paths: (session: ApiSession, signal: AbortSignal) => list<PathProgress>('/learning-paths/me', session, signal),
  certifications: (session: ApiSession, signal: AbortSignal, state?: string) =>
    list<Certification>(session.role === 'TRAINING' ? query('/certifications', { limit: 500, state }) : '/certifications/me', session, signal),
  registerCertification: (session: ApiSession, input: CertificationInput) =>
    request<Certification>('/certifications', session, json('POST', input)),
  validateCertification: (session: ApiSession, certificationId: string, decision: 'VALIDATED' | 'REJECTED', roleRelevant: boolean) =>
    request<Certification>('/certifications/' + id(certificationId) + '/validation', session, json('POST', { decision, roleRelevant })),
  requests: (session: ApiSession, signal: AbortSignal) => allPages<TrainingRequest>('/requests', session, signal),
  pendingRequests: (session: ApiSession, signal: AbortSignal) => list<TrainingRequest>('/requests/pending-for-me', session, signal),
  submitRequest: (session: ApiSession, courseId: string, justification: string, costCentre: string, durationHours: number | null) =>
    request<TrainingRequest>('/requests', session, json('POST', { courseId, justification, costCentre, durationHours })),
  decide: (session: ApiSession, requestId: string, decision: 'APPROVED' | 'REJECTED', comment: string) =>
    request<TrainingRequest>('/requests/' + id(requestId) + '/decisions', session, json('POST', { decision, comment })),
  notices: (session: ApiSession, pageIndex: number, signal: AbortSignal) =>
    page<Notice>(query('/notifications', { page: pageIndex, size: 20 }), session, signal),
  readNotice: (session: ApiSession, noticeId: number) =>
    request<Notice>('/notifications/' + id(noticeId) + '/read', session, json('POST')),
  async notificationSocketUrl(session: ApiSession, signal: AbortSignal) {
    const { ticket, path } = await request<{ ticket: string; path: string }>('/notifications/ws-ticket', session, json('POST', undefined, signal))
    if (!ticket || path !== '/api/ws/notifications') throw new Error('The service did not return a valid connection ticket.')
    const url = new URL(path, new URL(apiBase, window.location.origin))
    url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
    url.searchParams.set('ticket', ticket)
    return url
  },
  imports: (session: ApiSession, signal: AbortSignal) => allPages<ImportBatch>('/imports', session, signal),
  diagnostics: (session: ApiSession, batchId: number, pageIndex: number, signal: AbortSignal, severity?: string) =>
    page<ImportDiagnostic>(query('/imports/diagnostics', { batchId, page: pageIndex, size: 25, severity }), session, signal),
  importFile(session: ApiSession, provider: ProviderCode, file: File) {
    const body = new FormData()
    body.set('file', file)
    return request<ImportReport>('/imports/' + provider.toLowerCase(), session, { method: 'POST', body })
  },
  ifcamRuns: (session: ApiSession, signal: AbortSignal) => list<IfcamRun>('/ifcam/runs', session, signal),
  ifcamSync: (session: ApiSession, applyMovements: boolean) =>
    request<IfcamRun>(query('/ifcam/sync', { applyMovements }), session, json('POST')),
  ifcamChanges: (session: ApiSession, runId: number, pageIndex: number, signal: AbortSignal) =>
    page<IfcamChange>(query('/ifcam/runs/' + id(runId) + '/changes', { page: pageIndex, size: 20 }), session, signal),
  kpis: (session: ApiSession, filters: { businessUnits?: string[]; from?: string; to?: string }, signal: AbortSignal) =>
    request<Kpis>(query('/kpis', filters), session, { signal }),
  async download(session: ApiSession, path: string) {
    const response = await responseFor(path, session, { headers: { Accept: 'text/csv' } })
    if (!response.headers.get('content-type')?.includes('text/csv')) throw new Error('The service did not return a CSV file.')
    return response.blob()
  },
  ask: (session: ApiSession, question: string, signal: AbortSignal) =>
    request<AssistantAnswer>('/assistant/ask', session, json('POST', { question }, signal)),

}
