import { useEffect, useRef, useState } from 'react'
import { WorkspaceShell } from '../components/workspace-shell'
import { Badge, Card, count, date, Empty, ErrorMessage, Field, formData, Icon, Overlay, PageTitle, Table, Tile } from '../components/ui'
import { apiRoleName, learningHubApi, type ApiSession, type AuditEntry, type ConfigEntry, type EmployeeProfile, type Json } from '../data/gateway'
import { BackendAssistant } from './backend-assistant'

const pages = {
  home: { label: 'O meu painel', icon: 'home' },
  team: { label: 'A minha equipa', icon: 'users' },
  population: { label: 'População por BU', icon: 'chart' },
  profile: { label: 'O meu perfil', icon: 'users' },
  movements: { label: 'Movimentos de RH', icon: 'sync' },
  config: { label: 'Regras', icon: 'settings' },
  audit: { label: 'Auditoria', icon: 'file' },
} as const
type Page = keyof typeof pages

const rolePages: Record<ApiSession['role'], Page[]> = {
  EMPLOYEE: ['home', 'profile'],
  MANAGER: ['team', 'profile'],
  TRAINING: ['population', 'movements', 'config', 'audit', 'profile'],
  FINANCE: ['profile'],
}
const sessionKey = (session: ApiSession) => `${session.role}:${session.email}`
const display = (value: Json) => typeof value === 'string' ? value : JSON.stringify(value, null, 2)
const errorMessage = (error: unknown) => error instanceof Error ? error.message : 'Ocorreu um erro ao consultar a API.'

function useLoad<T>(load: (signal: AbortSignal) => Promise<T>) {
  const [result, setResult] = useState<{ value?: T; error?: string }>({})
  const loader = useRef(load)
  loader.current = load
  const [attempt, setAttempt] = useState(0)
  useEffect(() => {
    const controller = new AbortController()
    setResult({})
    loader.current(controller.signal).then(
      value => { if (!controller.signal.aborted) setResult({ value }) },
      error => { if (!controller.signal.aborted) setResult({ error: errorMessage(error) }) },
    )
    return () => controller.abort()
  }, [attempt])
  return { ...result, retry: () => setAttempt(value => value + 1) }
}

function Loading({ error, retry }: { error?: string; retry: () => void }) {
  return error ? <><ErrorMessage>{error}</ErrorMessage><button className="btn" onClick={retry}>Tentar novamente</button></>
    : <p role="status">A carregar…</p>
}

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

function Home({ session }: { session: ApiSession }) {
  const result = useLoad(async signal => {
    const profile = await learningHubApi.profile(session, signal)
    return learningHubApi.employee(session, profile.employeeId, signal)
  })
  const profile = result.value
  return <>
    <PageTitle title={`Olá, ${session.fullName.split(' ')[0]}`} description="Consulte o seu perfil e a atribuição PIFOR na data de referência." />
    {!profile ? <Card><Loading {...result} /></Card> : <>
      <div className="hero">
        <div className="hero-content">
          <div className="hero-label"><span><Icon name="users" size={18} /></span> O meu perfil de formação</div>
          <Badge tone={profile.activeOnReferenceDate ? 'green' : 'neutral'}>{profile.activeOnReferenceDate ? 'Ativo' : 'Inativo'}</Badge>
          <p>{profile.fullName}{profile.jobTitle && ` · ${profile.jobTitle}`}</p>
        </div>
        <div className="hero-deadline"><Icon name="layers" size={22} /><span>Business Unit</span><strong>{profile.businessUnit ?? '—'}</strong></div>
      </div>
      <div className="tile-grid three">
        <Tile label="Business Unit" value={profile.businessUnit ?? '—'} icon="layers" />
        <Tile label="Tipo de vínculo" value={profile.employeeType === 'INTERNAL' ? 'Interno' : 'Externo'} icon="users" />
        <Tile label="Códigos PIFOR aplicáveis" value={count(profile.pifor.codes.length)} icon="award" />
      </div>
      <div className="split dashboard-split">
        <Card title="O meu perfil"><EmployeeDetails profile={profile} /></Card>
        <Card title="Códigos PIFOR">
          {profile.pifor.codes.length ? <div className="chips">{profile.pifor.codes.map(code => <Badge key={code}>{code}</Badge>)}</div>
            : <Empty>Não há códigos PIFOR aplicáveis.</Empty>}
        </Card>
      </div>
    </>}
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
      <Table headers={['Nome', 'Business Unit', 'Função', 'Estado']} rows={rows.map(row => ({
        id: String(row.employeeId), cells: [
          <button className="text-btn" onClick={() => select({ id: row.employeeId, name: row.fullName })}>{row.fullName}</button>,
          row.businessUnit, row.jobTitle,
          <Badge tone={row.activeOnReferenceDate ? 'green' : 'neutral'}>{row.activeOnReferenceDate ? 'Ativo' : 'Inativo'}</Badge>,
        ],
      }))} />
    </Card>
    {selected && <Overlay title={selected.name} onClose={() => select(undefined)} drawer>
      <ReportProfile session={session} key={selected.id} id={selected.id} />
    </Overlay>}
  </>
}

