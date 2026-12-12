import { useState } from 'react'
import { ActionInbox, Card, count, date, Field, formData, Icon, InboxItem, money, Overlay, PageTitle, Tile, Truncate } from '../components/ui'
import { DataTable, StatusTabs, tableOptions } from '../components/data-table'
import { routeHref, useFilters } from '../data/navigation'
import type { Certification, TrainingRequest } from '../data/api-contracts'
import { learningHubApi } from '../data/gateway'
import { dayHint, Feedback, labelOf, Loading, relativeDays, runBatch, type SessionProps, useAction, useLoad } from './api-view'
import { ApiStatus, attentionOf } from './status'

function RequestDetails({ request, close }: { request: TrainingRequest; close: () => void }) {
  return <Overlay title={request.title} drawer onClose={close}>
    <dl className="details">
      <dt>Status</dt><dd><ApiStatus value={request.state} /></dd><dt>Date</dt><dd>{date(request.requestDate)}</dd>
      <dt>Cost</dt><dd>{money(request.costEur)}</dd><dt>Cost centre</dt><dd>{request.costCentre || '—'}</dd>
      <dt>Justification</dt><dd>{request.justification || '—'}</dd>
    </dl>
    <h3>Approval chain</h3>
    <ol className="timeline">{request.stages.map(stage => {
      const decision = request.approvals.find(row => row.role === stage)
      return <li key={stage}><strong>{labelOf(stage)}</strong>
        <span>{decision ? `${labelOf(decision.decision)} · ${date(decision.decisionDate)}` : stage === request.currentStage ? 'Awaiting a decision' : '—'}</span>
      </li>
    })}</ol>
  </Overlay>
}

function DecisionForm({ rows, decision, close, submit, busy, feedback }: {
  rows: TrainingRequest[]; decision: 'APPROVED' | 'REJECTED'; close: () => void
  submit: (reason: string) => void; busy: boolean; feedback?: { message: string; error: boolean }
}) {
  const approving = decision === 'APPROVED'
  return <Overlay title={approving ? 'Approve requests' : 'Reject requests'} onClose={close}>
    <form className="form" onSubmit={event => {
      const field = formData(event)
      submit(field('reason'))
    }}>
      <p>{count(rows.length)} {rows.length === 1 ? 'pedido' : 'pedidos'} · {money(totalCost(rows))}</p>
      <Field label={approving ? 'Comment (optional)' : 'Reason for rejection'}><textarea name="reason" required={!approving} rows={3} /></Field>
      <Feedback value={feedback} />
      <div className="form-actions"><button className="btn" type="button" onClick={close}>Cancel</button>
        <button className={approving ? 'btn primary' : 'btn danger'} disabled={busy}>{approving ? 'Confirm approval' : 'Confirm rejection'}</button></div>
    </form>
  </Overlay>
}

const totalCost = (items: TrainingRequest[]) => items.reduce((sum, item) => sum + item.costEur, 0)
const approvalDate = (row: TrainingRequest) => row.approvals.filter(item => item.decision === 'APPROVED')
  .reduce((latest, item) => item.decisionDate > latest ? item.decisionDate : latest, '')

