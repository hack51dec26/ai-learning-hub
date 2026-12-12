import { useEffect, useState } from 'react'
import { WorkspaceShell } from '../components/workspace-shell'
import { DataTable, StatusTabs, tableOptions } from '../components/data-table'
import { routeHref, useFilters, useRoute } from '../data/navigation'
import { Card, count, date, Empty, ErrorMessage, Field, formData, Icon, Overlay, PageTitle, Tile } from '../components/ui'
import { apiRoleName, learningHubApi, type ApiSession, type AuditEntry, type ConfigEntry, type EmployeeProfile, type Json } from '../data/gateway'
import { BackendAssistant } from './backend-assistant'
import { Feedback, Loading, runBatch, useAction, useLoad } from './api-view'
import { LiveCatalog } from './live-catalog'
import { LiveAssignments, LiveLearning, LivePaths, LivePlatforms } from './live-learning'
import { FinanceHome, LiveCertifications, LiveRequests } from './live-approvals'
import { LiveIfcam, LiveImports, LiveKpis, LiveNotifications } from './live-operations'
import { EmployeeInbox, TrainingInbox } from './live-inbox'
import { TeamCompliance } from './live-team'
import { ApiStatus } from './status'
import { auditActions, auditEntities, configLabels, fieldLabels, movementLabels } from './admin-labels'

const pages = {
  work: { label: 'Work queue', icon: 'home' },
  finance: { label: 'Finance dashboard', icon: 'home' },
  home: { label: 'O meu painel', icon: 'home' },
  team: { label: 'My team', icon: 'users' },
  population: { label: 'Employees by business unit', icon: 'chart' },
  profile: { label: 'My profile', icon: 'users' },
  movements: { label: 'HR movements', icon: 'sync' },
  config: { label: 'Rules', icon: 'settings' },
  audit: { label: 'Audit', icon: 'file' },
  catalog: { label: 'Catalogue', icon: 'catalog' },
  learning: { label: 'My training', icon: 'book' },
  platforms: { label: 'Platform access', icon: 'key' },
  paths: { label: 'Learning paths', icon: 'layers' },
  assignments: { label: 'Assign training', icon: 'plus' },
  requests: { label: 'Requests and approvals', icon: 'file' },
  certifications: { label: 'Certifications', icon: 'award' },
  imports: { label: 'Imports', icon: 'upload' },
  ifcam: { label: 'IFCAM directory', icon: 'sync' },
  executive: { label: 'Executive dashboard', icon: 'chart' },
  notifications: { label: 'Notifications', icon: 'bell' },
} as const
type Page = keyof typeof pages

const rolePages: Record<ApiSession['role'], Page[]> = {
  EMPLOYEE: ['home', 'learning', 'catalog', 'paths', 'requests', 'certifications', 'platforms', 'notifications', 'profile'],
  MANAGER: ['team', 'assignments', 'catalog', 'requests', 'notifications', 'profile'],
  TRAINING: ['work', 'executive', 'population', 'assignments', 'catalog', 'requests', 'certifications', 'imports', 'ifcam',
    'notifications', 'movements', 'config', 'audit', 'profile'],
  FINANCE: ['finance', 'requests', 'notifications', 'profile'],
}
const sessionKey = (session: ApiSession) => `${session.role}:${session.email}`
const display = (value: Json) => typeof value === 'string' ? value : JSON.stringify(value, null, 2)
const errorMessage = (error: unknown) => error instanceof Error ? error.message : 'The API could not complete the request.'

