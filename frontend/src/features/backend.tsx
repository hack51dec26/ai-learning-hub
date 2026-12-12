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
  work: { label: 'Fila de trabalho', icon: 'home' },
  finance: { label: 'Painel financeiro', icon: 'home' },
  home: { label: 'O meu painel', icon: 'home' },
  team: { label: 'A minha equipa', icon: 'users' },
  population: { label: 'População por BU', icon: 'chart' },
  profile: { label: 'O meu perfil', icon: 'users' },
  movements: { label: 'Movimentos de RH', icon: 'sync' },
  config: { label: 'Regras', icon: 'settings' },
  audit: { label: 'Auditoria', icon: 'file' },
  catalog: { label: 'Catálogo', icon: 'catalog' },
  learning: { label: 'As minhas formações', icon: 'book' },
  platforms: { label: 'Acesso a plataformas', icon: 'key' },
  paths: { label: 'Percursos', icon: 'layers' },
  assignments: { label: 'Atribuir formação', icon: 'plus' },
  requests: { label: 'Pedidos e aprovações', icon: 'file' },
  certifications: { label: 'Certificações', icon: 'award' },
  imports: { label: 'Importações', icon: 'upload' },
  ifcam: { label: 'Diretório IFCAM', icon: 'sync' },
  executive: { label: 'Dashboard executivo', icon: 'chart' },
  notifications: { label: 'Notificações', icon: 'bell' },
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
const errorMessage = (error: unknown) => error instanceof Error ? error.message : 'Ocorreu um erro ao consultar a API.'

function Account({ session }: { session: ApiSession }) {
  const profile = useLoad(signal => learningHubApi.profile(session, signal))
  return <>
    <PageTitle title="O meu perfil" />
    <Card title={profile.value?.fullName ?? session.fullName}>
      {profile.value ? <dl className="details">
        <dt>Perfil</dt><dd>{apiRoleName(profile.value.role)}</dd>
        <dt>E-mail</dt><dd>{profile.value.email}</dd>
        <dt>Business Unit</dt><dd>{profile.value.businessUnit ?? '—'}</dd>
        <dt>Função</dt><dd>{profile.value.jobTitle ?? '—'}</dd>
        <dt>E-mail da chefia</dt><dd>{profile.value.managerEmail ?? '—'}</dd>
      </dl> : <Loading {...profile} />}
    </Card>
  </>
}

function EmployeeDetails({ profile }: { profile: EmployeeProfile }) {
  return <dl className="details">
    <dt>E-mail</dt><dd>{profile.email}</dd>
    <dt>Business Unit</dt><dd>{profile.businessUnit ?? '—'}</dd>
    <dt>Equipa</dt><dd>{profile.team ?? '—'}</dd>
    <dt>Função</dt><dd>{profile.jobTitle ?? '—'}</dd>
    <dt>Tipo de vínculo</dt><dd>{profile.employeeType === 'INTERNAL' ? 'Interno' : 'Externo'}</dd>
    <dt>Grupo PIFOR</dt><dd>{profile.pifor.targetGroup ?? '—'}</dd>
  </dl>
}

function PersonalData({ session }: { session: ApiSession }) {
  const result = useLoad(async signal => {
    const profile = await learningHubApi.profile(session, signal)
    return learningHubApi.employee(session, profile.employeeId, signal)
  })
  return result.value ? <>
    <EmployeeDetails profile={result.value} />
    <p className="muted small">Códigos PIFOR</p>
    <p>{result.value.pifor.codes.join(', ') || 'Não há códigos aplicáveis.'}</p>
  </> : <Loading {...result} />
}