export function LiveRequests({ session }: SessionProps) {
  const employee = session.role === 'EMPLOYEE'
  const filters = useFilters()
  const [selected, select] = useState<TrainingRequest>()
  const [decision, decide] = useState<{ type: 'APPROVED' | 'REJECTED'; rows: TrainingRequest[]; clear?: () => void }>()
  const result = useLoad(async signal => {
    const [rows, pending, profile] = await Promise.all([
      learningHubApi.requests(session, signal),
      employee ? Promise.resolve([]) : learningHubApi.pendingRequests(session, signal),
      learningHubApi.profile(session, signal),
    ])
    return { rows, pending, reference: profile.referenceDate }
  })
  const action = useAction()
  const tab = filters.get('estado') || (employee ? 'todos' : 'aguardam-me')
  const rows = result.value?.rows ?? []
  const pending = new Set(result.value?.pending.map(row => row.requestId))
  const tabs = [
    ...(!employee ? [{ value: 'aguardam-me', label: 'Aguardam-me', count: pending.size }] : []),
    { value: 'em-curso', label: 'In progress', count: rows.filter(row => row.state === 'PENDING').length },
    { value: 'aprovados', label: 'Approved', count: rows.filter(row => row.state === 'APPROVED').length },
    { value: 'rejeitados', label: 'Rejected', count: rows.filter(row => row.state === 'REJECTED').length },
    { value: 'todos', label: 'All', count: rows.length },
  ]
  const visible = rows.filter(row => tab === 'aguardam-me' ? pending.has(row.requestId) : tab === 'em-curso' ? row.state === 'PENDING'
    : tab === 'aprovados' ? row.state === 'APPROVED' : tab === 'rejeitados' ? row.state === 'REJECTED' : true)
  const rowActions = (items: TrainingRequest[], clear?: () => void) => <div className="actions">
    <button className="btn small-btn primary" disabled={action.busy} onClick={() => decide({ type: 'APPROVED', rows: items, clear })}>{clear ? 'Approve selected' : 'Approve'}</button>
    <button className="btn small-btn danger" disabled={action.busy} onClick={() => decide({ type: 'REJECTED', rows: items, clear })}>{clear ? 'Reject selected' : 'Reject'}</button>
  </div>
  return <>
    <PageTitle title={employee ? 'My requests' : 'Requests and approvals'} />
    {!result.value ? <Card><Loading {...result} /></Card> : <>
      {!employee && <div className="queue-summary"><strong>Awaiting your decision</strong><span>{count(pending.size)} · {money(totalCost(result.value.pending))}</span></div>}
      <Card>
        {!decision && <Feedback value={action.feedback} />}
        <StatusTabs label="Request status" value={tab} options={tabs} onChange={value => filters.set({ estado: value, 'pedidos.pagina': null })} />
        <DataTable scope="pedidos" label="Requests" rows={visible} rowId={row => row.requestId}
          search={row => [row.employeeName, row.businessUnit, row.title, labelOf(row.provider)].filter(Boolean).join(' ')}
          dateValue={row => row.requestDate}
          defaultSort={(a, b) => Number(pending.has(b.requestId)) - Number(pending.has(a.requestId)) ||
            a.requestDate.localeCompare(b.requestDate)}
          filters={[
            { key: 'bu', label: 'BU', value: row => row.businessUnit ?? '', options: tableOptions(rows.map(row => row.businessUnit)) },
            { key: 'fornecedor', label: 'Provider', value: row => row.provider ?? '', options: tableOptions(rows.map(row => row.provider)).map(option => ({ ...option, label: labelOf(option.value) })) },
          ]}
          emptyState={{ message: 'No requests have this status.', action: employee ? <a className="btn small-btn" href={routeHref('catalog')}>Browse the catalogue</a>
            : <button className="btn small-btn" onClick={() => filters.set({ estado: 'todos', 'pedidos.pagina': null })}>View all requests</button> }}
          bulk={employee ? undefined : { eligible: row => pending.has(row.requestId), actions: rowActions }}
          summary={session.role === 'FINANCE' ? (filtered, selectedRows) => <p className="table-total">
            {selectedRows.length ? 'Selected total' : 'Results total'} <strong>{money(totalCost(selectedRows.length ? selectedRows : filtered))}</strong>
          </p> : undefined}
          columns={[
            { key: 'pessoa', label: 'Employee', sort: row => row.employeeName, cell: row => row.employeeName || '—' },
            { key: 'bu', label: 'BU', sort: row => row.businessUnit, cell: row => row.businessUnit },
            { key: 'formacao', label: 'Training', sort: row => row.title, cell: row => <button className="text-btn" onClick={() => select(row)}><Truncate>{row.title}</Truncate></button> },
            { key: 'fornecedor', label: 'Provider', sort: row => row.provider, cell: row => labelOf(row.provider) },
            { key: 'custo', label: 'Cost', align: 'right', sort: row => row.costEur, cell: row => money(row.costEur) },
            { key: 'etapa', label: 'Stage', sort: row => row.currentStage, cell: row => row.currentStage
              ? <div className="tight-stack">{labelOf(row.currentStage)}<small className="muted">{row.stages.slice(row.stages.indexOf(row.currentStage)).map(labelOf).join(' → ')}</small></div>
              : '—' },
            { key: 'tempo', label: 'Waiting time', sort: row => row.requestDate, cell: row => <span title={date(row.requestDate)}>
              {dayHint(relativeDays(row.requestDate, result.value?.reference ?? '')) ?? date(row.requestDate)}</span> },
            { key: 'estado', label: 'Status', sort: row => pending.has(row.requestId) ? '' : row.state,
              cell: row => <ApiStatus value={pending.has(row.requestId) ? 'PENDING_ME' : row.state} /> },
            ...(!employee ? [{ key: 'acoes', label: 'Actions', cell: (row: TrainingRequest) => pending.has(row.requestId) ? rowActions([row]) : null }] : []),
          ]} />
      </Card>
    </>}
    {selected && <RequestDetails request={selected} close={() => select(undefined)} />}
    {decision && <DecisionForm rows={decision.rows} decision={decision.type} close={() => decide(undefined)}
      busy={action.busy} feedback={action.feedback} submit={reason => void action.run(async () => {
        if (decision.type === 'REJECTED' && !reason) throw new Error('Enter a reason for rejection.')
        const outcome = await runBatch(decision.rows, row => learningHubApi.decide(session, row.requestId, decision.type, reason))
        result.retry()
        decision.clear?.()
        if (outcome.succeeded > 0) decide(undefined)
        if (outcome.errors.length) throw new Error(`${outcome.succeeded} registadas · ${outcome.errors.length} failed. ${outcome.errors[0]}`)
        return `${outcome.succeeded} ${outcome.succeeded === 1 ? 'decision recorded' : 'decisions recorded'}.`
      })} />}
  </>
}

