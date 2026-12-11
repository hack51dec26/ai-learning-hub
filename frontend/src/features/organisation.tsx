import { useEffect, useState } from 'react'
import { Card, date, Empty, ErrorMessage, Field, Icon, metricValue, Overlay, PageTitle, Status, Table, Tile } from '../components/ui'
import { useApp } from '../data/context'
import { emptyScope, type Dashboard, type Evidence, type Person, type ScopeFilter } from '../data/model'
import { prompts } from '../data/prompts'
import { Profile } from './learning'

function useDashboard(scope: ScopeFilter) {
  const { api, data, session } = useApp()
  const [result, setResult] = useState<{ value?: Dashboard; error?: string }>()
  const { company, bu, kind, personId } = scope
  useEffect(() => {
    const controller = new AbortController()
    setResult(undefined)
    api.dashboard(session, { company, bu, kind, personId }, controller.signal).then(
      value => { if (!controller.signal.aborted) setResult({ value }) },
      error => { if (!controller.signal.aborted) setResult({ error: error.message }) },
    )
    return () => controller.abort()
  }, [api, data, session, company, bu, kind, personId])
  return result
}

function scopeOf(params: URLSearchParams): ScopeFilter {
  return { company: params.get('company') ?? '', bu: params.get('bu') ?? '', kind: params.get('kind') ?? '', personId: params.get('personId') ?? '' }
}

function matches(person: Person, scope: ScopeFilter) {
  return (!scope.company || person.company === scope.company) && (!scope.bu || (person.bu ?? 'Unknown') === scope.bu) &&
    (!scope.kind || person.kind === scope.kind) && (!scope.personId || person.id === scope.personId)
}

function ScopeFields({ scope, change, people }: { scope: ScopeFilter; change: (scope: ScopeFilter) => void; people: Person[] }) {
  const companies = [...new Set(people.map(person => person.company))].sort()
  const inCompany = people.filter(person => !scope.company || person.company === scope.company)
  const bus = [...new Set(inCompany.map(person => person.bu ?? 'Unknown'))].sort()
  const options = people.filter(person => matches(person, { ...scope, personId: '' }))
  return <Card className="filter-card">
    <div className="fields filters">
      <Field label="Empresa"><select value={scope.company} onChange={event => change({ ...scope, company: event.target.value, bu: '', personId: '' })}>
        <option value="">Todas</option>{companies.map(company => <option key={company}>{company}</option>)}
      </select></Field>
      <Field label="Business Unit"><select value={scope.bu} onChange={event => change({ ...scope, bu: event.target.value, personId: '' })}>
        <option value="">Todas</option>{bus.map(bu => <option key={bu}>{bu}</option>)}
      </select></Field>
      <Field label="População"><select value={scope.kind} onChange={event => change({ ...scope, kind: event.target.value, personId: '' })}>
        <option value="">Todas</option><option value="Internal">Internos</option><option value="External">Externos</option>
      </select></Field>
      <Field label="Colaborador"><select value={scope.personId} onChange={event => change({ ...scope, personId: event.target.value })}>
        <option value="">Todos</option>{options.map(person => <option value={person.id} key={person.id}>{person.name}</option>)}
      </select></Field>
    </div>
  </Card>
}

function PeopleTable({ people, open }: { people: Person[]; open: (id: string) => void }) {
  const { data } = useApp()
  return <Table headers={['Colaborador', 'Business Unit', 'Equipa', 'Obrigatórias concluídas', 'Próximo prazo', 'Compliance']} rows={people.map(person => {
    const rows = data.learning.filter(row => row.personId === person.id && row.type === 'Mandatory')
    return { id: person.id, cells: [
      <button className="text-btn" onClick={() => open(person.id)}>{person.name} <Icon name="chevron" size={14} /></button>,
      person.bu ?? 'Unknown', person.department, `${rows.filter(row => row.status === 'Completed').length}/${rows.length}`,
      date(person.nextDeadline), <Status value={person.compliance} />,
    ] }
  })} />
}