function Account({ session }: { session: ApiSession }) {
  const profile = useLoad(signal => learningHubApi.profile(session, signal))
  return <>
    <PageTitle title="My profile" />
    <Card title={profile.value?.fullName ?? session.fullName}>
      {profile.value ? <dl className="details">
        <dt>Profile</dt><dd>{apiRoleName(profile.value.role)}</dd>
        <dt>E-mail</dt><dd>{profile.value.email}</dd>
        <dt>Business Unit</dt><dd>{profile.value.businessUnit ?? '—'}</dd>
        <dt>Role</dt><dd>{profile.value.jobTitle ?? '—'}</dd>
        <dt>Manager email</dt><dd>{profile.value.managerEmail ?? '—'}</dd>
      </dl> : <Loading {...profile} />}
    </Card>
  </>
}

function EmployeeDetails({ profile }: { profile: EmployeeProfile }) {
  return <dl className="details">
    <dt>E-mail</dt><dd>{profile.email}</dd>
    <dt>Business Unit</dt><dd>{profile.businessUnit ?? '—'}</dd>
    <dt>Team</dt><dd>{profile.team ?? '—'}</dd>
    <dt>Role</dt><dd>{profile.jobTitle ?? '—'}</dd>
    <dt>Employment type</dt><dd>{profile.employeeType === 'INTERNAL' ? 'Internal' : 'External'}</dd>
    <dt>PIFOR group</dt><dd>{profile.pifor.targetGroup ?? '—'}</dd>
  </dl>
}

function PersonalData({ session }: { session: ApiSession }) {
  const result = useLoad(async signal => {
    const profile = await learningHubApi.profile(session, signal)
    return learningHubApi.employee(session, profile.employeeId, signal)
  })
  return result.value ? <>
    <EmployeeDetails profile={result.value} />
    <p className="muted small">PIFOR codes</p>
    <p>{result.value.pifor.codes.join(', ') || 'No applicable codes.'}</p>
  </> : <Loading {...result} />
}

function Home({ session }: { session: ApiSession }) {
  const [expanded, setExpanded] = useState(false)
  return <>
    <PageTitle title={`Hello, ${session.fullName.split(' ')[0]}`} />
    <EmployeeInbox session={session} />
    <Card>
      <details className="profile-collapse" onToggle={event => {
        if (event.currentTarget.open) setExpanded(true)
      }}>
        <summary>My details</summary>
        {expanded && <PersonalData session={session} />}
      </details>
    </Card>
  </>
}

function ReportProfile({ session, id }: { session: ApiSession; id: number }) {
  const result = useLoad(signal => learningHubApi.employee(session, id, signal))
  return result.value ? <EmployeeDetails profile={result.value} /> : <Loading {...result} />
}

function Reports({ session, includeInactive }: { session: ApiSession; includeInactive: boolean }) {
  const result = useLoad(signal => learningHubApi.reports(session, includeInactive, signal))
  const [selected, select] = useState<{ id: number; name: string }>()
  const rows = result.value
  if (!rows) return <Card><Loading {...result} /></Card>
  return <>
    <div className="tile-grid two">
      <Tile label={includeInactive ? 'Direct reports' : 'Active direct reports'} value={count(rows.length)} icon="users" />
      <Tile label="Business units represented" value={count(new Set(rows.flatMap(row => row.businessUnit ? [row.businessUnit] : [])).size)} icon="layers" />
    </div>
    <Card title="Direct reports">
      <DataTable scope="subordinados" label="Direct reports" rows={rows} rowId={row => String(row.employeeId)}
        search={row => [row.fullName, row.businessUnit, row.jobTitle].filter(Boolean).join(' ')}
        filters={[{ key: 'bu', label: 'BU', value: row => row.businessUnit ?? '', options: tableOptions(rows.map(row => row.businessUnit)) }]}
        emptyState={{ message: 'There are no direct reports in this selection.' }}
        columns={[
          { key: 'nome', label: 'Name', sort: row => row.fullName, cell: row => <button className="text-btn" onClick={() =>
            select({ id: row.employeeId, name: row.fullName })}>{row.fullName}</button> },
          { key: 'bu', label: 'BU', sort: row => row.businessUnit, cell: row => row.businessUnit },
          { key: 'funcao', label: 'Role', sort: row => row.jobTitle, cell: row => row.jobTitle },
          { key: 'estado', label: 'Status', sort: row => Number(row.activeOnReferenceDate), cell: row => <ApiStatus value={row.activeOnReferenceDate ? 'ACTIVE' : 'INACTIVE'} /> },
        ]} />
    </Card>
    {selected && <Overlay title={selected.name} onClose={() => select(undefined)} drawer>
      <ReportProfile session={session} key={selected.id} id={selected.id} />
    </Overlay>}
  </>
}