export function FinanceHome({ session }: SessionProps) {
  const filters = useFilters()
  const result = useLoad(async signal => {
    const [rows, pending, profile] = await Promise.all([
      learningHubApi.requests(session, signal), learningHubApi.pendingRequests(session, signal), learningHubApi.profile(session, signal),
    ])
    return { rows, pending, reference: profile.referenceDate }
  })
  const year = result.value?.reference.slice(0, 4)
  const bu = filters.get('bu')
  const from = filters.get('inicio')
  const to = filters.get('fim')
  const matches = (row: TrainingRequest, day = row.requestDate) =>
    (!bu || row.businessUnit === bu) && (!from || day >= from) && (!to || day <= to)
  const rows = result.value?.rows ?? []
  const pending = result.value?.pending.filter(row => matches(row)) ?? []
  const approved = rows.filter(row => row.state === 'APPROVED' && approvalDate(row).startsWith(year ?? '–') && matches(row, approvalDate(row)))
  const incoming = rows.filter(row => row.state === 'PENDING' && ['MANAGER', 'TRAINING'].includes(row.currentStage ?? '') && matches(row))
  const byBu = new Map<string, { bu: string; approved: number; pending: number }>()
  for (const row of [...approved, ...pending, ...incoming]) {
    const key = row.businessUnit ?? 'No business unit'
    const totals = byBu.get(key) ?? { bu: key, approved: 0, pending: 0 }
    if (row.state === 'APPROVED') totals.approved += row.costEur
    else totals.pending += row.costEur
    byBu.set(key, totals)
  }

  return <>
    <PageTitle title="Finance dashboard" />
    {!result.value ? <Card><Loading {...result} /></Card> : <>
      <Card className="filter-card">
        <div className="fields filters">
          <Field label="Business Unit"><select value={bu} onChange={event => filters.set({ bu: event.target.value })}>
            <option value="">All</option>{tableOptions(rows.map(row => row.businessUnit)).map(option => <option key={option.value}>{option.label}</option>)}
          </select></Field>
          <Field label="From"><input type="date" value={from} onChange={event => filters.set({ inicio: event.target.value })} /></Field>
          <Field label="To"><input type="date" value={to} onChange={event => filters.set({ fim: event.target.value })} /></Field>
        </div>
      </Card>
      <ActionInbox empty={!pending.length ? `Nothing awaiting your decision. Requests in earlier stages: ${count(incoming.length)}.` : undefined}
        action={<a className="btn small-btn" href={routeHref('requests', { estado: 'em-curso' })}>View requests in progress</a>}>
        <InboxItem title={`${count(pending.length)} requests awaiting a decision`} icon="file"
          action={<a className="btn small-btn primary" href={routeHref('requests', { estado: 'aguardam-me' })}>Review requests</a>}>
          {money(totalCost(pending))} await your decision.
        </InboxItem>
      </ActionInbox>
      <div className="tile-grid three">
        <Tile label="Awaiting my decision" value={money(totalCost(pending))} detail={`${pending.length} pedidos`} icon="file" />
        <Tile label={`Approved in ${year}`} value={money(totalCost(approved))} icon="check" />
        <Tile label="A caminho" value={money(totalCost(incoming))} detail={`${incoming.length} requests at earlier stages`} icon="clock" />
      </div>
      <Card title="Cost by business unit">
        <DataTable scope="custos" label="Cost by business unit" rows={[...byBu.values()]} rowId={row => row.bu}
          emptyState={{ message: 'There are no costs in the selected period.' }}
          defaultSort={(a, b) => b.approved + b.pending - a.approved - a.pending}
          columns={[
            { key: 'bu', label: 'BU', sort: row => row.bu, cell: row => row.bu },
            { key: 'aprovado', label: 'Approved', align: 'right', sort: row => row.approved, cell: row => money(row.approved) },
            { key: 'pendente', label: 'Pending', align: 'right', sort: row => row.pending, cell: row => money(row.pending) },
          ]} />
      </Card>
    </>}
  </>
}