export function PeoplePage() {
  const { data, go, params, session } = useApp()
  const manager = session.role === 'Manager'
  const page = manager ? 'team' : 'people'
  const scope = manager ? emptyScope : scopeOf(params)
  const dashboard = useDashboard(scope)
  const personId = params.get('person')
  const person = data.people.find(row => row.id === personId)
  const filter = params.get('filter')
  const selected = data.people.filter(row => matches(row, scope) &&
    (filter !== 'risk' || row.compliance === 'At Risk') &&
    (filter !== 'overdue' || row.compliance === 'Non-Compliant') &&
    (filter !== 'deadlines' || row.nextDeadline))
  const compliance = dashboard?.value?.metrics.find(metric => metric.id === 'compliance')
  const goFilter = (id: string) => go(page, id ? { filter: id } : {})
  const available = data.people.every(person => person.compliance)
  if (personId) return <>
    <PageTitle title="Perfil de aprendizagem" actions={<button className="btn" onClick={() => go(page, { ...scope, ...(filter ? { filter } : {}) })}>Voltar à lista</button>} />
    {person ? <Profile person={person} canRemind={manager} /> : <Card><ErrorMessage>Acesso negado ou perfil indisponível nesta sessão.</ErrorMessage></Card>}
  </>
  return <>
    <PageTitle title={manager ? 'Risco da equipa' : 'Compliance por Business Unit'} description={manager ? 'Acompanhe prazos e riscos dos seus colaboradores diretos.' : 'Explore a população por empresa, Business Unit e colaborador.'}
      actions={<button className="btn primary" onClick={() => go('assignments')}><Icon name="plus" size={16} /> Atribuir formação</button>} />
    {manager ? <>
      <div className="tile-grid four">
        <Tile label="Taxa de compliance de colaboradores" value={compliance ? metricValue(compliance) : 'N/A'} detail={compliance?.detail} icon="chart" onClick={() => goFilter('')} />
        <Tile label="Colaboradores em risco" value={available ? data.people.filter(row => row.compliance === 'At Risk').length : 'N/A'} icon="clock" tone="amber" onClick={() => goFilter('risk')} />
        <Tile label="Colaboradores em atraso" value={available ? data.people.filter(row => row.compliance === 'Non-Compliant').length : 'N/A'} icon="alert" tone="red" onClick={() => goFilter('overdue')} />
        <Tile label="Colaboradores com prazo próximo" value={available ? data.people.filter(row => row.nextDeadline).length : 'N/A'} icon="calendar" onClick={() => goFilter('deadlines')} />
      </div>
      {dashboard?.error && <ErrorMessage>{dashboard.error}</ErrorMessage>}
    </> : <>
      <ScopeFields scope={scope} change={value => go(page, { ...value })} people={data.people} />
      {dashboard?.error && <ErrorMessage>{dashboard.error}</ErrorMessage>}
      <Card className="filter-card" title="Taxa de compliance de colaboradores por BU">
        {dashboard?.value ? <Table headers={['Business Unit', 'Em dia ou em risco', 'Elegíveis', 'Taxa']} rows={dashboard.value.byBu.filter(row => !scope.bu || row.id === scope.bu).map(row => ({
          id: row.id, cells: [<button className="text-btn" onClick={() => go(page, { ...scope, bu: row.id, personId: '' })}>{row.name}</button>,
            row.numerator, row.denominator, metricValue({ format: 'percent', value: row.rate })],
        }))} /> : <Empty>{dashboard?.error ? 'Indicadores indisponíveis.' : 'A carregar indicadores…'}</Empty>}
      </Card>
    </>}
    <Card title={manager ? 'Colaboradores diretos' : 'Colaboradores'} action={manager &&
      <div className="chips">{[['', 'Todos'], ['risk', 'Em risco'], ['overdue', 'Em atraso'], ['deadlines', 'Com prazo próximo']].map(([value, label]) =>
        <button key={value} className="chip" aria-pressed={(filter ?? '') === value} onClick={() => goFilter(value)}>{label}</button>)}</div>}>
      <PeopleTable people={selected} open={id => go(page, { ...scope, person: id, filter: filter ?? '' })} />
    </Card>
  </>
}