function Home({ session }: { session: ApiSession }) {
  const [expanded, setExpanded] = useState(false)
  return <>
    <PageTitle title={`Olá, ${session.fullName.split(' ')[0]}`} />
    <EmployeeInbox session={session} />
    <Card>
      <details className="profile-collapse" onToggle={event => {
        if (event.currentTarget.open) setExpanded(true)
      }}>
        <summary>Os meus dados</summary>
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
      <Tile label={includeInactive ? 'Subordinados diretos' : 'Subordinados diretos ativos'} value={count(rows.length)} icon="users" />
      <Tile label="Business Units representadas" value={count(new Set(rows.flatMap(row => row.businessUnit ? [row.businessUnit] : [])).size)} icon="layers" />
    </div>
    <Card title="Subordinados diretos">
      <DataTable scope="subordinados" label="Subordinados diretos" rows={rows} rowId={row => String(row.employeeId)}
        search={row => [row.fullName, row.businessUnit, row.jobTitle].filter(Boolean).join(' ')}
        filters={[{ key: 'bu', label: 'BU', value: row => row.businessUnit ?? '', options: tableOptions(rows.map(row => row.businessUnit)) }]}
        emptyState={{ message: 'Não há subordinados diretos nesta seleção.' }}
        columns={[
          { key: 'nome', label: 'Nome', sort: row => row.fullName, cell: row => <button className="text-btn" onClick={() =>
            select({ id: row.employeeId, name: row.fullName })}>{row.fullName}</button> },
          { key: 'bu', label: 'BU', sort: row => row.businessUnit, cell: row => row.businessUnit },
          { key: 'funcao', label: 'Função', sort: row => row.jobTitle, cell: row => row.jobTitle },
          { key: 'estado', label: 'Estado', sort: row => Number(row.activeOnReferenceDate), cell: row => <ApiStatus value={row.activeOnReferenceDate ? 'ACTIVE' : 'INACTIVE'} /> },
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
    <PageTitle title="A minha equipa" description="Consulte os subordinados diretos e os seus perfis."
      actions={<label className="check"><input type="checkbox" checked={includeInactive}
        onChange={event => filters.set({ inativos: event.target.checked ? 'sim' : null, 'subordinados.pagina': null })} /> Incluir inativos</label>} />
    <TeamCompliance session={session} />
    <Reports key={String(includeInactive)} session={session} includeInactive={includeInactive} />
  </>
}

function Population({ session }: { session: ApiSession }) {
  const result = useLoad(signal => learningHubApi.population(session, signal))
  const population = result.value
  return <>
    <PageTitle title="População por BU" description={population ? `Data de referência ${date(population.referenceDate)}` : undefined} />
    {!population ? <Card><Loading {...result} /></Card> : <>
      <div className="tile-grid three">
        <Tile label="População ativa" value={count(population.total)} icon="users" />
        <Tile label="Internos" value={count(population.internal)} icon="chart" />
        <Tile label="Externos" value={count(population.external)} icon="chart" />
      </div>
      <Card title="Distribuição por Business Unit">
        <DataTable scope="populacao" label="População por BU" rows={population.byBusinessUnit}
          rowId={row => row.businessUnit} search={row => row.businessUnit}
          emptyState={{ message: 'Não há colaboradores ativos nesta seleção.' }}
          columns={[
            { key: 'bu', label: 'BU', sort: row => row.businessUnit, cell: row => row.businessUnit === 'Unknown' ? 'Sem BU' : row.businessUnit },
            { key: 'total', label: 'Total', align: 'right', sort: row => row.total, cell: row => count(row.total) },
            { key: 'internos', label: 'Internos', align: 'right', sort: row => row.internal, cell: row => count(row.internal) },
            { key: 'externos', label: 'Externos', align: 'right', sort: row => row.external, cell: row => count(row.external) },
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
      if (!['APPLIED', 'ALREADY_APPLIED'].includes(row.status)) throw new Error('O movimento não foi aplicado pelo serviço.')
    })
    setConfirm(undefined)
    confirm.clear?.()
    result.retry()
    if (outcome.errors.length) throw new Error(`${outcome.succeeded} aplicados · ${outcome.errors.length} falharam.`)
    return `${outcome.succeeded} ${outcome.succeeded === 1 ? 'movimento aplicado' : 'movimentos aplicados'}.`
  })
  return <>
    <PageTitle title="Movimentos de RH" />
    <Card>
      <Feedback value={action.feedback} />
      {!result.value ? <Loading {...result} /> : <>
        <StatusTabs label="Estado dos movimentos" value={pendingOnly ? 'pendentes' : 'todos'} options={[
          { value: 'pendentes', label: 'Pendentes', count: pending.length }, { value: 'todos', label: 'Todos', count: all.length },
        ]} onChange={value => filters.set({ estado: value, 'movimentos.pagina': null })} />
        <DataTable scope="movimentos" label="Movimentos de RH" rows={pendingOnly ? pending : all} rowId={row => row.movementId}
          search={row => [row.employeeName, movementLabels[row.scenario]].filter(Boolean).join(' ')}
          dateValue={row => row.effectiveDate}
          defaultSort={(a, b) => Number(b.state === 'PENDING') - Number(a.state === 'PENDING') || a.effectiveDate.localeCompare(b.effectiveDate)}
          emptyState={{ message: 'Não há movimentos nesta seleção.', action: <button className="btn small-btn" onClick={() => filters.set({ estado: 'todos' })}>Ver todos</button> }}
          bulk={{ eligible: row => row.state === 'PENDING', actions: (rows, clear) => <button className="btn small-btn primary" disabled={action.busy}
            onClick={() => setConfirm({ ids: rows.map(row => row.movementId), clear })}>Aplicar selecionados</button> }}
          columns={[
            { key: 'pessoa', label: 'Colaborador', sort: row => row.employeeName, cell: row => row.employeeName ?? 'Por identificar' },
            { key: 'mudanca', label: 'Alteração', sort: row => movementLabels[row.scenario],
              cell: row => <div className="tight-stack">{movementLabels[row.scenario] ?? 'Atualização de RH'}
                {row.changedFields.length > 0 && <small className="muted">{[...new Set(row.changedFields.map(field => fieldLabels[field] ?? 'Outros dados de RH'))].join(', ')}</small>}</div> },
            { key: 'data', label: 'Data efetiva', sort: row => row.effectiveDate, cell: row => date(row.effectiveDate) },
            { key: 'estado', label: 'Estado', sort: row => row.state, cell: row => <ApiStatus value={row.state} /> },
            { key: 'acoes', label: 'Ações', cell: row => row.state === 'PENDING' ? <button className="btn small-btn" disabled={action.busy}
              onClick={() => setConfirm({ ids: [row.movementId] })}>Aplicar</button> : null },
          ]} />
      </>}
    </Card>
    {confirm && <Overlay title="Aplicar movimentos de RH" onClose={() => setConfirm(undefined)}>
      <p>Confirme a aplicação de {confirm.ids.length} {confirm.ids.length === 1 ? 'movimento' : 'movimentos'} ao registo de colaboradores.</p>
      <div className="form-actions"><button className="btn" onClick={() => setConfirm(undefined)}>Cancelar</button>
        <button className="btn primary" disabled={action.busy} onClick={apply}>Confirmar aplicação</button></div>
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
      catch { throw new Error('Introduza um valor JSON válido.') }
      return learningHubApi.updateConfig(session, entry.key, parsed)
    }, 'Parâmetro guardado.')
  }}>
    <p>{entry.description}</p>
    {range ? <div className="fields two">
      <Field label="Data inicial"><input required type="date" name="start" defaultValue={String(range.start)} /></Field>
      <Field label="Data final"><input required type="date" name="end" defaultValue={String(range.end)} /></Field>
    </div> : <Field label="Valor atual">
      {isBoolean ? <select name="value" defaultValue={String(entry.value)}><option value="true">Sim</option><option value="false">Não</option></select>
        : isString || isNumber ? <input required name="value" type={isDate ? 'date' : isNumber ? 'number' : 'text'} defaultValue={display(entry.value)} />
        : <textarea required rows={5} name="value" defaultValue={display(entry.value)} />}
    </Field>}
    <p className="muted small">Valor inicial <strong>{configValue(entry.defaultValue)}</strong></p>
    {feedback && (feedback.error ? <ErrorMessage>{feedback.message}</ErrorMessage> : <p role="status">{feedback.message}</p>)}
    <div className="form-actions">
      <button className="btn" type="button" disabled={busy || !entry.modified} onClick={() => void save(
        () => learningHubApi.resetConfig(session, entry.key), 'Valor inicial restaurado.',
      )}>Restaurar valor inicial</button>
      <button className="btn primary" disabled={busy}>Guardar parâmetro</button>
    </div>
  </form>
}

