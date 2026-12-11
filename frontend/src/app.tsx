import { useEffect, useRef, useState, type ComponentType } from 'react'
import { Badge, date, ErrorMessage, Icon, type IconName } from './components/ui'
import { AppContext } from './data/context'
import { selectDemoSession } from './data/demo-sessions'
import { roleNames, type Command, type Gateway, type Provider, type Role, type ScopeFilter, type Session, type Snapshot } from './data/model'
import { Assistant } from './features/assistant'
import { Catalog } from './features/catalog'
import { Certifications } from './features/certifications'
import { EmployeeHome, EmployeePaths, EmployeePlatforms, MyTrainings } from './features/learning'
import { Audit, Ifcam, Imports, Notifications, Settings } from './features/operations'
import { Assignments, Executive, PeoplePage } from './features/organisation'
import { Approvals, MyRequests } from './features/requests'

interface Route { id: string; label: string; icon: IconName; view: ComponentType }
const route = (id: string, label: string, icon: IconName, view: ComponentType): Route => ({ id, label, icon, view })
const catalog = route('catalog', 'Catálogo', 'catalog', Catalog)
const assignments = route('assignments', 'Atribuir formação', 'plus', Assignments)
const approvals = route('approvals', 'Aprovações', 'file', Approvals)
const audit = route('audit', 'Auditoria', 'file', Audit)
const notifications = route('notifications', 'Notificações', 'bell', Notifications)
const routes: Record<Role, Route[]> = {
  Employee: [
    route('home', 'O meu painel', 'home', EmployeeHome), route('trainings', 'As minhas formações', 'book', MyTrainings),
    catalog, route('paths', 'Percursos', 'layers', EmployeePaths), route('requests', 'Os meus pedidos', 'file', MyRequests),
    route('certifications', 'Certificações', 'award', Certifications), route('platforms', 'Acesso a plataformas', 'key', EmployeePlatforms),
  ],
  Manager: [route('team', 'Risco da equipa', 'users', PeoplePage), assignments, catalog, approvals, audit],
  Training: [
    route('people', 'Compliance por BU', 'users', PeoplePage), route('executive', 'Dashboard executivo', 'chart', Executive),
    assignments, catalog, route('certifications', 'Validar certificações', 'award', Certifications), approvals,
    route('imports', 'Importações', 'upload', Imports), route('ifcam', 'Diretório IFCAM', 'sync', Ifcam),
    route('settings', 'Regras', 'settings', Settings), audit,
  ],
  Finance: [route('approvals', 'Pedidos pagos', 'file', Approvals)],
}

function routeHash(page: string, params: Record<string, string> = {}) {
  const query = new URLSearchParams(Object.entries(params).filter(([, value]) => value)).toString()
  return '#' + page + (query ? '?' + query : '')
}
const errorText = (error: unknown) => error instanceof Error ? error.message : 'Ocorreu um erro. Tente novamente.'