function MetricEvidence({ id, label, scope, close }: { id: string; label: string; scope: ScopeFilter; close: () => void }) {
  const { api, session } = useApp()
  const [result, setResult] = useState<{ value?: Evidence; error?: string }>()
  useEffect(() => {
    let active = true
    api.evidence(session, scope, id).then(
      value => { if (active) setResult({ value }) },
      error => { if (active) setResult({ error: error.message }) },
    )
    return () => { active = false }
  }, [api, id, scope, session])
  return <Overlay title={label} onClose={close} drawer>
    {result?.error && <ErrorMessage>{result.error}</ErrorMessage>}
    {result?.value ? <Table headers={result.value.columns.map(column => column.label)} rows={result.value.rows.map(row => ({
      id: row.id, cells: result.value!.columns.map(column => row.values[column.key]),
    }))} empty="Sem registos disponíveis para este indicador e âmbito." /> : !result?.error && <Empty>A carregar registos…</Empty>}
  </Overlay>
}

export function Executive() {
  const { data, params, go, openAssistant } = useApp()
  const scope = scopeOf(params)
  const result = useDashboard(scope)
  const [detail, setDetail] = useState<{ id: string; label: string; scope: ScopeFilter }>()
  return <>
    <PageTitle title="Dashboard executivo" description="Indicadores de formação, participação e compliance no período disponível."
      actions={<button className="btn" onClick={() => openAssistant(prompts.Training[3], scope)}><Icon name="spark" size={17} /> Explicar indicadores</button>} />
    <ScopeFields scope={scope} change={value => go('executive', { ...value })} people={data.people} />
    {result?.error && <ErrorMessage>{result.error}</ErrorMessage>}
    {!result && <Card><Empty>A carregar indicadores…</Empty></Card>}
    {result?.value && <>
      <p className="muted small">{result.value.coverage}</p>
      <div className="tile-grid three">{result.value.metrics.map(metric => <Tile key={metric.id} icon="chart" label={metric.label}
        value={metricValue(metric)} detail={metric.detail} onClick={() => setDetail({ id: metric.id, label: metric.label, scope })} />)}</div>
      <Card title="Taxa de compliance de colaboradores por BU">
        <Table headers={['Business Unit', 'Numerador', 'Denominador', 'Taxa']} rows={result.value.byBu.map(row => ({
          id: row.id, cells: [<button className="text-btn" onClick={() => setDetail({ id: 'compliance', label: `Compliance · ${row.name}`, scope: { ...scope, bu: row.id } })}>{row.name}</button>,
            row.numerator, row.denominator, metricValue({ format: 'percent', value: row.rate })],
        }))} />
      </Card>
    </>}
    {detail && <MetricEvidence {...detail} close={() => setDetail(undefined)} />}
  </>
}

