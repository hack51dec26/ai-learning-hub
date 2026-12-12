import { useState } from 'react'
import { Badge, Card, count, date, Empty, ExternalLink, Field, formData, Icon, PageTitle, ProviderMark, Truncate } from '../components/ui'
import { learningHubApi } from '../data/gateway'
import { dayHint, Feedback, labelOf, Loading, Pagination, relativeDays, type SessionProps, useAction, useLoad } from './api-view'
import { DataTable, StatusTabs, tableOptions } from '../components/data-table'
import { routeHref, useFilters } from '../data/navigation'
import { ApiStatus, attentionOf, urgency } from './status'
import { providerNames } from './live-catalog'

const explore = <a className="btn small-btn" href={routeHref('catalog')}>Explorar o catálogo</a>

export function LiveLearning({ session }: SessionProps) {
  const overview = useLoad(signal => learningHubApi.dashboard(session, signal))
  const assignments = useLoad(signal => learningHubApi.assignments(session, signal))
  const params = useFilters()
  const historyPage = Math.max(0, Number(params.get('historico')) || 0)
  const history = useLoad(signal => learningHubApi.activity(session, historyPage, signal), historyPage)
  const action = useAction()
  const recommendations = assignments.value?.filter(row => row.type === 'RECOMMENDATION' && !row.acceptedAt)
  const optional = assignments.value?.filter(row => row.type !== 'MANDATORY' && (row.type !== 'RECOMMENDATION' || row.acceptedAt))
  const tab = params.get('estado') || 'todas'
  const obligations = overview.value?.compliance.obligations.filter(row => row.courseId) ?? []
  const matches = (row: typeof obligations[number], state: string) => {
    if (state === 'atraso') return row.compliance === 'NON_COMPLIANT'
    if (state === 'vencer') return row.compliance === 'AT_RISK'
    if (state === 'em-dia') return row.compliance === 'COMPLIANT' && row.trainingStatus !== 'COMPLETED'
    if (state === 'concluidas') return row.trainingStatus === 'COMPLETED'
    return true
  }
  const accept = (id?: string) => void action.run(async () => {
    await learningHubApi.accept(session, id)
    assignments.retry()
    overview.retry()
    return id ? 'Recomendação aceite.' : 'Recomendações aceites.'
  })

  return <div className="stack">
    <PageTitle title="As minhas formações" />
    <Card title="Obrigações" action={overview.value && <ApiStatus value={overview.value.compliance.status} />}>
      {overview.value ? <>
        <StatusTabs label="Estado das formações" value={tab} options={[
          { value: 'atraso', label: 'Em atraso', attention: 'overdue' as const },
          { value: 'vencer', label: 'A vencer', attention: 'at-risk' as const },
          { value: 'em-dia', label: 'Em dia' }, { value: 'concluidas', label: 'Concluídas' }, { value: 'todas', label: 'Todas' },
        ].map(option => ({ ...option, count: obligations.filter(row => matches(row, option.value)).length }))}
          onChange={value => params.set({ estado: value, 'obrigacoes.pagina': null })} />
        <DataTable scope="obrigacoes" label="Obrigações" rows={obligations.filter(row => matches(row, tab))} rowId={row => String(row.courseId)}
          rowAttention={row => attentionOf(row.compliance)}
          search={row => row.title} dateValue={row => row.targetDate}
          defaultSort={(a, b) => urgency(a.compliance) - urgency(b.compliance) || (a.targetDate ?? 'z').localeCompare(b.targetDate ?? 'z')}
          emptyState={{ message: 'Não há formações obrigatórias neste estado.', action: explore }}
          columns={[
            { key: 'formacao', label: 'Formação', sort: row => row.title, cell: row => <Truncate>{row.title}</Truncate> },
            { key: 'prazo', label: 'Prazo', sort: row => row.targetDate, cell: row => date(row.targetDate) },
            { key: 'estado', label: 'Estado', sort: row => urgency(row.compliance), cell: row =>
              <ApiStatus value={row.compliance} hint={labelOf(row.trainingStatus)} /> },
            { key: 'acao', label: 'Ação', cell: row => {
              const url = row.courseId && overview.value?.courseUrls?.[row.courseId]
              return url ? <ExternalLink url={url} /> : null
            } },
          ]} />
      </> : <Loading {...overview} />}
    </Card>
    <Card title="Recomendações" action={recommendations && recommendations.length > 1 &&
      <button className="btn small-btn" disabled={action.busy} onClick={() => accept()}>Aceitar todas</button>}>
      <Feedback value={action.feedback} />
      {recommendations ? <DataTable scope="recomendacoes" label="Recomendações" rows={recommendations} rowId={row => row.assignmentId}
        search={row => row.courseTitle} emptyState={{ message: 'Não há recomendações por aceitar.', action: explore }}
        columns={[
          { key: 'formacao', label: 'Formação', sort: row => row.courseTitle, cell: row => <Truncate>{row.courseTitle}</Truncate> },
          { key: 'data', label: 'Data', sort: row => row.assignedDate, cell: row => date(row.assignedDate) },
          { key: 'acao', label: 'Ação', cell: row => <button className="btn small-btn" disabled={action.busy} onClick={() => accept(row.assignmentId)}>Aceitar</button> },
        ]} /> : <Loading {...assignments} />}
    </Card>
    <Card title="Inscrições e recomendações aceites">
      {optional ? <DataTable scope="inscricoes" label="Inscrições" rows={optional} rowId={row => row.assignmentId} search={row => row.courseTitle}
        emptyState={{ message: 'Ainda não há inscrições ou recomendações aceites.', action: explore }}
        columns={[
          { key: 'formacao', label: 'Formação', sort: row => row.courseTitle, cell: row => <Truncate>{row.courseTitle}</Truncate> },
          { key: 'tipo', label: 'Tipo', sort: row => row.type, cell: row => labelOf(row.type) },
          { key: 'data', label: 'Data', sort: row => row.assignedDate, cell: row => date(row.assignedDate) },
        ]} /> : <Loading {...assignments} />}
    </Card>
    <Card title="Histórico de atividade">
      {history.value ? <>
        <DataTable scope="atividade" label="Histórico de atividade" rows={history.value.items} rowId={row => String(row.activityId)}
          search={row => [row.contentName, labelOf(row.source)].filter(Boolean).join(' ')}
          emptyState={{ message: 'Não há atividade registada neste período.', action: explore }}
          columns={[
            { key: 'conteudo', label: 'Conteúdo', sort: row => row.contentName, cell: row => <Truncate>{row.contentName ?? 'Formação'}</Truncate> },
            { key: 'origem', label: 'Origem', sort: row => row.source, cell: row => labelOf(row.source) },
            { key: 'data', label: 'Data', sort: row => row.activityDate, cell: row => date(row.activityDate) },
            { key: 'progresso', label: 'Progresso', sort: row => row.progressPercent, cell: row => row.progressPercent === null ? '—' : `${row.progressPercent}%` },
            { key: 'horas', label: 'Horas observadas', sort: row => row.observedHours, cell: row => row.observedHours },
          ]} />
        <Pagination result={history.value} change={page => params.set({ historico: String(page) })} />
      </> : <Loading {...history} />}
    </Card>
  </div>
}