function Team({ session }: { session: ApiSession }) {
  const filters = useFilters()
  const includeInactive = filters.get('inativos') === 'sim'
  return <>
    <PageTitle title="My team" description="View your direct reports and their profiles."
      actions={<label className="check"><input type="checkbox" checked={includeInactive}
        onChange={event => filters.set({ inativos: event.target.checked ? 'sim' : null, 'subordinados.pagina': null })} /> Include inactive employees</label>} />
    <TeamCompliance session={session} />
    <Reports key={String(includeInactive)} session={session} includeInactive={includeInactive} />
  </>
}

function Population({ session }: { session: ApiSession }) {
  const result = useLoad(signal => learningHubApi.population(session, signal))
  const population = result.value
  return <>
    <PageTitle title="Employees by business unit" description={population ? `Reference date ${date(population.referenceDate)}` : undefined} />
    {!population ? <Card><Loading {...result} /></Card> : <>
      <div className="tile-grid three">
        <Tile label="Active employees" value={count(population.total)} icon="users" />
        <Tile label="Internal" value={count(population.internal)} icon="chart" />
        <Tile label="External" value={count(population.external)} icon="chart" />
      </div>
      <Card title="Employees by business unit">
        <DataTable scope="populacao" label="Employees by business unit" rows={population.byBusinessUnit}
          rowId={row => row.businessUnit} search={row => row.businessUnit}
          emptyState={{ message: 'There are no active employees in this selection.' }}
          columns={[
            { key: 'bu', label: 'BU', sort: row => row.businessUnit, cell: row => row.businessUnit === 'Unknown' ? 'No business unit' : row.businessUnit },
            { key: 'total', label: 'Total', align: 'right', sort: row => row.total, cell: row => count(row.total) },
            { key: 'internos', label: 'Internal', align: 'right', sort: row => row.internal, cell: row => count(row.internal) },
            { key: 'externos', label: 'External', align: 'right', sort: row => row.external, cell: row => count(row.external) },
          ]} />
      </Card>
    </>}
  </>
}