function Team({ session }: { session: ApiSession }) {
  const [includeInactive, setIncludeInactive] = useState(false)
  return <>
    <PageTitle title="A minha equipa" description="Consulte os subordinados diretos e os seus perfis."
      actions={<label className="check"><input type="checkbox" checked={includeInactive}
        onChange={event => setIncludeInactive(event.target.checked)} /> Incluir inativos</label>} />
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
        <Table headers={['Business Unit', 'Total', 'Internos', 'Externos']} rows={population.byBusinessUnit.map(row => ({
          id: row.businessUnit, cells: [row.businessUnit, count(row.total), count(row.internal), count(row.external)],
        }))} />
      </Card>
    </>}
  </>
}

const movementStates = {
  APPLIED: 'Aplicado', PENDING: 'Pendente', NOT_YET_EFFECTIVE: 'Ainda não efetivo',
}

function Movements({ session }: { session: ApiSession }) {
  const result = useLoad(signal => learningHubApi.movements(session, signal))
  return <>
    <PageTitle title="Movimentos de RH" />
    <Card>
      {!result.value ? <Loading {...result} /> : <Table headers={['Movimento', 'Cenário', 'Data efetiva', 'Estado']} rows={result.value.map(row => ({
        id: row.movementId, cells: [row.movementId, row.scenario, date(row.effectiveDate),
          <Badge tone={row.state === 'APPLIED' ? 'green' : 'neutral'}>{movementStates[row.state]}</Badge>],
      }))} />}
    </Card>
  </>
}

function ConfigEditor({ session, entry, changed }: { session: ApiSession; entry: ConfigEntry; changed: (entry: ConfigEntry) => void }) {
  const [busy, setBusy] = useState(false)
  const [feedback, setFeedback] = useState<{ error: boolean; message: string }>()
  const isString = typeof entry.value === 'string'
  const isDate = isString && /^\d{4}-\d{2}-\d{2}$/.test(String(entry.value))
  const isNumber = typeof entry.value === 'number'
  const isBoolean = typeof entry.value === 'boolean'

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
      try { parsed = isString ? value : JSON.parse(value) as Json }
      catch { throw new Error('Introduza um valor JSON válido.') }
      return learningHubApi.updateConfig(session, entry.key, parsed)
    }, 'Parâmetro guardado.')
  }}>
    <p>{entry.description}</p>
    <Field label="Valor atual">
      {isBoolean ? <select name="value" defaultValue={String(entry.value)}><option value="true">Sim</option><option value="false">Não</option></select>
        : isString || isNumber ? <input required name="value" type={isDate ? 'date' : isNumber ? 'number' : 'text'} defaultValue={display(entry.value)} />
        : <textarea required rows={5} name="value" defaultValue={display(entry.value)} />}
    </Field>
    <p className="muted small">Valor inicial <code>{display(entry.defaultValue)}</code></p>
    {feedback && (feedback.error ? <ErrorMessage>{feedback.message}</ErrorMessage> : <p role="status">{feedback.message}</p>)}
    <div className="form-actions">
      <button className="btn" type="button" disabled={busy || !entry.modified} onClick={() => void save(
        () => learningHubApi.resetConfig(session, entry.key), 'Valor inicial restaurado.',
      )}>Restaurar valor inicial</button>
      <button className="btn primary" disabled={busy}>Guardar parâmetro</button>
    </div>
  </form>
}

function Config({ session }: { session: ApiSession }) {
  const config = useLoad(signal => learningHubApi.config(session, signal))
  const [selected, setSelected] = useState('reference_date')
  const [changes, setChanges] = useState<Record<string, ConfigEntry>>({})
  const items = config.value?.map(entry => changes[entry.key] ?? entry)
  const entry = items?.find(item => item.key === selected) ?? items?.[0]
  return <>
    <PageTitle title="Regras" />
    <Card className="wizard">
      {entry && items ? <div className="stack">
        <Field label="Parâmetro"><select value={entry.key} onChange={event => setSelected(event.target.value)}>
          {items.map(item => <option value={item.key} key={item.key}>{item.key}{item.modified ? ' · alterado' : ''}</option>)}
        </select></Field>
        <ConfigEditor session={session} key={entry.key} entry={entry} changed={value => setChanges(previous => ({ ...previous, [value.key]: value }))} />
      </div> : items ? <Empty>Não há parâmetros disponíveis.</Empty> : <Loading {...config} />}
    </Card>
  </>
}