export function LivePlatforms({ session }: SessionProps) {
  const result = useLoad(signal => learningHubApi.platformAccess(session, signal))
  return <>
    <PageTitle title="Acesso a plataformas" description="Consulte a associação por atividade e o direito de acesso em cada fornecedor." />
    {!result.value ? <Card><Loading {...result} /></Card> : result.value.length ? <div className="tile-grid three">
      {result.value.map(row => <Card title={providerNames[row.provider]} key={row.provider} action={<ProviderMark provider={providerNames[row.provider]} />}>
        <dl className="details">
          <dt>Atividade registada</dt><dd>{row.association.evidenced ? 'Sim' : 'Não'}</dd>
          <dt>Registos</dt><dd>{count(row.association.activityRecords)}</dd>
          <dt>Última atividade</dt><dd>{date(row.association.lastActivityDate)}</dd>
          <dt>Direito de acesso</dt><dd><ApiStatus value={row.entitlement.state} /></dd>
        </dl>
      </Card>)}
    </div> : <Card><Empty>Não há plataformas a apresentar.</Empty></Card>}
  </>
}

export function LivePaths({ session }: SessionProps) {
  const paths = useLoad(signal => learningHubApi.paths(session, signal))
  return <>
    <PageTitle title="Percursos de aprendizagem" />
    {!paths.value ? <Card><Loading {...paths} /></Card> : paths.value.length ? <div className="stack">{paths.value.map(path =>
      <Card key={path.pathAssignmentId} title={path.pathName} action={<Badge>{path.display}</Badge>}>
        <p className="muted small">{path.mandatoryCompleted} de {path.mandatoryTotal} módulos obrigatórios concluídos</p>
        <DataTable scope={`percurso-${path.pathAssignmentId}`} label={path.pathName} rows={path.modules} rowId={row => row.moduleId}
          emptyState={{ message: 'Este percurso ainda não tem módulos.', action: explore }}
          columns={[
            { key: 'modulo', label: 'Módulo', sort: row => row.courseTitle, cell: row => <Truncate>{row.courseTitle}</Truncate> },
            { key: 'tipo', label: 'Tipo', cell: row => row.mandatory ? 'Obrigatório' : 'Opcional' },
            { key: 'estado', label: 'Estado', sort: row => row.status, cell: row => <ApiStatus value={row.status} /> },
          ]} />
      </Card>)}</div> : <Card><Empty>Não há percursos atribuídos.</Empty></Card>}
  </>
}