function Movements({ session }: { session: ApiSession }) {
  const result = useLoad(signal => learningHubApi.movements(session, signal))
  const action = useAction()
  const filters = useFilters()
  const pendingOnly = filters.get('estado') === 'pendentes'
  const all = result.value ?? []
  const pending = all.filter(row => row.state === 'PENDING')
  const [confirm, setConfirm] = useState<{ ids: string[]; clear?: () => void }>()
  const apply = () => confirm && void action.run(async () => {
    const outcome = await runBatch(confirm.ids, async id => {
      const row = await learningHubApi.applyMovement(session, id)
      if (!['APPLIED', 'ALREADY_APPLIED'].includes(row.status)) throw new Error('The service could not apply the movement.')
    })
    setConfirm(undefined)
    confirm.clear?.()
    result.retry()
    if (outcome.errors.length) throw new Error(`${outcome.succeeded} aplicados · ${outcome.errors.length} failed.`)
    return `${outcome.succeeded} ${outcome.succeeded === 1 ? 'movement applied' : 'movements applied'}.`
  })
  return <>
    <PageTitle title="HR movements" />
    <Card>
      <Feedback value={action.feedback} />
      {!result.value ? <Loading {...result} /> : <>
        <StatusTabs label="Movement status" value={pendingOnly ? 'pendentes' : 'todos'} options={[
          { value: 'pendentes', label: 'Pending', count: pending.length }, { value: 'todos', label: 'All', count: all.length },
        ]} onChange={value => filters.set({ estado: value, 'movimentos.pagina': null })} />
        <DataTable scope="movimentos" label="HR movements" rows={pendingOnly ? pending : all} rowId={row => row.movementId}
          search={row => [row.employeeName, movementLabels[row.scenario]].filter(Boolean).join(' ')}
          dateValue={row => row.effectiveDate}
          defaultSort={(a, b) => Number(b.state === 'PENDING') - Number(a.state === 'PENDING') || a.effectiveDate.localeCompare(b.effectiveDate)}
          emptyState={{ message: 'No movements match this selection.', action: <button className="btn small-btn" onClick={() => filters.set({ estado: 'todos' })}>View all</button> }}
          bulk={{ eligible: row => row.state === 'PENDING', actions: (rows, clear) => <button className="btn small-btn primary" disabled={action.busy}
            onClick={() => setConfirm({ ids: rows.map(row => row.movementId), clear })}>Apply selected</button> }}
          columns={[
            { key: 'pessoa', label: 'Employee', sort: row => row.employeeName, cell: row => row.employeeName ?? 'Unidentified' },
            { key: 'mudanca', label: 'Change', sort: row => movementLabels[row.scenario],
              cell: row => <div className="tight-stack">{movementLabels[row.scenario] ?? 'HR update'}
                {row.changedFields.length > 0 && <small className="muted">{[...new Set(row.changedFields.map(field => fieldLabels[field] ?? 'Other HR data'))].join(', ')}</small>}</div> },
            { key: 'data', label: 'Effective date', sort: row => row.effectiveDate, cell: row => date(row.effectiveDate) },
            { key: 'estado', label: 'Status', sort: row => row.state, cell: row => <ApiStatus value={row.state} /> },
            { key: 'acoes', label: 'Actions', cell: row => row.state === 'PENDING' ? <button className="btn small-btn" disabled={action.busy}
              onClick={() => setConfirm({ ids: [row.movementId] })}>Apply</button> : null },
          ]} />
      </>}
    </Card>
    {confirm && <Overlay title="Apply HR movements" onClose={() => setConfirm(undefined)}>
      <p>Confirm application of {confirm.ids.length} {confirm.ids.length === 1 ? 'movimento' : 'movimentos'} to the employee register.</p>
      <div className="form-actions"><button className="btn" onClick={() => setConfirm(undefined)}>Cancel</button>
        <button className="btn primary" disabled={action.busy} onClick={apply}>Confirm changes</button></div>
    </Overlay>}
  </>
}

