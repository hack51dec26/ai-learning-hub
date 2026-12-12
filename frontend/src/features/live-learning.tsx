import { useState } from 'react'
import { Badge, Card, count, date, Empty, ExternalLink, Field, formData, Icon, PageTitle, ProviderMark, Truncate } from '../components/ui'
import { learningHubApi } from '../data/gateway'
import { dayHint, Feedback, labelOf, Loading, Pagination, relativeDays, type SessionProps, useAction, useLoad } from './api-view'
import { DataTable, StatusTabs, tableOptions } from '../components/data-table'
import { routeHref, useFilters } from '../data/navigation'
import { ApiStatus, attentionOf, urgency } from './status'
import { providerNames } from './live-catalog'

const explore = <a className="btn small-btn" href={routeHref('catalog')}>Browse the catalogue</a>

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
    return id ? 'Recommendation accepted.' : 'Recommendations accepted.'
  })

  return <div className="stack">
    <PageTitle title="My training" />
    <Card title="Mandatory training" action={overview.value && <ApiStatus value={overview.value.compliance.status} />}>
      {overview.value ? <>
        <StatusTabs label="Training status" value={tab} options={[
          { value: 'atraso', label: 'Overdue', attention: 'overdue' as const },
          { value: 'vencer', label: 'Due soon', attention: 'at-risk' as const },
          { value: 'em-dia', label: 'On track' }, { value: 'concluidas', label: 'Completed' }, { value: 'todas', label: 'All' },
        ].map(option => ({ ...option, count: obligations.filter(row => matches(row, option.value)).length }))}
          onChange={value => params.set({ estado: value, 'obrigacoes.pagina': null })} />
        <DataTable scope="obrigacoes" label="Mandatory training" rows={obligations.filter(row => matches(row, tab))} rowId={row => String(row.courseId)}
          rowAttention={row => attentionOf(row.compliance)}
          search={row => row.title} dateValue={row => row.targetDate}
          defaultSort={(a, b) => urgency(a.compliance) - urgency(b.compliance) || (a.targetDate ?? 'z').localeCompare(b.targetDate ?? 'z')}
          emptyState={{ message: 'No mandatory courses have this status.', action: explore }}
          columns={[
            { key: 'formacao', label: 'Training', sort: row => row.title, cell: row => <Truncate>{row.title}</Truncate> },
            { key: 'prazo', label: 'Deadline', sort: row => row.targetDate, cell: row => date(row.targetDate) },
            { key: 'estado', label: 'Status', sort: row => urgency(row.compliance), cell: row =>
              <ApiStatus value={row.compliance} hint={labelOf(row.trainingStatus)} /> },
            { key: 'acao', label: 'Action', cell: row => {
              const url = row.courseId && overview.value?.courseUrls?.[row.courseId]
              return url ? <ExternalLink url={url} /> : null
            } },
          ]} />
      </> : <Loading {...overview} />}
    </Card>
    <Card title="Recommendations" action={recommendations && recommendations.length > 1 &&
      <button className="btn small-btn" disabled={action.busy} onClick={() => accept()}>Accept all</button>}>
      <Feedback value={action.feedback} />
      {recommendations ? <DataTable scope="recomendacoes" label="Recommendations" rows={recommendations} rowId={row => row.assignmentId}
        search={row => row.courseTitle} emptyState={{ message: 'There are no recommendations to accept.', action: explore }}
        columns={[
          { key: 'formacao', label: 'Training', sort: row => row.courseTitle, cell: row => <Truncate>{row.courseTitle}</Truncate> },
          { key: 'data', label: 'Date', sort: row => row.assignedDate, cell: row => date(row.assignedDate) },
          { key: 'acao', label: 'Action', cell: row => <button className="btn small-btn" disabled={action.busy} onClick={() => accept(row.assignmentId)}>Accept</button> },
        ]} /> : <Loading {...assignments} />}
    </Card>
    <Card title="Enrolments and accepted recommendations">
      {optional ? <DataTable scope="inscricoes" label="Enrolments" rows={optional} rowId={row => row.assignmentId} search={row => row.courseTitle}
        emptyState={{ message: 'No enrolments or accepted recommendations yet.', action: explore }}
        columns={[
          { key: 'formacao', label: 'Training', sort: row => row.courseTitle, cell: row => <Truncate>{row.courseTitle}</Truncate> },
          { key: 'tipo', label: 'Type', sort: row => row.type, cell: row => labelOf(row.type) },
          { key: 'data', label: 'Date', sort: row => row.assignedDate, cell: row => date(row.assignedDate) },
        ]} /> : <Loading {...assignments} />}
    </Card>
    <Card title="Activity history">
      {history.value ? <>
        <DataTable scope="atividade" label="Activity history" rows={history.value.items} rowId={row => String(row.activityId)}
          search={row => [row.contentName, labelOf(row.source)].filter(Boolean).join(' ')}
          emptyState={{ message: 'No activity is recorded for this period.', action: explore }}
          columns={[
            { key: 'conteudo', label: 'Content', sort: row => row.contentName, cell: row => <Truncate>{row.contentName ?? 'Training'}</Truncate> },
            { key: 'origem', label: 'Source', sort: row => row.source, cell: row => labelOf(row.source) },
            { key: 'data', label: 'Date', sort: row => row.activityDate, cell: row => date(row.activityDate) },
            { key: 'progresso', label: 'Progress', sort: row => row.progressPercent, cell: row => row.progressPercent === null ? '—' : `${row.progressPercent}%` },
            { key: 'horas', label: 'Recorded hours', sort: row => row.observedHours, cell: row => row.observedHours },
          ]} />
        <Pagination result={history.value} change={page => params.set({ historico: String(page) })} />
      </> : <Loading {...history} />}
    </Card>
  </div>
}