export function LiveAssignments({ session }: SessionProps) {
  const manager = session.role === 'MANAGER'
  const [search, setSearch] = useState('')
  const [selected, setSelected] = useState<string>()
  const [pickerSearch, setPickerSearch] = useState('')
  const [personIds, setPersonIds] = useState<number[]>([])
  const [deadline, setDeadline] = useState('')
  const [type, setType] = useState<'MANDATORY' | 'RECOMMENDATION'>('MANDATORY')
  const [result, setResult] = useState<{ created: number; skipped: { employeeId: number; reason: string }[] }>()
  const courses = useLoad(signal => learningHubApi.courses(session, { q: search, active: true, page: 0 }, signal), search)
  const recipients = useLoad(async signal => manager
    ? { reports: await learningHubApi.reports(session, false, signal), businessUnits: [] }
    : { reports: [], businessUnits: (await learningHubApi.population(session, signal)).byBusinessUnit })
  const action = useAction()
  const selectedCourse = courses.value?.items.find(course => course.courseId === selected)
  const people = recipients.value?.reports ?? []
  const matchingPeople = people.filter(person => person.fullName.toLocaleLowerCase('pt-PT').includes(pickerSearch.toLocaleLowerCase('pt-PT')))
  return <>
    <PageTitle title="Atribuir formação" description="Pesquise uma formação e selecione os colaboradores." />
    <Card className="wizard">
      <form className="form" onSubmit={event => {
        const field = formData(event)
        setSelected(undefined)
        setSearch(field('q'))
      }}>
        <Field label="Pesquisar formação"><input type="search" name="q" /></Field>
        <div className="form-actions"><button className="btn">Pesquisar</button></div>
      </form>
      {courses.value ? <div className="spaced">
        {courses.value.items.length > 0 ? <Field label="Formação">
          <select value={selected ?? ''} onChange={event => setSelected(event.target.value)}>
            <option value="">Selecione</option>{courses.value.items.map(course => <option key={course.courseId} value={course.courseId}>{course.title}</option>)}
          </select>
        </Field> : <Empty>A pesquisa não devolveu formações.</Empty>}
      </div> : <Loading {...courses} />}
      <form className="form spaced" onSubmit={event => {
        const field = formData(event)
        if (!selected) return
        void action.run(async () => {
          const values = manager ? personIds.map(String) : field('people').split(/[\s,]+/).filter(Boolean)
          const ids = [...new Set(values.map(Number))]
          const businessUnit = manager ? undefined : field('businessUnit') || undefined
          if ((!ids.length && !businessUnit) || ids.some(id => !Number.isSafeInteger(id) || id < 1)) {
            throw new Error('Selecione colaboradores ou uma Business Unit.')
          }
          const response = await learningHubApi.assign(session, { courseId: selected, type, targetDate: type === 'MANDATORY' ? deadline : null, employeeIds: ids, businessUnit })
          setResult({ created: response.created.length, skipped: response.skipped })
        })
      }}>
        {!recipients.value ? <Loading {...recipients} /> : manager
          ? <div className="stack">
            <Field label="Pesquisar subordinados"><input type="search" value={pickerSearch} onChange={event => setPickerSearch(event.target.value)} /></Field>
            <div className="actions"><button type="button" className="btn small-btn"
              disabled={!matchingPeople.length} onClick={() => setPersonIds(items => [...new Set([...items, ...matchingPeople.map(person => person.employeeId)])])}>
              Selecionar todos ({count(matchingPeople.length)})
            </button>{!!personIds.length && <button type="button" className="text-btn" onClick={() => setPersonIds([])}>Limpar seleção</button>}</div>
            <fieldset className="people-picker"><legend>Subordinados diretos ativos</legend>
              {matchingPeople.map(person => <label key={person.employeeId} className="check"><input type="checkbox" checked={personIds.includes(person.employeeId)}
                onChange={event => setPersonIds(items => event.target.checked ? [...items, person.employeeId] : items.filter(id => id !== person.employeeId))} />
                {person.fullName}<span className="muted small">{person.businessUnit}</span></label>)}
              {!matchingPeople.length && <Empty>Nenhum colaborador corresponde à pesquisa.</Empty>}
            </fieldset>
          </div>
          : <>
            <Field label="Business Unit"><select name="businessUnit"><option value="">Seleção individual</option>
              {recipients.value.businessUnits.map(unit => <option key={unit.businessUnit} value={unit.businessUnit}>{unit.businessUnit} · {count(unit.total)} pessoas</option>)}
            </select></Field>
            <Field label="Identificadores individuais, separados por vírgula"><input name="people" placeholder="Ex.: 2, 15, 23" /></Field>
          </>}
        {manager && <Field label="Tipo de atribuição"><select value={type} onChange={event => setType(event.target.value as typeof type)}>
          <option value="MANDATORY">Obrigatória</option><option value="RECOMMENDATION">Recomendação</option>
        </select></Field>}
        {type === 'MANDATORY' && <Field label="Prazo"><input name="targetDate" required type="date" value={deadline} onChange={event => setDeadline(event.target.value)} /></Field>}
        {selectedCourse && <p className="queue-summary" role="status">Atribuir {selectedCourse.title}{manager ? ` a ${count(personIds.length)} pessoas` : ''}
          {' · '}{labelOf(type)}{type === 'MANDATORY' && deadline ? ` · prazo ${date(deadline)}` : ''}</p>}
        <Feedback value={action.feedback} />
        <div className="form-actions"><button className="btn primary" disabled={!selected || !recipients.value || action.busy || manager && !personIds.length}><Icon name="plus" size={16} /> Atribuir</button></div>
      </form>
      {result && <div className="spaced" role="status">
        <p>{result.created} atribuições criadas · {result.skipped.length} ignoradas.</p>
        {!!result.skipped.length && <DataTable scope="ignoradas" label="Atribuições ignoradas" rows={result.skipped}
          rowId={row => String(row.employeeId)} columns={[
            { key: 'id', label: 'Colaborador', cell: row => row.employeeId },
            { key: 'motivo', label: 'Motivo', cell: row => row.reason === 'ALREADY_ASSIGNED' ? 'Formação já atribuída' : 'Já existe um registo para esta formação' },
          ]} />}
      </div>}
    </Card>
  </>
}