function ConfigEditor({ session, entry, changed }: { session: ApiSession; entry: ConfigEntry; changed: (entry: ConfigEntry) => void }) {
  const [busy, setBusy] = useState(false)
  const [feedback, setFeedback] = useState<{ error: boolean; message: string }>()
  const isString = typeof entry.value === 'string'
  const isDate = isString && /^\d{4}-\d{2}-\d{2}$/.test(String(entry.value))
  const isNumber = typeof entry.value === 'number'
  const isBoolean = typeof entry.value === 'boolean'
  const range = entry.value && typeof entry.value === 'object' && !Array.isArray(entry.value) &&
    typeof entry.value.start === 'string' && typeof entry.value.end === 'string' ? entry.value : null

  async function save(change: () => Promise<ConfigEntry>, message: string) {
    setBusy(true)
    setFeedback(undefined)
    try {
      changed(await change())
      setFeedback({ error: false, message })
    } catch (error) {
      setFeedback({ error: true, message: errorMessage(error) })
    } finally { setBusy(false) }
  }

  return <form className="form" key={JSON.stringify(entry.value)} onSubmit={event => {
    const field = formData(event)
    void save(async () => {
      const value = field('value')
      let parsed: Json
      try { parsed = range ? { start: field('start'), end: field('end') } : isString ? value : JSON.parse(value) as Json }
      catch { throw new Error('Enter a valid JSON value.') }
      return learningHubApi.updateConfig(session, entry.key, parsed)
    }, 'Parameter saved.')
  }}>
    <p>{entry.description}</p>
    {range ? <div className="fields two">
      <Field label="Start date"><input required type="date" name="start" defaultValue={String(range.start)} /></Field>
      <Field label="End date"><input required type="date" name="end" defaultValue={String(range.end)} /></Field>
    </div> : <Field label="Current value">
      {isBoolean ? <select name="value" defaultValue={String(entry.value)}><option value="true">Yes</option><option value="false">No</option></select>
        : isString || isNumber ? <input required name="value" type={isDate ? 'date' : isNumber ? 'number' : 'text'} defaultValue={display(entry.value)} />
        : <textarea required rows={5} name="value" defaultValue={display(entry.value)} />}
    </Field>}
    <p className="muted small">Default value <strong>{configValue(entry.defaultValue)}</strong></p>
    {feedback && (feedback.error ? <ErrorMessage>{feedback.message}</ErrorMessage> : <p role="status">{feedback.message}</p>)}
    <div className="form-actions">
      <button className="btn" type="button" disabled={busy || !entry.modified} onClick={() => void save(
        () => learningHubApi.resetConfig(session, entry.key), 'Default value restored.',
      )}>Restore default</button>
      <button className="btn primary" disabled={busy}>Save parameter</button>
    </div>
  </form>
}

function configValue(value: Json) {
  if (typeof value === 'boolean') return value ? 'Yes' : 'No'
  if (typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)) return date(value)
  if (value && typeof value === 'object' && !Array.isArray(value) && typeof value.start === 'string' && typeof value.end === 'string') {
    return `${date(value.start)} – ${date(value.end)}`
  }
  return value === null ? '—' : display(value)
}

function Config({ session }: { session: ApiSession }) {
  const config = useLoad(signal => learningHubApi.config(session, signal))
  const [selected, setSelected] = useState<string>()
  const [changes, setChanges] = useState<Record<string, ConfigEntry>>({})
  const items = config.value?.map(entry => changes[entry.key] ?? entry)
  const entry = items?.find(item => item.key === selected)
  return <>
    <PageTitle title="Rules" />
    <Card>
      {items ? <DataTable scope="regras" label="Parameters" rows={items} rowId={row => row.key}
        search={row => (configLabels[row.key] ?? '') + ' ' + row.description}
        emptyState={{ message: 'No parameters are available.' }}
        columns={[
          { key: 'rotulo', label: 'Parameter', sort: row => configLabels[row.key], cell: row => <div className="tight-stack">
            <strong>{configLabels[row.key] ?? row.description}</strong><small className="muted">{row.key}</small></div> },
          { key: 'atual', label: 'Current value', sort: row => configValue(row.value), cell: row => configValue(row.value) },
          { key: 'inicial', label: 'Default value', cell: row => configValue(row.defaultValue) },
          { key: 'acoes', label: 'Action', cell: row => <button className="btn small-btn" onClick={() => setSelected(row.key)}>Edit</button> },
        ]} /> : <Loading {...config} />}
    </Card>
    {entry && <Overlay title={configLabels[entry.key] ?? 'Edit parameter'} onClose={() => setSelected(undefined)}>
      <ConfigEditor session={session} key={entry.key} entry={entry} changed={value => setChanges(previous => ({ ...previous, [value.key]: value }))} />
    </Overlay>}
  </>
}

