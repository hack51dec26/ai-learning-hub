import { useEffect, useState } from 'react'
import { DataTable, StatusTabs, tableOptions } from '../components/data-table'
import { ActionInbox, AttentionCount, Card, count, date, Icon, InboxItem, Progress, Tile, Truncate } from '../components/ui'
import { learningHubApi } from '../data/gateway'
import type { Deadline, TeamPerson } from '../data/api-contracts'
import { routeHref, useFilters } from '../data/navigation'
import { Feedback, labelOf, Loading, relativeDays, runBatch, type SessionProps, useAction, useLoad } from './api-view'
import { ApiStatus, attentionOf, urgency } from './status'

type Row = TeamPerson & { courses: Deadline[] }

function ReminderToast({ message }: { message: string }) {
  const [visible, setVisible] = useState(true)
  useEffect(() => {
    const timer = window.setTimeout(() => setVisible(false), 4500)
    return () => window.clearTimeout(timer)
  }, [])
  return visible ? <div className="toast" role="status"><Icon name="check" size={18} />{message}
    <button className="icon-btn" type="button" aria-label="Dismiss message" onClick={() => setVisible(false)}><Icon name="x" size={15} /></button>
  </div> : null
}

export function TeamCompliance({ session }: SessionProps) {
  const overview = useLoad(signal => learningHubApi.teamDashboard(session, signal))
  const action = useAction()
  const filters = useFilters()
  const [sent, setSent] = useState<number[]>([])
  if (!overview.value) return <Card><Loading {...overview} /></Card>
  const { team, deadlines, remindedEmployees } = overview.value
  const reminders = new Set([...(remindedEmployees ?? []), ...sent])
  const interval = filters.get('prazo') || 'todos'
  const setInterval = (value: string) => filters.set({ prazo: value, 'equipa.pagina': null })
  const courses = new Map<number, Deadline[]>()
  for (const deadline of [...deadlines.overdue, ...deadlines.upcoming]) {
    const group = courses.get(deadline.employeeId) ?? []
    group.push(deadline)
    courses.set(deadline.employeeId, group)
  }
  const people: Row[] = deadlines.people.map(person => ({
    ...person, courses: (courses.get(person.employeeId) ?? []).sort((a, b) => urgency(a.compliance) - urgency(b.compliance)
      || a.targetDate.localeCompare(b.targetDate)),
  }))
  const hasUpcoming = (person: Row) => person.courses.some(course => {
    const days = relativeDays(course.targetDate, deadlines.referenceDate)
    return days !== null && days >= 0 && days <= 30
  })
  const overdue = people.filter(row => row.status === 'NON_COMPLIANT')
  const risk = people.filter(row => row.status === 'AT_RISK')
  const upcoming = people.filter(hasUpcoming)
  const visible = interval === 'atraso' ? overdue : interval === 'risco' ? risk : interval === '30-dias' ? upcoming : people
  const eligible = (row: Row) => (row.overdue > 0 || row.atRisk > 0) && !reminders.has(row.employeeId)
  const send = (items: Row[], clear?: () => void) => void action.run(async () => {
    const result = await runBatch(items.filter(eligible), async person => {
      await learningHubApi.remind(session, person.employeeId, null)
      setSent(value => [...value, person.employeeId])
    })
    clear?.()
    if (result.errors.length) throw new Error(`${result.succeeded} enviados · ${result.errors.length} failed. ${result.errors[0]}`)
    return result.succeeded === 1 ? 'Reminder sent.' : `${result.succeeded} reminders sent.`
  })
  return <>
    <ActionInbox attention={overdue.length ? 'overdue' : risk.length ? 'at-risk' : undefined}
      empty={!overdue.length && !risk.length ? 'Everything is up to date.' : undefined}
      action={<a className="btn small-btn" href={routeHref('assignments')}>Assign training</a>}>
      {!!overdue.length && <InboxItem title={`${count(overdue.length)} ${overdue.length === 1 ? 'employee' : 'employees'} with overdue deadlines`}
        icon="alert" attention="overdue"
        action={<button className="btn small-btn primary" onClick={() => setInterval('atraso')}>Review overdue items</button>}>
        Review overdue training and send reminders to your team.
      </InboxItem>}
      {!!risk.length && <InboxItem title={`${count(risk.length)} ${risk.length === 1 ? 'employee' : 'employees'} with at-risk training`}
        icon="clock" attention="at-risk"
        action={<button className="btn small-btn" onClick={() => setInterval('risco')}>View at-risk employees</button>} />}
    </ActionInbox>
    <div className="tile-grid three">
      <Tile label="Team compliance" value={team.rates.employee.display} icon="award" onClick={() => setInterval('todos')} />
      <Tile label="Employees at risk" value={count(team.employees.atRisk)} icon="clock"
        attention={team.employees.atRisk > 0 ? 'at-risk' : undefined} onClick={() => setInterval('risco')} />
      <Tile label="Employees with overdue training" value={count(team.employees.nonCompliant)} icon="alert"
        attention={team.employees.nonCompliant > 0 ? 'overdue' : undefined} onClick={() => setInterval('atraso')} />
    </div>
    <Card className="filter-card" title="Team deadlines">
      {action.feedback?.error && <Feedback value={action.feedback} />}
      {action.feedback && !action.feedback.error && <ReminderToast message={action.feedback.message} />}
      <StatusTabs label="Deadline range" value={interval} options={[
        { value: 'todos', label: 'All', count: people.length },
        { value: 'atraso', label: 'Overdue', count: overdue.length, attention: 'overdue' },
        { value: 'risco', label: 'At risk', count: risk.length, attention: 'at-risk' },
        { value: '30-dias', label: 'Next 30 days', count: upcoming.length },
      ]} onChange={setInterval} />
      <DataTable scope="equipa" label="Team deadlines" rows={visible} rowId={row => String(row.employeeId)}
        rowAttention={row => attentionOf(row.status)}
        search={row => [row.fullName, row.businessUnit, ...row.courses.map(course => course.title)].join(' ')}
        filters={[
          { key: 'pessoa', label: 'Employee', value: row => row.fullName, options: tableOptions(people.map(person => person.fullName)) },
          { key: 'bu', label: 'BU', value: row => row.businessUnit ?? '', options: tableOptions(people.map(person => person.businessUnit)) },
          { key: 'formacao', label: 'Training', value: row => row.courses.map(course => course.title),
            options: tableOptions(people.flatMap(person => person.courses.map(course => course.title))) },
          { key: 'estado', label: 'Status', value: row => row.status,
            options: tableOptions(people.map(person => person.status)).map(option => ({ ...option, label: labelOf(option.value) })) },
        ]}
        defaultSort={(a, b) => b.overdue - a.overdue || b.atRisk - a.atRisk || (a.nextDeadline ?? 'z').localeCompare(b.nextDeadline ?? 'z')}
        bulk={{ eligible, actions: (rows, clear) => <button className="btn small-btn primary" disabled={action.busy} onClick={() => send(rows, clear)}>Remind selected employees</button> }}
        actions={<button className="btn small-btn attention-action" data-attention={overdue.length ? 'overdue' : undefined}
          disabled={action.busy || !overdue.some(eligible)} onClick={() => send(overdue)}>Remind all overdue employees</button>}
        emptyState={{ message: 'No employees match this deadline range.', action: <button className="btn small-btn" onClick={() => setInterval('todos')}>View whole team</button> }}
        columns={[
          { key: 'nome', label: 'Employee', sort: row => row.fullName, cell: row => row.courses.length ? <details className="person-deadlines">
            <summary>{row.fullName}</summary>
            <ul>{row.courses.filter(course => interval === 'atraso' ? course.compliance === 'NON_COMPLIANT' :
              interval === 'risco' ? course.compliance === 'AT_RISK' : interval === '30-dias' ? hasUpcoming({ ...row, courses: [course] }) : true)
              .map(course => <li key={(course.courseId ?? course.certificationId) + ':' + course.targetDate}>
                <Truncate>{course.title}</Truncate><ApiStatus value={course.compliance} hint={date(course.targetDate)} />
              </li>)}</ul>
          </details> : row.fullName },
          { key: 'atraso', label: 'Overdue', sort: row => row.overdue,
            cell: row => <AttentionCount value={row.overdue} attention="overdue" /> },
          { key: 'risco', label: 'At risk', sort: row => row.atRisk,
            cell: row => <AttentionCount value={row.atRisk} attention="at-risk" /> },
          { key: 'concluidas', label: 'Completed training', sort: row => row.mandatoryTrainings ? row.completedTrainings / row.mandatoryTrainings : null,
            cell: row => row.mandatoryTrainings ? <span className="inline-progress">
              <Progress value={100 * row.completedTrainings / row.mandatoryTrainings} label={`Progress for ${row.fullName}`} />
              {row.completedTrainings}/{row.mandatoryTrainings}
            </span> : <ApiStatus label="N/A" /> },
          { key: 'prazo', label: 'Next deadline', sort: row => row.nextDeadline, cell: row => date(row.nextDeadline) },
          { key: 'estado', label: 'Status', sort: row => urgency(row.status), cell: row => <ApiStatus value={row.status} /> },
          { key: 'acao', label: 'Action', cell: row => reminders.has(row.employeeId) ? <ApiStatus value="DONE" label="Reminder sent today" />
            : <button className="btn small-btn" disabled={action.busy || !eligible(row)} onClick={() => send([row])}
              aria-label={`Remind ${row.fullName}`}>Remind</button> },
        ]} />
    </Card>
  </>
}