function configValue(value: Json) {
  if (typeof value === 'boolean') return value ? 'Sim' : 'Não'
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
    <PageTitle title="Regras" />
    <Card>
      {items ? <DataTable scope="regras" label="Parâmetros" rows={items} rowId={row => row.key}
        search={row => (configLabels[row.key] ?? '') + ' ' + row.description}
        emptyState={{ message: 'Não há parâmetros disponíveis.' }}
        columns={[
          { key: 'rotulo', label: 'Parâmetro', sort: row => configLabels[row.key], cell: row => <div className="tight-stack">
            <strong>{configLabels[row.key] ?? row.description}</strong><small className="muted">{row.key}</small></div> },
          { key: 'atual', label: 'Valor atual', sort: row => configValue(row.value), cell: row => configValue(row.value) },
          { key: 'inicial', label: 'Valor inicial', cell: row => configValue(row.defaultValue) },
          { key: 'acoes', label: 'Ação', cell: row => <button className="btn small-btn" onClick={() => setSelected(row.key)}>Editar</button> },
        ]} /> : <Loading {...config} />}
    </Card>
    {entry && <Overlay title={configLabels[entry.key] ?? 'Editar parâmetro'} onClose={() => setSelected(undefined)}>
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
    <PageTitle title="Auditoria" />
    <Card>
      <div className="fields filters filter-card">
        <Field label="Tipo de ação"><select value={query.action} onChange={event => filters.set({ acao: event.target.value, pagina: null })}>
          <option value="">Todas</option>{Object.entries(auditActions).sort((a, b) => a[1].localeCompare(b[1], 'pt-PT')).map(([value, name]) =>
            <option key={value} value={value}>{name}</option>)}
        </select></Field>
        <Field label="Perfil"><select value={query.actorRole} onChange={event => filters.set({ perfil: event.target.value, pagina: null })}>
          <option value="">Todos</option>{(['EMPLOYEE', 'MANAGER', 'TRAINING', 'FINANCE'] as const).map(role => <option key={role} value={role}>{apiRoleName(role)}</option>)}
        </select></Field>
        <Field label="Desde"><input type="date" value={query.from} onChange={event => filters.set({ inicio: event.target.value, pagina: null })} /></Field>
        <Field label="Até"><input type="date" value={query.to} onChange={event => filters.set({ fim: event.target.value, pagina: null })} /></Field>
      </div>
      {!result ? <Loading {...results} /> : <>
        <DataTable scope="registos" label="Trilho de auditoria" rows={result.items} rowId={row => String(row.auditId)}
          emptyState={{ message: 'Não há eventos com estes filtros.', action: <a className="btn small-btn" href={routeHref('audit')}>Limpar filtros</a> }}
          columns={[
            { key: 'data', label: 'Quando', sort: row => row.occurredAt, cell: row => <time dateTime={row.occurredAt}>{date(row.occurredAt)} {row.occurredAt.slice(11, 16)} UTC</time> },
            { key: 'perfil', label: 'Perfil', sort: row => row.actorRole, cell: row => row.actorRole ? apiRoleName(row.actorRole) : 'Sistema' },
            { key: 'acao', label: 'Ação', sort: row => auditActions[row.action], cell: row => auditActions[row.action] ?? 'Outro evento' },
            { key: 'alvo', label: 'Alvo', sort: row => auditEntities[row.entityType], cell: row => auditEntities[row.entityType] ?? 'Outro registo' },
            { key: 'detalhes', label: 'Detalhes', cell: row => <button className="text-btn" onClick={() => setSelected(row)}>Ver detalhes</button> },
          ]} />
        {result.totalPages > 1 && <div className="form-actions">
          <button className="btn" disabled={page === 0} onClick={() => filters.set({ pagina: String(page - 1) })}>Página anterior</button>
          <span className="small muted">Página {page + 1} de {result.totalPages} · {result.totalElements} registos</span>
          <button className="btn" disabled={page + 1 >= result.totalPages} onClick={() => filters.set({ pagina: String(page + 1) })}>Página seguinte</button>
        </div>}
      </>}
    </Card>
    {selected && <Overlay title={auditActions[selected.action] ?? 'Evento de auditoria'} onClose={() => setSelected(undefined)} drawer>
      <dl className="details">
        <dt>Autor</dt><dd>{selected.actorEmployeeId ?? '—'}</dd>
        <dt>Importação</dt><dd>{selected.importBatchId ?? '—'}</dd>
        <dt>Linha de origem</dt><dd>{selected.sourceRow ?? '—'}</dd>
        <dt>Antes</dt><dd>{configValue(selected.before)}</dd>
        <dt>Depois</dt><dd>{configValue(selected.after)}</dd>
        <dt>Detalhes</dt><dd>{configValue(selected.details)}</dd>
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
    title={active ? pages[active].label : 'Sessão'}
    profile={session && { name: session.fullName, caption: apiRoleName(session.role) }}
    navigation={close => navigationItems.map(id => <a key={id} href={routeHref(id)} aria-current={active === id ? 'page' : undefined}
      onClick={() => { close(); window.scrollTo({ top: 0 }) }}>
      <Icon name={pages[id].icon} size={19} />{id === 'requests' && session?.role === 'EMPLOYEE' ? 'Os meus pedidos' : pages[id].label}
      {id === 'requests' && !!pending.value?.length && <span className="nav-count" title="Pedidos à espera da sua decisão">{count(pending.value.length)}</span>}
    </a>)}
    footer={canUseAssistant && <button className="assistant-button" onClick={() => setAssistantOpen(true)}>
      <Icon name="spark" size={18} /> Assistente KLX <Icon name="arrow" size={16} />
    </button>}
    actions={session && <>
      <label className="role-picker"><span>Sessão de acesso</span>
        <select aria-label="Sessão de acesso" value={sessionKey(session)} onChange={event => {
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
      {canUseAssistant && <button type="button" className="icon-btn assistant-mobile" aria-label="Assistente KLX"
        onClick={() => setAssistantOpen(true)}><Icon name="spark" size={20} /></button>}
    </>}
  >
    {session && View ? <View key={sessionKey(session) + ':' + active} session={session} />
      : <><PageTitle title="Learning Hub" /><Card>
        {users.value ? <Empty>A API não devolveu sessões de acesso.</Empty> : <Loading {...users} />}
      </Card></>}
  </WorkspaceShell>
  {canUseAssistant && assistantOpen && <BackendAssistant key={sessionKey(session)} session={session}
    onClose={() => setAssistantOpen(false)} />}
  </>
}