function Audit({ session }: { session: ApiSession }) {
  const filters = useFilters()
  const page = Math.max(0, Number(filters.get('pagina')) || 0)
  const query = { action: filters.get('acao'), actorRole: filters.get('perfil'), from: filters.get('inicio'), to: filters.get('fim') }
  const results = useLoad(signal => learningHubApi.audit(session, page, query, signal), JSON.stringify({ page, query }))
  const [selected, setSelected] = useState<AuditEntry>()
  const result = results.value
  return <>
    <PageTitle title="Audit" />
    <Card>
      <div className="fields filters filter-card">
        <Field label="Action type"><select value={query.action} onChange={event => filters.set({ acao: event.target.value, pagina: null })}>
          <option value="">All</option>{Object.entries(auditActions).sort((a, b) => a[1].localeCompare(b[1], 'en-GB')).map(([value, name]) =>
            <option key={value} value={value}>{name}</option>)}
        </select></Field>
        <Field label="Profile"><select value={query.actorRole} onChange={event => filters.set({ perfil: event.target.value, pagina: null })}>
          <option value="">All</option>{(['EMPLOYEE', 'MANAGER', 'TRAINING', 'FINANCE'] as const).map(role => <option key={role} value={role}>{apiRoleName(role)}</option>)}
        </select></Field>
        <Field label="From"><input type="date" value={query.from} onChange={event => filters.set({ inicio: event.target.value, pagina: null })} /></Field>
        <Field label="To"><input type="date" value={query.to} onChange={event => filters.set({ fim: event.target.value, pagina: null })} /></Field>
      </div>
      {!result ? <Loading {...results} /> : <>
        <DataTable scope="registos" label="Audit trail" rows={result.items} rowId={row => String(row.auditId)}
          emptyState={{ message: 'No events match these filters.', action: <a className="btn small-btn" href={routeHref('audit')}>Clear filters</a> }}
          columns={[
            { key: 'data', label: 'When', sort: row => row.occurredAt, cell: row => <time dateTime={row.occurredAt}>{date(row.occurredAt)} {row.occurredAt.slice(11, 16)} UTC</time> },
            { key: 'perfil', label: 'Profile', sort: row => row.actorRole, cell: row => row.actorRole ? apiRoleName(row.actorRole) : 'System' },
            { key: 'acao', label: 'Action', sort: row => auditActions[row.action], cell: row => auditActions[row.action] ?? 'Other event' },
            { key: 'alvo', label: 'Target', sort: row => auditEntities[row.entityType], cell: row => auditEntities[row.entityType] ?? 'Other record' },
            { key: 'detalhes', label: 'Details', cell: row => <button className="text-btn" onClick={() => setSelected(row)}>View details</button> },
          ]} />
        {result.totalPages > 1 && <div className="form-actions">
          <button className="btn" disabled={page === 0} onClick={() => filters.set({ pagina: String(page - 1) })}>Previous page</button>
          <span className="small muted">Page {page + 1} de {result.totalPages} · {result.totalElements} registos</span>
          <button className="btn" disabled={page + 1 >= result.totalPages} onClick={() => filters.set({ pagina: String(page + 1) })}>Next page</button>
        </div>}
      </>}
    </Card>
    {selected && <Overlay title={auditActions[selected.action] ?? 'Audit event'} onClose={() => setSelected(undefined)} drawer>
      <dl className="details">
        <dt>Actor</dt><dd>{selected.actorEmployeeId ?? '—'}</dd>
        <dt>Import</dt><dd>{selected.importBatchId ?? '—'}</dd>
        <dt>Source row</dt><dd>{selected.sourceRow ?? '—'}</dd>
        <dt>Before</dt><dd>{configValue(selected.before)}</dd>
        <dt>After</dt><dd>{configValue(selected.after)}</dd>
        <dt>Details</dt><dd>{configValue(selected.details)}</dd>
      </dl>
    </Overlay>}
  </>
}

const views = {
  home: Home, work: TrainingInbox, finance: FinanceHome, team: Team, population: Population, profile: Account, movements: Movements, config: Config, audit: Audit,
  catalog: LiveCatalog, learning: LiveLearning, platforms: LivePlatforms, paths: LivePaths, assignments: LiveAssignments,
  requests: LiveRequests, certifications: LiveCertifications, imports: LiveImports, ifcam: LiveIfcam, executive: LiveKpis,
  notifications: LiveNotifications,
}

