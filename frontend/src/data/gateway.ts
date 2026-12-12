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

async function request<T>(path: string, session?: ApiSession, init?: RequestInit): Promise<T> {
  const headers = new Headers(init?.headers)
  headers.set('Accept', 'application/json')
  if (session) {
    headers.set('X-Session-Email', session.email)
    headers.set('X-Session-Role', session.role)
  }
  let response: Response
  try {
    response = await fetch(apiBase + path, { ...init, headers })
  } catch (error) {
    if (init?.signal?.aborted) throw error
    throw new Error('Não foi possível contactar a API do Learning Hub.')
  }
  if (!response.ok) {
    if (response.status === 401) throw new Error('A API recusou a sessão selecionada.')
    if (response.status === 403) throw new Error('Este recurso não está disponível para o perfil selecionado.')
    if (response.status >= 500) throw new Error(`O serviço está indisponível (${response.status}).`)
    const problem = await response.json().catch(() => null) as { detail?: string } | null
    throw new Error(problem?.detail || `O pedido falhou (${response.status}).`)
  }
  if (!response.headers.get('content-type')?.includes('application/json')) {
    throw new Error('A API não devolveu JSON. Verifique a configuração do endereço.')
  }
  return response.json() as Promise<T>
}

export const learningHubApi = {
  sessions: (signal: AbortSignal) => request<ApiSession[]>('/session/demo-users', undefined, { signal }),
  profile: (session: ApiSession, signal: AbortSignal) => request<ApiProfile>('/me', session, { signal }),
  employee: (session: ApiSession, id: number, signal: AbortSignal) =>
    request<EmployeeProfile>('/people/' + encodeURIComponent(id), session, { signal }),
  reports: (session: ApiSession, includeInactive: boolean, signal: AbortSignal) =>
    request<TeamMember[]>('/people/me/direct-reports?' + new URLSearchParams({ includeInactive: String(includeInactive) }), session, { signal }),
  population: (session: ApiSession, signal: AbortSignal) => request<Population>('/people/population', session, { signal }),
  movements: (session: ApiSession, signal: AbortSignal) => request<Movement[]>('/people/movements', session, { signal }),
  config: (session: ApiSession, signal: AbortSignal) => request<ConfigEntry[]>('/config', session, { signal }),
  updateConfig(session: ApiSession, key: string, value: Json) {
    return request<ConfigEntry>('/config/' + encodeURIComponent(key), session, {
      method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ value }),
    })
  },
  resetConfig(session: ApiSession, key: string) {
    return request<ConfigEntry>('/config/' + encodeURIComponent(key) + '/reset', session, { method: 'POST' })
  },
  audit(session: ApiSession, page: number, action: string, signal: AbortSignal) {
    const params = new URLSearchParams({ page: String(page), size: '25' })
    if (action) params.set('action', action)
    return request<AuditPage>('/audit?' + params, session, { signal })
  },
}