function CertificationForm({ session, previous, close, done }: SessionProps & { previous: Certification | null; close: () => void; done: () => void }) {
  const action = useAction()
  return <Overlay title={previous ? 'Register renewal' : 'Register certification'} onClose={close}>
    <form className="form" onSubmit={async event => {
      const field = formData(event)
      const saved = await action.run(async () => {
        await learningHubApi.registerCertification(session, {
          name: field('name'), issuer: field('issuer'), obtainedDate: field('obtained'), expirationDate: field('expiration'),
          roleRelevant: field('relevant') === 'on', evidenceReference: field('evidence'), costEur: Number(field('cost')),
          replacesCertificationId: previous?.certificationId ?? null,
        })
      })
      if (saved) done()
    }}>
      <Field label="Name"><input required name="name" defaultValue={previous?.name} /></Field>
      <Field label="Issuer"><input required name="issuer" defaultValue={previous?.issuer} /></Field>
      <div className="fields two">
        <Field label="Date awarded"><input required name="obtained" type="date" /></Field>
        <Field label="Expiry date"><input required name="expiration" type="date" /></Field>
      </div>
      <Field label="Evidence reference"><input required name="evidence" /></Field>
      <Field label="Cost (EUR)"><input name="cost" type="number" step="0.01" min="0" defaultValue={0} /></Field>
      <label className="check"><input name="relevant" type="checkbox" defaultChecked={previous?.roleRelevant} /> Relevant to the role</label>
      <Feedback value={action.feedback} />
      <div className="form-actions"><button className="btn primary" disabled={action.busy}>Register</button></div>
    </form>
  </Overlay>
}

