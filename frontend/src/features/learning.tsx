import { Badge, Card, date, Empty, ExternalLink, Icon, learningTypes, PageTitle, Progress, ProviderMark, Status, Table, Tile, trainingLabels } from '../components/ui'
import { useApp } from '../data/context'
import { providers, type Learning, type Person } from '../data/model'

export function TrainingList({ rows, canRemind = false }: { rows: Learning[]; canRemind?: boolean }) {
  const { run, busy } = useApp()
  if (!rows.length) return <Empty>Sem formações neste filtro.</Empty>
  return <div className="learning-list">{rows.map(row =>
    <article key={row.id} className="learning-row">
      <ProviderMark provider={row.provider} />
      <div className="learning-info">
        <h3>{row.title}</h3>
        <p>{learningTypes[row.type]} · {row.provider}{row.target && ` · Prazo ${date(row.target)}`}{row.type === 'Mandatory' && row.status && ` · ${trainingLabels[row.status]}`}</p>
        <div className="learning-progress"><Progress value={row.progress} label={`Progresso de ${row.title}`} /><span>{row.progress}%</span></div>
      </div>
      <div className="learning-action">
        {row.type === 'Mandatory' ? <Status value={row.compliance} /> : <Badge>{row.status ? trainingLabels[row.status] : 'Indisponível'}</Badge>}
        {canRemind && (row.compliance === 'At Risk' || row.compliance === 'Non-Compliant')
          ? <button className="btn small-btn" disabled={busy} onClick={() => void run({ type: 'remind', learningId: row.id }, 'Lembrete enviado.')}>Lembrar</button>
          : <ExternalLink url={row.url} />}
      </div>
    </article>)}</div>
}

export function PathsView({ personId }: { personId: string }) {
  const { data } = useApp()
  const paths = data.paths.filter(path => path.personId === personId)
  if (!paths.length) return <Card><Empty>Sem percursos atribuídos.</Empty></Card>
  return <div className="stack">{paths.map(path =>
    <Card key={path.id} title={path.title} action={<Badge>{path.progress === null ? 'N/A' : `${path.progress}%`}</Badge>}>
      {path.progress !== null && <Progress value={path.progress} label={`Progresso de ${path.title}`} />}
      {path.progress === null && !path.modules.some(module => module.mandatory) && <Empty>O percurso não tem módulos obrigatórios.</Empty>}
      <Table headers={['Módulo', 'Tipo', 'Estado', 'Evidência']} rows={path.modules.map(module => ({
        id: module.id, cells: [module.title, module.mandatory ? 'Obrigatório' : 'Opcional', trainingLabels[module.status], module.evidence],
      }))} />
    </Card>)}</div>
}

export function PlatformsView({ personId }: { personId: string }) {
  const { data } = useApp()
  return <div className="tile-grid three">{providers.map(provider => {
    const row = data.platforms.find(platform => platform.personId === personId && platform.provider === provider)
    return <Card key={provider} title={provider} action={<ProviderMark provider={provider} />}>
      <dl className="details">
        <dt>Atividade registada</dt><dd>{row ? row.associated ? 'Sim' : 'Não' : 'Indisponível'}</dd>
        <dt>Direito de acesso</dt><dd><Badge tone={row?.entitlement === 'Active' ? 'green' : 'neutral'}>
          {row?.entitlement === 'Active' ? 'Ativo' : row?.entitlement === 'Inactive' ? 'Inativo' : 'Desconhecido'}</Badge></dd>
      </dl>
    </Card>
  })}</div>
}

function Recommendations({ personId, readOnly = false }: { personId: string; readOnly?: boolean }) {
  const { data, run, busy } = useApp()
  const rows = data.learning.filter(row => row.personId === personId && row.type === 'Recommendation' && !row.accepted)
  const isActive = (courseId: string) => data.courses.some(course => course.id === courseId && course.active)
  const actionable = rows.filter(row => isActive(row.courseId))
  return <Card title="Recomendado para si" action={!readOnly && actionable.length > 1 &&
    <button className="btn small-btn" disabled={busy} onClick={() => void run({ type: 'accept', ids: actionable.map(row => row.id) }, 'Recomendações aceites.')}>Aceitar todas</button>}>
    {!rows.length && <Empty>Sem recomendações pendentes.</Empty>}
    {rows.map(row => <div className="recommendation" key={row.id}>
      <ProviderMark provider={row.provider} />
      <div><h3>{row.title}</h3><span className="small muted">{row.recommendedBy ?? row.provider}</span></div>
      {!readOnly && (isActive(row.courseId) ? <button className="btn small-btn" disabled={busy}
        onClick={() => void run({ type: 'accept', ids: [row.id] }, 'Recomendação aceite.')}>Aceitar</button> : <Badge>Curso inativo</Badge>)}
    </div>)}
  </Card>
}

