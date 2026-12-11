import { currentDemoSession } from './demo-sessions.ts'
import { prompts } from './prompts.ts'
import { baseline, defaults, learningFrom, reports } from './demo-seed.ts'
import { emptyScope, stages, type Command, type Evidence, type Gateway, type Metric, type ScopeFilter, type Session, type Snapshot } from './model.ts'

const key = 'klx-learning-hub-demo-v1'
type DemoState = Snapshot & { inbox: Record<string, Snapshot['notifications']> }
let memory: DemoState = { ...structuredClone(baseline), inbox: {} }

function load(): DemoState {
  try {
    const saved = localStorage.getItem(key)
    if (saved) return JSON.parse(saved) as DemoState
  } catch {
    // The demo can run in memory when storage is disabled.
  }
  return structuredClone(memory)
}

function save(state: DemoState) {
  memory = state
  try { localStorage.setItem(key, JSON.stringify(state)) } catch { /* Storage is optional in the demo. */ }
}

function requireAccess(condition: unknown): asserts condition {
  if (!condition) throw new Error('Esta ação não está disponível para a sessão atual.')
}

function canSee(session: Session, personId: string) {
  return session.role === 'Training' ||
    (session.role === 'Manager' && reports.includes(personId)) ||
    (session.role === 'Employee' && session.personId === personId)
}

function inboxKey(session: Session) {
  return session.role === 'Employee' ? session.personId : session.role
}

function scoped(state: DemoState, session: Session): Snapshot {
  const { role } = session
  const allowed = <T extends { personId: string }>(rows: T[]) => rows.filter(row => canSee(session, row.personId))
  return {
    referenceDate: state.referenceDate,
    people: state.people.filter(person => canSee(session, person.id)),
    courses: role === 'Finance' ? [] : state.courses.filter(course => role === 'Training' || course.active),
    learning: allowed(state.learning), certifications: allowed(state.certifications),
    platforms: allowed(state.platforms), paths: allowed(state.paths),
    requests: role === 'Employee' ? allowed(state.requests) : state.requests.filter(request =>
      request.status === 'Pending' && request.stage === role &&
      (role !== 'Manager' || canSee(session, request.personId)) && (role !== 'Finance' || request.cost > 0)),
    notifications: state.inbox[inboxKey(session)] ?? [],
    audit: role === 'Training' ? state.audit : role === 'Manager' ? state.audit.filter(event => event.actor === session.name) : [],
    settings: role === 'Training' ? state.settings : null,
    imports: role === 'Training' ? state.imports : [], sync: role === 'Training' ? state.sync : null,
  }
}

function pendingRecommendations(snapshot: Snapshot) {
  return snapshot.learning.filter(row => row.type === 'Recommendation' && !row.accepted &&
    snapshot.courses.some(course => course.id === row.courseId && course.active))
}