export function LiveCertifications({ session }: SessionProps) {
  const training = session.role === 'TRAINING'
  const filters = useFilters()
  const result = useLoad(signal => learningHubApi.certifications(session, signal))
  const action = useAction()
  const [form, setForm] = useState<Certification | null>()
  const all = result.value ?? []
  const tab = filters.get('estado') || (training ? 'por-validar' : 'todas')
  const options = [
    { value: 'por-validar', label: 'Awaiting validation', code: 'PENDING' },
    { value: 'validadas', label: 'Validated', code: 'VALIDATED' },
    { value: 'rejeitadas', label: 'Rejected', code: 'REJECTED' },
    { value: 'todas', label: 'All', code: '' },
  ]
  const current = options.find(option => option.value === tab)?.code
  const rows = all.filter(item => !current || item.validationState === current)
  const validate = (items: Certification[], decision: 'VALIDATED' | 'REJECTED', clear?: () => void) => void action.run(async () => {
    const outcome = await runBatch(items, row =>
      learningHubApi.validateCertification(session, row.certificationId, decision, row.roleRelevant))
    result.retry()
    clear?.()
    if (outcome.errors.length) throw new Error(`${outcome.succeeded} registadas · ${outcome.errors.length} failed. ${outcome.errors[0]}`)
    return `${outcome.succeeded} ${outcome.succeeded === 1 ? 'decision recorded' : 'decisions recorded'}.`
  })
  const validateActions = (items: Certification[], clear?: () => void) => <div className="actions">
    <button className="btn small-btn primary" disabled={action.busy} onClick={() => validate(items, 'VALIDATED', clear)}>{clear ? 'Validate selected' : 'Validate'}</button>
    <button className="btn small-btn danger" disabled={action.busy} onClick={() => validate(items, 'REJECTED', clear)}>{clear ? 'Reject selected' : 'Reject'}</button>
  </div>
  return <>
    <PageTitle title="Certifications" actions={!training && <button className="btn primary" onClick={() => setForm(null)}><Icon name="plus" size={16} /> Register certification</button>} />
    <Card>
      <Feedback value={action.feedback} />
      {!result.value ? <Loading {...result} /> : <>
        <StatusTabs label="Certification status" value={tab} options={options.map(option => ({
          ...option, count: option.code ? all.filter(row => row.validationState === option.code).length : all.length,
        }))} onChange={value => filters.set({ estado: value, 'certificacoes.pagina': null })} />
        <DataTable scope="certificacoes" label="Certifications" rows={rows} rowId={row => row.certificationId}
          rowAttention={row => attentionOf(row.expiryStatus ?? row.compliance)}
          search={row => [row.name, row.employeeName, row.issuer, row.businessUnit].filter(Boolean).join(' ')}
          defaultSort={(a, b) => (a.daysToExpiry ?? Infinity) - (b.daysToExpiry ?? Infinity)}
          filters={training ? [{ key: 'bu', label: 'BU', value: row => row.businessUnit ?? '', options: tableOptions(all.map(row => row.businessUnit)) }] : undefined}
          emptyState={{ message: 'No certifications have this status.', action: training
            ? <button className="btn small-btn" onClick={() => filters.set({ estado: 'todas' })}>View all</button>
            : <button className="btn small-btn" onClick={() => setForm(null)}>Register certification</button> }}
          bulk={training ? { eligible: row => row.validationState === 'PENDING', actions: validateActions } : undefined}
          columns={[
            ...(training ? [{ key: 'pessoa', label: 'Employee', sort: (row: Certification) => row.employeeName,
              cell: (row: Certification) => <div className="tight-stack">{row.employeeName}<small className="muted">{row.businessUnit ?? 'No business unit'}</small></div> }] : []),
            { key: 'nome', label: 'Certification', sort: row => row.name, cell: row => <Truncate>{row.name}</Truncate> },
            { key: 'emissor', label: 'Issuer', sort: row => row.issuer, cell: row => row.issuer },
            { key: 'expira', label: 'Expiry', sort: row => row.expirationDate, cell: row => date(row.expirationDate) },
            { key: 'validacao', label: 'Validation', sort: row => row.validationState,
              cell: row => <ApiStatus value={row.validationState} label={row.validationState === 'PENDING' ? 'Awaiting validation' : undefined} /> },
            { key: 'estado', label: 'Expiry status', sort: row => row.daysToExpiry, cell: row => {
              const expired = row.expiryStatus === 'NON_COMPLIANT'
              const hint = expired ? `Expired on ${date(row.expirationDate)}` : dayHint(row.daysToExpiry)
              return <ApiStatus value={row.expiryStatus ?? row.compliance} hint={[hint, row.validationState === 'PENDING' ? 'Awaiting validation by the Training team' : null].filter(Boolean).join(' · ')} />
            } },
            { key: 'acoes', label: 'Actions', cell: row => training && row.validationState === 'PENDING' ? validateActions([row])
              : !training && row.validationState === 'VALIDATED' ? <button className="btn small-btn" onClick={() => setForm(row)}>Renew</button> : null },
          ]} />
      </>}
    </Card>
    {form !== undefined && <CertificationForm session={session} previous={form} close={() => setForm(undefined)} done={() => { setForm(undefined); result.retry() }} />}
  </>
}