export function EmployeeHome() {
  const { data, go, session } = useApp()
  const person = data.people.find(row => row.id === session.personId)
  const rows = data.learning.filter(row => row.personId === session.personId && row.type === 'Mandatory')
  const complete = rows.filter(row => row.status === 'Completed').length
  const pending = rows.filter(row => row.status !== 'Completed')
  const risk = rows.some(row => row.compliance === null) ? 'N/A' : rows.filter(row => row.compliance === 'At Risk').length
  const overdue = rows.some(row => row.compliance === null) ? 'N/A' : rows.filter(row => row.compliance === 'Non-Compliant').length
  const path = data.paths.find(row => row.personId === session.personId)
  return <>
    <PageTitle title={`Olá, ${session.name.split(' ')[0]}`} description="Acompanhe as suas formações, os próximos prazos e o seu progresso." />
    <div className="hero">
      <div className="hero-content">
        <div className="hero-label"><span><Icon name="award" size={18} /></span> O meu estado de compliance</div>
        <Status value={person?.compliance ?? null} />
        <p>{complete} de {rows.length} formações obrigatórias concluídas</p>
        <button className="btn hero-btn" onClick={() => go('trainings')}>Ver as minhas formações <Icon name="arrow" size={16} /></button>
      </div>
      <div className="hero-deadline"><Icon name="calendar" size={22} /><span>Próximo prazo</span><strong>{date(person?.nextDeadline ?? null)}</strong></div>
    </div>
    <div className="tile-grid three">
      <Tile label="Formações em atraso" value={overdue} icon="alert" tone="red" onClick={() => go('trainings', { filter: 'overdue' })} />
      <Tile label="Formações em risco" value={risk} icon="clock" tone="amber" onClick={() => go('trainings', { filter: 'risk' })} />
      <Tile label="Certificações validadas" value={data.certifications.filter(row => row.personId === session.personId && row.state === 'Validated').length}
        icon="award" onClick={() => go('certifications', { state: 'Validated' })} />
    </div>
    <div className="split dashboard-split">
      <Card title="Formações por concluir" action={<button className="text-btn" onClick={() => go('trainings', { filter: 'pending' })}>Ver todas <Icon name="arrow" size={15} /></button>}>
        <TrainingList rows={pending} />
      </Card>
      <div className="stack">
        <Recommendations personId={session.personId} />
        {path && <Card title="Percurso de aprendizagem">
          <div className="path-summary"><div><h3>{path.title}</h3><p className="muted small">Progresso nos módulos obrigatórios</p></div><strong>{path.progress === null ? 'N/A' : `${path.progress}%`}</strong></div>
          {path.progress !== null && <Progress value={path.progress} label={path.title} />}
          <button className="text-btn spaced" onClick={() => go('paths')}>Ver percurso <Icon name="arrow" size={15} /></button>
        </Card>}
      </div>
    </div>
  </>
}

const filters = [
  ['all', 'Todas'], ['pending', 'Por concluir'], ['completed', 'Concluídas'],
  ['risk', 'Em risco'], ['overdue', 'Em atraso'], ['history', 'Voluntárias e aceites'],
]
export function MyTrainings() {
  const { data, session, go, params } = useApp()
  const filter = params.get('filter') ?? 'all'
  const rows = data.learning.filter(row => row.personId === session.personId && (row.type !== 'Recommendation' || row.accepted))
    .filter(row => {
      if (filter === 'pending') return row.status !== 'Completed'
      if (filter === 'completed') return row.status === 'Completed'
      if (filter === 'risk') return row.compliance === 'At Risk'
      if (filter === 'overdue') return row.compliance === 'Non-Compliant'
      if (filter === 'history') return row.type !== 'Mandatory'
      return true
    })
  return <>
    <PageTitle title="As minhas formações" description="Consulte as suas obrigações, inscrições voluntárias e recomendações aceites." />
    <Card>
      <div className="chips" aria-label="Filtros de formações">{filters.map(([id, label]) =>
        <button className="chip" key={id} aria-pressed={filter === id} onClick={() => go('trainings', { filter: id })}>{label}</button>)}</div>
      <TrainingList rows={rows} />
    </Card>
  </>
}

export function EmployeePaths() {
  const { session } = useApp()
  return <><PageTitle title="Percursos de aprendizagem" /><PathsView personId={session.personId} /></>
}

export function EmployeePlatforms() {
  const { session } = useApp()
  return <><PageTitle title="Acesso a plataformas" description="Consulte a atividade registada e o direito de acesso em cada fornecedor." /><PlatformsView personId={session.personId} /></>
}

export function Profile({ person, canRemind }: { person: Person; canRemind: boolean }) {
  const { data } = useApp()
  const certifications = data.certifications.filter(row => row.personId === person.id)
  return <div className="stack">
    <Card>
      <div className="card-heading"><h2>{person.name}</h2><Status value={person.compliance} /></div>
      <p className="muted">{person.company} · {person.bu ?? 'Unknown'} · {person.department} · {person.job}</p>
    </Card>
    <Card title="Formações e histórico"><TrainingList rows={data.learning.filter(row => row.personId === person.id &&
      (row.type !== 'Recommendation' || row.accepted))} canRemind={canRemind} /></Card>
    <Recommendations personId={person.id} readOnly />
    <Card title="Certificações">
      <Table headers={['Certificação', 'Expira', 'Estado']} rows={certifications.map(item => ({
        id: item.id, cells: [item.name, date(item.expiry), item.compliance ? <Status value={item.compliance} /> :
          { Pending: 'Pendente', Validated: 'Validada', Rejected: 'Rejeitada' }[item.state]],
      }))} />
    </Card>
    <PathsView personId={person.id} />
    <PlatformsView personId={person.id} />
  </div>
}