export function LivePlatforms({ session }: SessionProps) {
  const result = useLoad(signal => learningHubApi.platformAccess(session, signal))
  return <>
    <PageTitle title="Platform access" description="View recorded activity and access entitlement for each provider." />
    {!result.value ? <Card><Loading {...result} /></Card> : result.value.length ? <div className="tile-grid three">
      {result.value.map(row => <Card title={providerNames[row.provider]} key={row.provider} action={<ProviderMark provider={providerNames[row.provider]} />}>
        <dl className="details">
          <dt>Recorded activity</dt><dd>{row.association.evidenced ? 'Yes' : 'No'}</dd>
          <dt>Records</dt><dd>{count(row.association.activityRecords)}</dd>
          <dt>Last activity</dt><dd>{date(row.association.lastActivityDate)}</dd>
          <dt>Access entitlement</dt><dd><ApiStatus value={row.entitlement.state} /></dd>
        </dl>
      </Card>)}
    </div> : <Card><Empty>No platforms to display.</Empty></Card>}
  </>
}

export function LivePaths({ session }: SessionProps) {
  const paths = useLoad(signal => learningHubApi.paths(session, signal))
  return <>
    <PageTitle title="Learning paths" />
    {!paths.value ? <Card><Loading {...paths} /></Card> : paths.value.length ? <div className="stack">{paths.value.map(path =>
      <Card key={path.pathAssignmentId} title={path.pathName} action={<Badge>{path.display}</Badge>}>
        <p className="muted small">{path.mandatoryCompleted} de {path.mandatoryTotal} mandatory modules completed</p>
        <DataTable scope={`percurso-${path.pathAssignmentId}`} label={path.pathName} rows={path.modules} rowId={row => row.moduleId}
          emptyState={{ message: 'This learning path has no modules yet.', action: explore }}
          columns={[
            { key: 'modulo', label: 'Module', sort: row => row.courseTitle, cell: row => <Truncate>{row.courseTitle}</Truncate> },
            { key: 'tipo', label: 'Type', cell: row => row.mandatory ? 'Mandatory' : 'Optional' },
            { key: 'estado', label: 'Status', sort: row => row.status, cell: row => <ApiStatus value={row.status} /> },
          ]} />
      </Card>)}</div> : <Card><Empty>No learning paths have been assigned.</Empty></Card>}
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
  const matchingPeople = people.filter(person => person.fullName.toLocaleLowerCase('en-GB').includes(pickerSearch.toLocaleLowerCase('en-GB')))
  return <>
    <PageTitle title="Assign training" description="Find a course and select employees." />
    <Card className="wizard">
      <form className="form" onSubmit={event => {
        const field = formData(event)
        setSelected(undefined)
        setSearch(field('q'))
      }}>
        <Field label="Search courses"><input type="search" name="q" /></Field>
        <div className="form-actions"><button className="btn">Search</button></div>
      </form>
      {courses.value ? <div className="spaced">
        {courses.value.items.length > 0 ? <Field label="Training">
          <select value={selected ?? ''} onChange={event => setSelected(event.target.value)}>
            <option value="">Select</option>{courses.value.items.map(course => <option key={course.courseId} value={course.courseId}>{course.title}</option>)}
          </select>
        </Field> : <Empty>No courses match your search.</Empty>}
      </div> : <Loading {...courses} />}
      <form className="form spaced" onSubmit={event => {
        const field = formData(event)
        if (!selected) return
        void action.run(async () => {
          const values = manager ? personIds.map(String) : field('people').split(/[\s,]+/).filter(Boolean)
          const ids = [...new Set(values.map(Number))]
          const businessUnit = manager ? undefined : field('businessUnit') || undefined
          if ((!ids.length && !businessUnit) || ids.some(id => !Number.isSafeInteger(id) || id < 1)) {
            throw new Error('Select employees or a business unit.')
          }
          const response = await learningHubApi.assign(session, { courseId: selected, type, targetDate: type === 'MANDATORY' ? deadline : null, employeeIds: ids, businessUnit })
          setResult({ created: response.created.length, skipped: response.skipped })
        })
      }}>
        {!recipients.value ? <Loading {...recipients} /> : manager
          ? <div className="stack">
            <Field label="Search direct reports"><input type="search" value={pickerSearch} onChange={event => setPickerSearch(event.target.value)} /></Field>
            <div className="actions"><button type="button" className="btn small-btn"
              disabled={!matchingPeople.length} onClick={() => setPersonIds(items => [...new Set([...items, ...matchingPeople.map(person => person.employeeId)])])}>
              Select all ({count(matchingPeople.length)})
            </button>{!!personIds.length && <button type="button" className="text-btn" onClick={() => setPersonIds([])}>Clear selection</button>}</div>
            <fieldset className="people-picker"><legend>Active direct reports</legend>
              {matchingPeople.map(person => <label key={person.employeeId} className="check"><input type="checkbox" checked={personIds.includes(person.employeeId)}
                onChange={event => setPersonIds(items => event.target.checked ? [...items, person.employeeId] : items.filter(id => id !== person.employeeId))} />
                {person.fullName}<span className="muted small">{person.businessUnit}</span></label>)}
              {!matchingPeople.length && <Empty>No employees match your search.</Empty>}
            </fieldset>
          </div>
          : <>
            <Field label="Business Unit"><select name="businessUnit"><option value="">Individual selection</option>
              {recipients.value.businessUnits.map(unit => <option key={unit.businessUnit} value={unit.businessUnit}>{unit.businessUnit} · {count(unit.total)} pessoas</option>)}
            </select></Field>
            <Field label="Individual identifiers, separated by commas"><input name="people" placeholder="Ex.: 2, 15, 23" /></Field>
          </>}
        {manager && <Field label="Assignment type"><select value={type} onChange={event => setType(event.target.value as typeof type)}>
          <option value="MANDATORY">Mandatory</option><option value="RECOMMENDATION">Recommendation</option>
        </select></Field>}
        {type === 'MANDATORY' && <Field label="Deadline"><input name="targetDate" required type="date" value={deadline} onChange={event => setDeadline(event.target.value)} /></Field>}
        {selectedCourse && <p className="queue-summary" role="status">Assign {selectedCourse.title}{manager ? ` a ${count(personIds.length)} pessoas` : ''}
          {' · '}{labelOf(type)}{type === 'MANDATORY' && deadline ? ` · prazo ${date(deadline)}` : ''}</p>}
        <Feedback value={action.feedback} />
        <div className="form-actions"><button className="btn primary" disabled={!selected || !recipients.value || action.busy || manager && !personIds.length}><Icon name="plus" size={16} /> Assign</button></div>
      </form>
      {result && <div className="spaced" role="status">
        <p>{result.created} assignments created · {result.skipped.length} skipped.</p>
        {!!result.skipped.length && <DataTable scope="ignoradas" label="Skipped assignments" rows={result.skipped}
          rowId={row => String(row.employeeId)} columns={[
            { key: 'id', label: 'Employee', cell: row => row.employeeId },
            { key: 'motivo', label: 'Reason', cell: row => row.reason === 'ALREADY_ASSIGNED' ? 'Course already assigned' : 'A record already exists for this course' },
          ]} />}
      </div>}
    </Card>
  </>
}