export function BackendApp() {
  const users = useLoad(learningHubApi.sessions)
  const [selected, select] = useState('')
  const [storedRole, setStoredRole] = useState(() => {
    try { return sessionStorage.getItem('klx-role') } catch { return null }
  })
  const { page, hash } = useRoute()
  const [assistantOpen, setAssistantOpen] = useState(false)
  const session = users.value?.find(user => sessionKey(user) === selected) ??
    users.value?.find(user => user.role === storedRole) ?? users.value?.find(user => user.role === 'EMPLOYEE') ?? users.value?.[0]
  const navigationItems = session ? rolePages[session.role] : []
  const active = page && navigationItems.includes(page) ? page : navigationItems[0]
  const View = active ? views[active] : undefined
  const pending = useLoad(signal => session && session.role !== 'EMPLOYEE'
    ? learningHubApi.pendingRequests(session, signal) : Promise.resolve([]), (session ? sessionKey(session) : '') + ':' + active)
  useEffect(() => {
    if (active && page !== active) {
      window.history.replaceState(window.history.state, '', routeHref(active))
      window.dispatchEvent(new Event('hashchange'))
    }
  }, [active, page, hash])
  const canUseAssistant = session && session.role !== 'FINANCE'

  return <>
  <WorkspaceShell
    title={active ? pages[active].label : 'Session'}
    profile={session && { name: session.fullName, caption: apiRoleName(session.role) }}
    navigation={close => navigationItems.map(id => <a key={id} href={routeHref(id)} aria-current={active === id ? 'page' : undefined}
      onClick={() => { close(); window.scrollTo({ top: 0 }) }}>
      <Icon name={pages[id].icon} size={19} />{id === 'requests' && session?.role === 'EMPLOYEE' ? 'My requests' : pages[id].label}
      {id === 'requests' && !!pending.value?.length && <span className="nav-count" title="Requests awaiting your decision">{count(pending.value.length)}</span>}
    </a>)}
    footer={canUseAssistant && <button className="assistant-button" aria-haspopup="dialog" onClick={() => setAssistantOpen(true)}>
      <Icon name="spark" size={18} /> KLx Assistant <Icon name="arrow" size={16} />
    </button>}
    actions={session && <>
      <label className="role-picker"><span>Access session</span>
        <select aria-label="Access session" value={sessionKey(session)} onChange={event => {
          const next = users.value?.find(user => sessionKey(user) === event.target.value)
          if (!next) return
          select(event.target.value)
          setStoredRole(next.role)
          try { sessionStorage.setItem('klx-role', next.role) } catch { /* The session remains selected in memory. */ }
          window.location.hash = routeHref(rolePages[next.role][0])
          setAssistantOpen(false)
          window.scrollTo({ top: 0 })
        }}>
          {users.value?.map(user => <option key={sessionKey(user)} value={sessionKey(user)}>{apiRoleName(user.role)} · {user.fullName}</option>)}
        </select>
      </label>
      {canUseAssistant && <button type="button" className="icon-btn assistant-mobile" aria-label="KLx Assistant" aria-haspopup="dialog"
        onClick={() => setAssistantOpen(true)}><Icon name="spark" size={20} /></button>}
    </>}
  >
    {session && View ? <View key={sessionKey(session) + ':' + active} session={session} />
      : <><PageTitle title="Learning Hub" /><Card>
        {users.value ? <Empty>The API did not return any access sessions.</Empty> : <Loading {...users} />}
      </Card></>}
  </WorkspaceShell>
  {canUseAssistant && <BackendAssistant key={sessionKey(session)} session={session} open={assistantOpen}
    onClose={() => setAssistantOpen(false)} />}
  </>
}