function AuditResults({ session, page, action, navigate }: {
  session: ApiSession; page: number; action: string; navigate: (page: number) => void;
}) {
  const results = useLoad(signal => learningHubApi.audit(session, page, action, signal))
  const [selected, setSelected] = useState<AuditEntry>()
  if (!results.value) return <Loading {...results} />
  const result = results.value
  return <>
    <Table headers={['Quando', 'Perfil', 'Ação', 'Alvo', 'Detalhes']} rows={result.items.map(entry => ({
      id: String(entry.auditId), cells: [
        <time dateTime={entry.occurredAt}>{date(entry.occurredAt)} {entry.occurredAt.slice(11, 16)} UTC</time>,
        entry.actorRole ? apiRoleName(entry.actorRole) : '—', entry.action,
        [entry.entityType, entry.entityId].filter(Boolean).join(' · '),
        <button className="text-btn" onClick={() => setSelected(entry)}>Ver detalhes</button>,
      ],
    }))} />
    {result.totalPages > 0 && <div className="form-actions">
      <button className="btn" disabled={page === 0} onClick={() => navigate(page - 1)}>Anterior</button>
      <span className="small muted">Página {page + 1} de {result.totalPages} · {result.totalElements} registos</span>
      <button className="btn" disabled={page + 1 >= result.totalPages} onClick={() => navigate(page + 1)}>Seguinte</button>
    </div>}
    {selected && <Overlay title={selected.action} onClose={() => setSelected(undefined)} drawer>
      <dl className="details">
        <dt>Autor</dt><dd>{selected.actorEmployeeId ?? '—'}</dd>
        <dt>Importação</dt><dd>{selected.importBatchId ?? '—'}</dd>
        <dt>Linha de origem</dt><dd>{selected.sourceRow ?? '—'}</dd>
        <dt>Antes</dt><dd><code>{display(selected.before)}</code></dd>
        <dt>Depois</dt><dd><code>{display(selected.after)}</code></dd>
        <dt>Detalhes</dt><dd><code>{display(selected.details)}</code></dd>
      </dl>
    </Overlay>}
  </>
}

function Audit({ session }: { session: ApiSession }) {
  const [filters, setFilters] = useState({ action: '', page: 0 })
  return <>
    <PageTitle title="Auditoria" />
    <Card>
      <form className="filter-card actions" onSubmit={event => {
        const field = formData(event)
        setFilters({ action: field('action'), page: 0 })
      }}>
        <Field label="Código da ação"><input name="action" type="search" /></Field>
        <button className="btn" type="submit">Filtrar</button>
      </form>
      <AuditResults key={JSON.stringify(filters)} session={session} {...filters} navigate={page => setFilters(value => ({ ...value, page }))} />
    </Card>
  </>
}

const views = { home: Home, team: Team, population: Population, profile: Account, movements: Movements, config: Config, audit: Audit }

export function BackendApp() {
  const users = useLoad(learningHubApi.sessions)
  const [selected, select] = useState('')
  const [page, navigate] = useState<Page>()
  const [assistantOpen, setAssistantOpen] = useState(false)
  const session = users.value?.find(user => sessionKey(user) === selected) ??
    users.value?.find(user => user.role === 'EMPLOYEE') ?? users.value?.[0]
  const navigationItems = session ? rolePages[session.role] : []
  const active = page && navigationItems.includes(page) ? page : navigationItems[0]
  const View = active ? views[active] : undefined
  const canUseAssistant = session && session.role !== 'FINANCE'

  return <>
  <WorkspaceShell
    title={active ? pages[active].label : 'Sessão'}
    profile={session && { name: session.fullName, caption: apiRoleName(session.role) }}
    navigation={close => navigationItems.map(id => <button key={id} type="button" aria-current={active === id ? 'page' : undefined}
      onClick={() => { navigate(id); close(); window.scrollTo({ top: 0 }) }}>
      <Icon name={pages[id].icon} size={19} />{pages[id].label}
    </button>)}
    footer={canUseAssistant && <button className="assistant-button" onClick={() => setAssistantOpen(true)}>
      <Icon name="spark" size={18} /> Assistente KLX <Icon name="arrow" size={16} />
    </button>}
    actions={session && <>
      <label className="role-picker"><span>Sessão de acesso</span>
        <select aria-label="Sessão de acesso" value={sessionKey(session)} onChange={event => {
          select(event.target.value)
          navigate(undefined)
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