export function Assignments() {
  const { data, session, params, busy, run } = useApp()
  const [step, setStep] = useState(1)
  const [selection, setSelection] = useState<string[]>([])
  const [group, setGroup] = useState('')
  const [kind, setKind] = useState<'Mandatory' | 'Recommendation'>('Mandatory')
  const [courseId, setCourseId] = useState(params.get('course') ?? '')
  const [target, setTarget] = useState('')
  const courses = data.courses.filter(course => course.active)
  const course = courses.find(row => row.id === courseId)
  const people = data.people.filter(person => selection.includes(person.id))
  const groups = [
    { label: 'Business Unit', get: (person: Person) => person.bu ?? 'Unknown' },
    { label: 'Departamento', get: (person: Person) => person.department },
    { label: 'Função', get: (person: Person) => person.job },
  ]
  function selectGroup(value: string) {
    setGroup(value)
    if (!value) return
    const [index, label] = value.split('|')
    setSelection(data.people.filter(person => groups[Number(index)].get(person) === label).map(person => person.id))
  }

  return <>
    <PageTitle title="Atribuir formação" description={session.role === 'Manager' ? 'Atribua formações obrigatórias ou recomende cursos à sua equipa.' : 'Atribua uma formação obrigatória a colaboradores ou grupos.'} />
    <Card className="wizard">
      <ol className="steps">{['Pessoas', 'Curso e prazo', 'Revisão'].map((label, index) =>
        <li key={label} aria-current={step === index + 1 ? 'step' : undefined}><span>{index + 1}</span> {label}</li>)}</ol>
      <form className="form" onSubmit={async event => {
        event.preventDefault()
        if (step < 3) { setStep(step + 1); return }
        if (await run({ type: 'assign', personIds: people.map(person => person.id), courseId, kind, target: kind === 'Mandatory' ? target : null },
          kind === 'Mandatory' ? 'Atribuição registada.' : 'Recomendação enviada.')) {
          setStep(1); setSelection([]); setGroup('')
        }
      }}>
        {step === 1 && <>
          {session.role === 'Training' && <Field label="Selecionar um grupo"><select value={group} onChange={event => selectGroup(event.target.value)}><option value="">Selecionar individualmente</option>
            {groups.map((item, index) => <optgroup key={item.label} label={item.label}>{[...new Set(data.people.map(item.get))].sort().map(label =>
              <option key={label} value={`${index}|${label}`}>{label}</option>)}</optgroup>)}</select></Field>}
          <fieldset className="selection"><legend>Colaboradores</legend>
            {data.people.map(person => <label key={person.id} className="check"><input type="checkbox" checked={selection.includes(person.id)} onChange={event => {
              setGroup('')
              setSelection(value => event.target.checked ? [...value, person.id] : value.filter(id => id !== person.id))
            }} /> <span>{person.name} <small className="muted">· {person.bu ?? 'Unknown'} · {person.department}</small></span></label>)}
          </fieldset>
        </>}
        {step === 2 && <>
          <Field label="Formação"><select required value={courseId} onChange={event => setCourseId(event.target.value)}>
            <option value="">Selecione uma formação ativa</option>{courses.map(row => <option key={row.id} value={row.id}>{row.title}</option>)}
          </select></Field>
          {session.role === 'Manager' && <Field label="Tipo"><select value={kind} onChange={event => setKind(event.target.value as typeof kind)}>
            <option value="Mandatory">Obrigatória</option><option value="Recommendation">Recomendação</option>
          </select></Field>}
          {kind === 'Mandatory' && <Field label="Prazo"><input required type="date" value={target} onChange={event => setTarget(event.target.value)} /></Field>}
        </>}
        {step === 3 && <dl className="details">
          <dt>Pessoas</dt><dd>{people.map(row => row.name).join(', ')}</dd><dt>Formação</dt><dd>{course?.title}</dd>
          <dt>Tipo</dt><dd>{kind === 'Mandatory' ? 'Obrigatória' : 'Recomendação'}</dd>
          {kind === 'Mandatory' && <><dt>Prazo</dt><dd>{date(target)}</dd></>}
        </dl>}
        <div className="form-actions">
          {step > 1 && <button className="btn" type="button" onClick={() => setStep(step - 1)}>Voltar</button>}
          <button className="btn primary" disabled={busy || !people.length || (step === 3 && !course)}>{step < 3 ? 'Continuar' : kind === 'Mandatory' ? 'Atribuir formação' : 'Enviar recomendação'}</button>
        </div>
      </form>
    </Card>
  </>
}