function apply(state: DemoState, session: Session, command: Command) {
  const { role, personId, name } = session
  const at = new Date().toISOString()
  const id = () => crypto.randomUUID()
  const notify = (recipient: string, title: string, detail: string) => {
    state.inbox[recipient] ??= []
    state.inbox[recipient].unshift({ id: id(), title, detail, at, read: false })
  }
  const audit = (action: string, target: string, detail = '') =>
    state.audit.unshift({ id: id(), actor: name, action, target, detail, at })
  switch (command.type) {
    case 'assign': {
      requireAccess((role === 'Manager' || role === 'Training') && command.personIds.length &&
        (command.kind === 'Mandatory' ? command.target : role === 'Manager'))
      const course = state.courses.find(item => item.id === command.courseId && item.active)
      requireAccess(course)
      const targets = [...new Set(command.personIds)]
      requireAccess(targets.every(target => canSee(session, target) && state.people.some(person => person.id === target)))
      for (const target of targets) {
        if (state.learning.some(row => row.personId === target && row.courseId === course.id && row.type === command.kind)) continue
        state.learning.push(learningFrom(course, {
          id: id(), personId: target, type: command.kind, progress: 0,
          target: command.kind === 'Mandatory' ? command.target : null,
          status: command.kind === 'Mandatory' ? null : 'Not Started', compliance: null, recommendedBy: name,
        }))
        if (command.kind === 'Mandatory') {
          const person = state.people.find(item => item.id === target)!
          person.compliance = null
          person.nextDeadline = null
        }
        notify(target, command.kind === 'Mandatory' ? 'Formação obrigatória atribuída' : 'Nova recomendação', course.title)
        audit('Atribuição', target, course.title)
      }
      break
    }
    case 'accept': {
      requireAccess(role === 'Employee')
      const pending = pendingRecommendations(scoped(state, session))
      requireAccess(command.ids.length && command.ids.every(value => pending.some(row => row.id === value)))
      for (const row of pending.filter(item => command.ids.includes(item.id))) {
        row.accepted = true
        audit('Recomendação aceite', row.id, row.title)
      }
      break
    }
    case 'enrol': {
      requireAccess(role === 'Employee')
      const course = state.courses.find(item => item.id === command.courseId && item.active && item.cost === 0)
      requireAccess(course)
      if (!state.learning.some(row => row.personId === personId && row.courseId === course.id && row.type === 'Voluntary')) {
        state.learning.push(learningFrom(course, {
          id: id(), personId, type: 'Voluntary', progress: 0, target: null, status: 'Not Started', compliance: null,
        }))
        audit('Inscrição voluntária', course.id, course.title)
      }
      break
    }
    case 'remind': {
      const row = state.learning.find(item => item.id === command.learningId)
      requireAccess(role === 'Manager' && row && canSee(session, row.personId) &&
        (row.compliance === 'At Risk' || row.compliance === 'Non-Compliant'))
      notify(row.personId, 'Lembrete de formação', row.title)
      audit('Lembrete', row.personId, row.title)
      break
    }
    case 'request': {
      requireAccess(role === 'Employee')
      const { input } = command
      const course = state.courses.find(item => item.id === input.courseId && item.active)
      requireAccess(input.kind === 'Certification' || course)
      requireAccess(input.title.trim() && input.justification.trim() &&
        Number.isFinite(input.cost) && input.cost >= 0 && Number.isFinite(input.hours) && input.hours >= 0)
      const request = {
        ...input, title: course?.title ?? input.title, id: id(), personId, personName: name,
        submitted: at, stage: 'Manager' as const, status: 'Pending' as const, decisions: [],
      }
      state.requests.unshift(request)
      if (reports.includes(personId)) notify('Manager', 'Pedido para aprovação', request.title)
      audit('Pedido criado', request.id, request.title)
      break
    }
    case 'decide': {
      const request = state.requests.find(item => item.id === command.id)
      requireAccess(role !== 'Employee' && request && scoped(state, session).requests.includes(request))
      request.decisions.push({ stage: role, decision: command.decision, comment: command.comment, at })
      const next = stages[stages.indexOf(role) + 1]
      if (command.decision === 'Rejected') {
        request.stage = null
        request.status = 'Rejected'
      } else if (next && (next !== 'Finance' || request.cost > 0)) {
        request.stage = next
        notify(next, 'Pedido para aprovação', request.title)
      } else {
        request.stage = null
        request.status = 'Approved'
      }
      if (!request.stage) notify(request.personId, request.status === 'Approved' ? 'Pedido aprovado' : 'Pedido rejeitado', request.title)
      audit('Decisão de aprovação', request.id, `${command.decision} · ${command.comment}`)
      break
    }
    case 'certify': {
      const { input } = command
      requireAccess(role === 'Employee' && input.name.trim() && input.issuer.trim() &&
        input.evidence.trim() && input.obtained && input.expiry >= input.obtained &&
        (!input.renews || state.certifications.some(row => row.id === input.renews && row.personId === personId && row.state === 'Validated')))
      const certification = { ...input, id: id(), personId, personName: name, state: 'Pending' as const, compliance: null }
      state.certifications.unshift(certification)
      audit('Certificação registada', certification.id, certification.name)
      break
    }
    case 'validate': {
      const item = state.certifications.find(row => row.id === command.id)
      requireAccess(role === 'Training' && item?.state === 'Pending')
      item.state = command.state
      if (command.state === 'Validated') {
        notify(item.personId, 'Certificação validada', item.name)
        if (item.relevant) {
          const person = state.people.find(row => row.id === item.personId)
          if (person) person.compliance = null
        }
      }
      audit('Validação de certificação', item.id, command.state)
      break
    }
    case 'course': {
      const { input } = command
      requireAccess(role === 'Training' && input.title.trim() && input.description.trim() && input.category.trim() &&
        input.provider && /^https?:\/\//i.test(input.url) && input.hours !== null && input.hours >= 0 && input.cost >= 0)
      const previous = input.id ? state.courses.find(row => row.id === input.id) : undefined
      requireAccess(!input.id || previous)
      const course = { ...input, id: input.id ?? id(), active: previous?.active ?? true }
      if (previous) state.courses = state.courses.map(row => row.id === course.id ? course : row)
      else state.courses.push(course)
      audit(previous ? 'Curso atualizado' : 'Curso criado', course.id, course.title)
      break
    }
    case 'deactivate': {
      const course = state.courses.find(row => row.id === command.id && row.active)
      requireAccess(role === 'Training' && course)
      course.active = false
      audit('Curso desativado', course.id, course.title)
      break
    }
    case 'settings': {
      requireAccess(role === 'Training')
      const previous = state.settings
      state.settings = { ...(command.input ?? defaults) }
      state.referenceDate = state.settings.referenceDate
      audit('Regras', 'Configuração', `${JSON.stringify(previous)} → ${JSON.stringify(state.settings)}`)
      break
    }
    case 'readNotifications':
      for (const notice of state.inbox[inboxKey(session)] ?? []) notice.read = true
      break
    case 'sync':
      requireAccess(role === 'Training')
      throw new Error('A geração do diretório IFCAM requer a API.')
  }
}

function demoSnapshot(session: Session) {
  const state = load()
  const settings = state.settings ?? defaults
  const dateKeys = ['referenceDate', 'shortHours', 'shortWarning', 'longWarning', 'certificationWarning'] as const
  if (dateKeys.some(key => settings[key] !== defaults[key])) {
    for (const person of state.people) {
      person.compliance = null
      person.nextDeadline = null
    }
    for (const row of state.learning.filter(item => item.type === 'Mandatory')) {
      row.compliance = null
      if (row.status !== 'Completed') row.status = null
    }
    for (const item of state.certifications) item.compliance = null
  }
  return scoped(state, session)
}

function filteredPeople(snapshot: Snapshot, scope: ScopeFilter) {
  return snapshot.people.filter(person => (!scope.company || scope.company === person.company) &&
    (!scope.bu || scope.bu === (person.bu ?? 'Unknown')) && (!scope.kind || scope.kind === person.kind) &&
    (!scope.personId || scope.personId === person.id))
}

function rate(people: Snapshot['people']) {
  const denominator = people.filter(row => row.compliance && !['Unresolved', 'Not Applicable'].includes(row.compliance)).length
  const numerator = people.filter(row => row.compliance === 'At Risk' || row.compliance === 'Compliant').length
  return { numerator, denominator, rate: denominator && people.every(person => person.compliance) ? 100 * numerator / denominator : null }
}

function demoDashboard(session: Session, scope: ScopeFilter) {
  requireAccess(session.role === 'Training' || session.role === 'Manager')
  const snapshot = demoSnapshot(session)
  const people = filteredPeople(snapshot, scope)
  const visible = new Set(people.map(person => person.id))
  const state = load()
  const requests = state.requests.filter(row => visible.has(row.personId))
  const compliance = rate(people)
  const metrics: Metric[] = [
    { id: 'requests', label: 'Pedidos de formação', value: requests.length, format: 'count' },
    { id: 'implemented', label: 'Formações implementadas', value: null, format: 'count' },
    { id: 'implementation', label: 'Taxa de implementação', value: null, format: 'percent' },
    { id: 'status', label: 'Formações concluídas', value: snapshot.learning.filter(row => visible.has(row.personId) && row.status === 'Completed').length, format: 'count', detail: 'Consultar distribuição por estado' },
    { id: 'hours', label: 'Total de horas observadas', value: null, format: 'hours' },
    { id: 'avg-hours', label: 'Média de horas observadas', value: null, format: 'hours' },
    { id: 'courses', label: 'Cursos distintos', value: null, format: 'count' },
    { id: 'participations', label: 'Participações individuais', value: null, format: 'count' },
    { id: 'compliance', label: 'Taxa de compliance de colaboradores', value: compliance.rate, format: 'percent', detail: `${compliance.numerator} de ${compliance.denominator} elegíveis com estado disponível` },
  ]
  return {
    coverage: 'Amostra de demonstração. Indicadores de atividade requerem os dados importados pela API.',
    metrics,
    byBu: [...new Set(people.map(person => person.bu ?? 'Unknown'))].map(bu => ({
      id: bu, name: bu, ...rate(people.filter(person => (person.bu ?? 'Unknown') === bu)),
    })),
  }
}

function evidence(session: Session, scope: ScopeFilter, id: string): Evidence {
  requireAccess(session.role === 'Training' || session.role === 'Manager')
  const snapshot = demoSnapshot(session)
  const people = filteredPeople(snapshot, scope)
  const columns = (entries: [string, string][]) => entries.map(([key, label]) => ({ key, label }))
  if (['compliance', 'at-risk', 'overdue', 'deadlines'].includes(id)) {
    const results = people.filter(person =>
      (id !== 'at-risk' || person.compliance === 'At Risk') &&
      (id !== 'overdue' || person.compliance === 'Non-Compliant') &&
      (id !== 'deadlines' || person.nextDeadline))
    return {
      columns: columns([['name', 'Colaborador'], ['bu', 'BU'], ['status', 'Compliance'], ['deadline', 'Próximo prazo']]),
      rows: results.map(person => ({ id: person.id, values: { name: person.name, bu: person.bu ?? 'Unknown', status: person.compliance, deadline: person.nextDeadline } })),
    }
  }
  const ids = new Set(people.map(person => person.id))
  if (id === 'requests' && session.role === 'Training') return {
    columns: columns([['id', 'Pedido'], ['title', 'Formação'], ['status', 'Estado']]),
    rows: load().requests.filter(row => ids.has(row.personId)).map(row => ({ id: row.id, values: { id: row.id, title: row.title, status: row.status } })),
  }
  if (id === 'status') return {
    columns: columns([['name', 'Formação'], ['status', 'Estado']]),
    rows: snapshot.learning.filter(row => ids.has(row.personId)).map(row => ({ id: row.id, values: { name: row.title, status: row.status } })),
  }
  return { columns: [], rows: [] }
}

function answer(session: Session, question: string, scope = emptyScope) {
  const index = prompts[session.role].findIndex(prompt => prompt.toLocaleLowerCase('pt-PT') === question.trim().toLocaleLowerCase('pt-PT'))
  const unavailable = 'Informação indisponível para esta pergunta no âmbito da sessão atual.'
  const snapshot = demoSnapshot(session)
  const percent = (value: number | null) => value === null ? 'N/A' : new Intl.NumberFormat('pt-PT', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(value) + '%'
  const stateLabels = { Compliant: 'Em dia', 'At Risk': 'Em risco', 'Non-Compliant': 'Em atraso', Unresolved: 'Por resolver', 'Not Applicable': 'Não aplicável' }
  const list = (items: string[]) => items.join(' · ') || 'Sem registos no âmbito selecionado.'
  if (session.role === 'Employee') {
    const person = snapshot.people[0]
    if (index === 0) return list(snapshot.learning.filter(row => row.type === 'Mandatory' && row.status !== 'Completed').map(row => row.title))
    if (index === 1) return person?.nextDeadline?.split('-').reverse().join('/') ?? unavailable
    if (index === 2) return person?.compliance ? stateLabels[person.compliance] : unavailable
    if (index === 3) return list(pendingRecommendations(snapshot).map(row => row.title))
  }
  if (session.role === 'Manager') {
    if (index === 0 || index === 1) return list(snapshot.people.filter(row => row.compliance === (index === 0 ? 'At Risk' : 'Non-Compliant')).map(row => row.name))
    if (index === 2) return `Taxa de compliance de colaboradores: ${percent(rate(snapshot.people).rate)}.`
  }
  if (session.role === 'Training') {
    const dashboard = demoDashboard(session, scope)
    if (index === 0) return list(dashboard.byBu.map(row => `${row.name}: ${percent(row.rate)}`))
    if (index === 1) {
      const ids = new Set(filteredPeople(snapshot, scope).map(person => person.id))
      return list(snapshot.learning.filter(row => ids.has(row.personId) && row.compliance === 'Non-Compliant').map(row => row.title))
    }
    if (index === 3) return list(dashboard.metrics.map(metric => `${metric.label}: ${metric.format === 'percent' ? percent(metric.value) : metric.value ?? 'N/A'}`))
    if (index === 4) return list(snapshot.courses.filter(row => row.active).slice(0, 3).map(row => `${row.title} (${row.provider})`))
  }
  return unavailable
}

function csv(rows: (string | number | null)[][]) {
  const lines = rows.map(row => row.map(value => {
    const cell = String(value ?? '')
    const safeCell = /^[=+\-@\t\r\n]/.test(cell.trimStart()) ? "'" + cell : cell
    return '"' + safeCell.replaceAll('"', '""') + '"'
  }).join(';'))
  return new Blob(['\ufeff', lines.join('\r\n')], { type: 'text/csv;charset=utf-8' })
}

export const demoGateway: Gateway = {
  demo: true,
  async session() { return currentDemoSession() },
  async snapshot(session) { return demoSnapshot(session) },
  async command(session, command) {
    const state = load()
    apply(state, session, command)
    save(state)
    return demoSnapshot(session)
  },
  async dashboard(session, scope) { return demoDashboard(session, scope) },
  async evidence(session, scope, id) { return evidence(session, scope, id) },
  async ask(session, question, scope) { return answer(session, question, scope) },
  async importFile(session) {
    requireAccess(session.role === 'Training')
    throw new Error('A importação de ficheiros de fornecedor requer a API.')
  },
  async download(session, kind) {
    requireAccess(session.role === 'Training' || session.role === 'Manager')
    const snapshot = demoSnapshot(session)
    if (kind === 'learning') return csv([
      ['Colaborador (ID)', 'Formação', 'Prazo', 'Estado', 'Compliance'],
      ...snapshot.learning.map(row => [row.personId, row.title, row.target, row.status, row.compliance]),
    ])
    if (kind === 'audit') return csv([
      ['Data', 'Autor', 'Ação', 'Alvo', 'Detalhe'],
      ...snapshot.audit.map(row => [row.at, row.actor, row.action, row.target, row.detail]),
    ])
    throw new Error('Os ficheiros IFCAM requerem uma sincronização pela API.')
  },
}