export function App({ api }: { api: Gateway }) {
  const [session, setSession] = useState<Session>()
  const [data, setData] = useState<Snapshot>()
  const [attempt, setAttempt] = useState(0)
  const [hash, setHash] = useState(window.location.hash)
  const [busy, setBusy] = useState(false)
  const lock = useRef(false)
  const [menu, setMenu] = useState(false)
  const [feedback, setFeedback] = useState<{ success: boolean; message: string }>()
  const [assistant, setAssistant] = useState<{ question?: string; scope?: ScopeFilter }>()
  const skipTarget = useRef<HTMLElement>(null)

  useEffect(() => {
    const onHash = () => { setHash(window.location.hash); setMenu(false); setFeedback(undefined) }
    window.addEventListener('hashchange', onHash)
    return () => window.removeEventListener('hashchange', onHash)
  }, [])

  useEffect(() => {
    if (session) return
    const controller = new AbortController()
    api.session(controller.signal).then(
      value => { if (!controller.signal.aborted) setSession(value) },
      error => { if (!controller.signal.aborted) setFeedback({ success: false, message: errorText(error) }) },
    )
    return () => controller.abort()
  }, [api, attempt, session])

  useEffect(() => {
    if (!session) return
    const controller = new AbortController()
    api.snapshot(session, controller.signal).then(
      value => { if (!controller.signal.aborted) setData(value) },
      error => { if (!controller.signal.aborted) setFeedback({ success: false, message: errorText(error) }) },
    )
    return () => controller.abort()
  }, [api, attempt, session])

  useEffect(() => {
    if (!feedback?.success) return
    const timer = window.setTimeout(() => setFeedback(undefined), 3500)
    return () => window.clearTimeout(timer)
  }, [feedback])

  function go(page: string, params?: Record<string, string>) {
    const next = routeHash(page, params)
    if (window.location.hash === next) return
    window.location.hash = next
    window.scrollTo({ top: 0 })
  }

  function switchRole(role: Role) {
    if (!api.demo || role === session?.role || lock.current) return
    setAssistant(undefined)
    setMenu(false)
    setFeedback(undefined)
    setData(undefined)
    setSession(selectDemoSession(role))
    go(routes[role][0].id)
  }

  if (!session || !data) return <div className="loading-screen">
    <div className="wordmark"><span>KLX</span><strong>Learning Hub</strong></div>
    {feedback ? <><ErrorMessage>{feedback.message}</ErrorMessage><button className="btn primary" onClick={() => {
      setFeedback(undefined); setAttempt(value => value + 1)
    }}>Tentar novamente</button></> : <p role="status">A carregar a sua sessão…</p>}
  </div>

  const scopedSession = session
  async function perform(task: () => Promise<void>, message?: string) {
    if (lock.current) return false
    lock.current = true
    setBusy(true)
    setFeedback(undefined)
    try {
      await task()
      if (message) setFeedback({ success: true, message })
      return true
    } catch (error) {
      setFeedback({ success: false, message: errorText(error) })
      return false
    } finally {
      lock.current = false
      setBusy(false)
    }
  }

  const run = (command: Command, message?: string) => perform(async () => setData(await api.command(scopedSession, command)), message)
  const upload = (provider: Provider, file: File) => perform(async () => setData(await api.importFile(scopedSession, provider, file)), 'Importação concluída.')
  async function download(kind: Parameters<Gateway['download']>[1], filename: string, runId?: string) {
    await perform(async () => {
      const file = await api.download(scopedSession, kind, runId)
      const url = URL.createObjectURL(file)
      const link = document.createElement('a')
      link.href = url
      link.download = filename
      document.body.append(link)
      link.click()
      link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    })
  }

  const [page, query] = hash.slice(1).split('?')
  const allowed = [...routes[session.role], notifications]
  const active = allowed.find(route => route.id === page) ?? allowed[0]
  const denied = page && !allowed.some(route => route.id === page)
  const params = new URLSearchParams(denied ? '' : query)
  const View = active.view
  const unread = data.notifications.filter(item => !item.read).length
  const initials = session.name.split(' ').slice(0, 2).map(word => word[0]).join('')
  const openAssistant = (question?: string, scope?: ScopeFilter) => { if (scopedSession.role !== 'Finance') setAssistant({ question, scope }) }

  return <AppContext.Provider value={{ api, data, session, busy, run, upload, download, go, params, openAssistant, error: feedback?.success === false ? feedback.message : undefined }}>
    <a className="skip" href="#content" onClick={event => { event.preventDefault(); skipTarget.current?.focus() }}>Saltar para o conteúdo</a>
    <div className="app-shell">
      <aside className={menu ? 'sidebar sidebar-open' : 'sidebar'} id="navigation">
        <div className="wordmark"><span>KLX</span><strong>Learning Hub</strong></div>
        <nav className="side-nav" aria-label="Navegação principal">
          {routes[session.role].map(route => <a key={route.id} href={routeHash(route.id)} aria-current={active.id === route.id && !denied ? 'page' : undefined}
            onClick={() => { setMenu(false); window.scrollTo({ top: 0 }) }}><Icon name={route.icon} size={19} />{route.label}
            {route.id === 'approvals' && data.requests.length > 0 && <span className="nav-count">{data.requests.length}</span>}
          </a>)}
        </nav>
        <div className="side-footer">
          {session.role !== 'Finance' && <button className="assistant-button" onClick={() => openAssistant()}><Icon name="spark" size={18} /> Assistente KLX <Icon name="arrow" size={16} /></button>}
          <div className="sidebar-profile"><span className="avatar">{initials}</span><div><strong>{session.name}</strong><small>{roleNames[session.role]}{api.demo && " · Sessão demo"}</small></div></div>
        </div>
      </aside>
      <div className="workspace">
        <header className="topbar">
          <div className="breadcrumb">
            <button type="button" aria-label={menu ? 'Fechar menu' : 'Abrir menu'} className="icon-btn menu-toggle" aria-expanded={menu} aria-controls="navigation" onClick={() => setMenu(!menu)}><Icon name="menu" /></button>
            <span className="crumb-home">Learning Hub</span><Icon name="chevron" size={14} /><strong>{denied ? 'Acesso indisponível' : active.label}</strong>
          </div>
          <div className="topbar-actions">
            <span className="reference"><Icon name="calendar" size={16} /><span>Referência <strong>{date(data.referenceDate)}</strong></span></span>
            {api.demo && <label className="role-picker"><span>Ver como <span className="demo-label">(demo)</span></span>
              <select aria-label="Ver como (demo)" disabled={busy} value={session.role} onChange={event => switchRole(event.target.value as Role)}>
                {Object.entries(roleNames).map(([role, name]) => <option key={role} value={role}>{name}</option>)}
              </select></label>}
            <a className="icon-btn bell" href={routeHash('notifications')} aria-label={unread ? `Notificações, ${unread} por ler` : 'Notificações'}
              aria-current={active.id === 'notifications' ? 'page' : undefined}><Icon name="bell" size={21} />{unread > 0 && <i />}</a>
          </div>
        </header>
        <main className="main" id="content" ref={skipTarget} tabIndex={-1}>
          {denied ? <><h1>Acesso indisponível</h1><p>Esta página não está disponível nesta sessão.</p>
            <button className="btn primary" onClick={() => go(allowed[0].id)}>Voltar ao painel</button></> : <View key={session.role + ':' + active.id} />}
        </main>
      </div>
    </div>
    {assistant && <Assistant initial={assistant.question} scope={assistant.scope} onClose={() => setAssistant(undefined)} />}
    {feedback && <div className={`toast ${feedback.success ? '' : 'toast-error'}`} role={feedback.success ? 'status' : 'alert'}>
      <Icon name={feedback.success ? 'check' : 'alert'} size={18} />{feedback.message}
      {!feedback.success && <button className="icon-btn" aria-label="Fechar mensagem" onClick={() => setFeedback(undefined)}><Icon name="x" size={16} /></button>}
    </div>}
  </AppContext.Provider>
}
