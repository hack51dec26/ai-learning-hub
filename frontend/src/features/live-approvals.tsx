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
      <dt>Estado</dt><dd><ApiStatus value={request.state} /></dd><dt>Data</dt><dd>{date(request.requestDate)}</dd>
      <dt>Custo</dt><dd>{money(request.costEur)}</dd><dt>Centro de custo</dt><dd>{request.costCentre || '—'}</dd>
      <dt>Justificação</dt><dd>{request.justification || '—'}</dd>
    </dl>
    <h3>Cadeia de aprovação</h3>
    <ol className="timeline">{request.stages.map(stage => {
      const decision = request.approvals.find(row => row.role === stage)
      return <li key={stage}><strong>{labelOf(stage)}</strong>
        <span>{decision ? `${labelOf(decision.decision)} · ${date(decision.decisionDate)}` : stage === request.currentStage ? 'A aguardar decisão' : '—'}</span>
      </li>
    })}</ol>
  </Overlay>
}

function DecisionForm({ rows, decision, close, submit, busy, feedback }: {
  rows: TrainingRequest[]; decision: 'APPROVED' | 'REJECTED'; close: () => void
  submit: (reason: string) => void; busy: boolean; feedback?: { message: string; error: boolean }
}) {
  const approving = decision === 'APPROVED'
  return <Overlay title={approving ? 'Aprovar pedidos' : 'Rejeitar pedidos'} onClose={close}>
    <form className="form" onSubmit={event => {
      const field = formData(event)
      submit(field('reason'))
    }}>
      <p>{count(rows.length)} {rows.length === 1 ? 'pedido' : 'pedidos'} · {money(totalCost(rows))}</p>
      <Field label={approving ? 'Comentário (opcional)' : 'Motivo da rejeição'}><textarea name="reason" required={!approving} rows={3} /></Field>
      <Feedback value={feedback} />
      <div className="form-actions"><button className="btn" type="button" onClick={close}>Cancelar</button>
        <button className={approving ? 'btn primary' : 'btn danger'} disabled={busy}>{approving ? 'Confirmar aprovação' : 'Confirmar rejeição'}</button></div>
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
    { value: 'em-curso', label: 'Em curso', count: rows.filter(row => row.state === 'PENDING').length },
    { value: 'aprovados', label: 'Aprovados', count: rows.filter(row => row.state === 'APPROVED').length },
    { value: 'rejeitados', label: 'Rejeitados', count: rows.filter(row => row.state === 'REJECTED').length },
    { value: 'todos', label: 'Todos', count: rows.length },
  ]
  const visible = rows.filter(row => tab === 'aguardam-me' ? pending.has(row.requestId) : tab === 'em-curso' ? row.state === 'PENDING'
    : tab === 'aprovados' ? row.state === 'APPROVED' : tab === 'rejeitados' ? row.state === 'REJECTED' : true)
  const rowActions = (items: TrainingRequest[], clear?: () => void) => <div className="actions">
    <button className="btn small-btn primary" disabled={action.busy} onClick={() => decide({ type: 'APPROVED', rows: items, clear })}>{clear ? 'Aprovar selecionados' : 'Aprovar'}</button>
    <button className="btn small-btn danger" disabled={action.busy} onClick={() => decide({ type: 'REJECTED', rows: items, clear })}>{clear ? 'Rejeitar selecionados' : 'Rejeitar'}</button>
  </div>
  return <>
    <PageTitle title={employee ? 'Os meus pedidos' : 'Pedidos e aprovações'} />
    {!result.value ? <Card><Loading {...result} /></Card> : <>
      {!employee && <div className="queue-summary"><strong>Aguardam a sua decisão</strong><span>{count(pending.size)} · {money(totalCost(result.value.pending))}</span></div>}
      <Card>
        {!decision && <Feedback value={action.feedback} />}
        <StatusTabs label="Estado dos pedidos" value={tab} options={tabs} onChange={value => filters.set({ estado: value, 'pedidos.pagina': null })} />
        <DataTable scope="pedidos" label="Pedidos" rows={visible} rowId={row => row.requestId}
          search={row => [row.employeeName, row.businessUnit, row.title, labelOf(row.provider)].filter(Boolean).join(' ')}
          dateValue={row => row.requestDate}
          defaultSort={(a, b) => Number(pending.has(b.requestId)) - Number(pending.has(a.requestId)) ||
            a.requestDate.localeCompare(b.requestDate)}
          filters={[
            { key: 'bu', label: 'BU', value: row => row.businessUnit ?? '', options: tableOptions(rows.map(row => row.businessUnit)) },
            { key: 'fornecedor', label: 'Fornecedor', value: row => row.provider ?? '', options: tableOptions(rows.map(row => row.provider)).map(option => ({ ...option, label: labelOf(option.value) })) },
          ]}
          emptyState={{ message: 'Não há pedidos neste estado.', action: employee ? <a className="btn small-btn" href={routeHref('catalog')}>Explorar o catálogo</a>
            : <button className="btn small-btn" onClick={() => filters.set({ estado: 'todos', 'pedidos.pagina': null })}>Ver todos os pedidos</button> }}
          bulk={employee ? undefined : { eligible: row => pending.has(row.requestId), actions: rowActions }}
          summary={session.role === 'FINANCE' ? (filtered, selectedRows) => <p className="table-total">
            {selectedRows.length ? 'Total da seleção' : 'Total dos resultados'} <strong>{money(totalCost(selectedRows.length ? selectedRows : filtered))}</strong>
          </p> : undefined}
          columns={[
            { key: 'pessoa', label: 'Colaborador', sort: row => row.employeeName, cell: row => row.employeeName || '—' },
            { key: 'bu', label: 'BU', sort: row => row.businessUnit, cell: row => row.businessUnit },
            { key: 'formacao', label: 'Formação', sort: row => row.title, cell: row => <button className="text-btn" onClick={() => select(row)}><Truncate>{row.title}</Truncate></button> },
            { key: 'fornecedor', label: 'Fornecedor', sort: row => row.provider, cell: row => labelOf(row.provider) },
            { key: 'custo', label: 'Custo', align: 'right', sort: row => row.costEur, cell: row => money(row.costEur) },
            { key: 'etapa', label: 'Etapa', sort: row => row.currentStage, cell: row => row.currentStage
              ? <div className="tight-stack">{labelOf(row.currentStage)}<small className="muted">{row.stages.slice(row.stages.indexOf(row.currentStage)).map(labelOf).join(' → ')}</small></div>
              : '—' },
            { key: 'tempo', label: 'Tempo de espera', sort: row => row.requestDate, cell: row => <span title={date(row.requestDate)}>
              {dayHint(relativeDays(row.requestDate, result.value?.reference ?? '')) ?? date(row.requestDate)}</span> },
            { key: 'estado', label: 'Estado', sort: row => pending.has(row.requestId) ? '' : row.state,
              cell: row => <ApiStatus value={pending.has(row.requestId) ? 'PENDING_ME' : row.state} /> },
            ...(!employee ? [{ key: 'acoes', label: 'Ações', cell: (row: TrainingRequest) => pending.has(row.requestId) ? rowActions([row]) : null }] : []),
          ]} />
      </Card>
    </>}
    {selected && <RequestDetails request={selected} close={() => select(undefined)} />}
    {decision && <DecisionForm rows={decision.rows} decision={decision.type} close={() => decide(undefined)}
      busy={action.busy} feedback={action.feedback} submit={reason => void action.run(async () => {
        if (decision.type === 'REJECTED' && !reason) throw new Error('Introduza o motivo da rejeição.')
        const outcome = await runBatch(decision.rows, row => learningHubApi.decide(session, row.requestId, decision.type, reason))
        result.retry()
        decision.clear?.()
        if (outcome.succeeded > 0) decide(undefined)
        if (outcome.errors.length) throw new Error(`${outcome.succeeded} registadas · ${outcome.errors.length} falharam. ${outcome.errors[0]}`)
        return `${outcome.succeeded} ${outcome.succeeded === 1 ? 'decisão registada' : 'decisões registadas'}.`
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
    const key = row.businessUnit ?? 'Sem BU'
    const totals = byBu.get(key) ?? { bu: key, approved: 0, pending: 0 }
    if (row.state === 'APPROVED') totals.approved += row.costEur
    else totals.pending += row.costEur
    byBu.set(key, totals)
  }

  return <>
    <PageTitle title="Painel financeiro" />
    {!result.value ? <Card><Loading {...result} /></Card> : <>
      <Card className="filter-card">
        <div className="fields filters">
          <Field label="Business Unit"><select value={bu} onChange={event => filters.set({ bu: event.target.value })}>
            <option value="">Todas</option>{tableOptions(rows.map(row => row.businessUnit)).map(option => <option key={option.value}>{option.label}</option>)}
          </select></Field>
          <Field label="Desde"><input type="date" value={from} onChange={event => filters.set({ inicio: event.target.value })} /></Field>
          <Field label="Até"><input type="date" value={to} onChange={event => filters.set({ fim: event.target.value })} /></Field>
        </div>
      </Card>
      <ActionInbox empty={!pending.length ? `Nada à espera de si. Pedidos a caminho: ${count(incoming.length)}.` : undefined}
        action={<a className="btn small-btn" href={routeHref('requests', { estado: 'em-curso' })}>Ver pedidos em curso</a>}>
        <InboxItem title={`${count(pending.length)} pedidos por decidir`} icon="file"
          action={<a className="btn small-btn primary" href={routeHref('requests', { estado: 'aguardam-me' })}>Rever pedidos</a>}>
          {money(totalCost(pending))} aguardam a sua decisão.
        </InboxItem>
      </ActionInbox>
      <div className="tile-grid three">
        <Tile label="Aguarda a minha decisão" value={money(totalCost(pending))} detail={`${pending.length} pedidos`} icon="file" />
        <Tile label={`Aprovado em ${year}`} value={money(totalCost(approved))} icon="check" />
        <Tile label="A caminho" value={money(totalCost(incoming))} detail={`${incoming.length} pedidos em etapas anteriores`} icon="clock" />
      </div>
      <Card title="Custo por BU">
        <DataTable scope="custos" label="Custo por BU" rows={[...byBu.values()]} rowId={row => row.bu}
          emptyState={{ message: 'Não há custos no período selecionado.' }}
          defaultSort={(a, b) => b.approved + b.pending - a.approved - a.pending}
          columns={[
            { key: 'bu', label: 'BU', sort: row => row.bu, cell: row => row.bu },
            { key: 'aprovado', label: 'Aprovado', align: 'right', sort: row => row.approved, cell: row => money(row.approved) },
            { key: 'pendente', label: 'Pendente', align: 'right', sort: row => row.pending, cell: row => money(row.pending) },
          ]} />
      </Card>
    </>}
  </>
}

function CertificationForm({ session, previous, close, done }: SessionProps & { previous: Certification | null; close: () => void; done: () => void }) {
  const action = useAction()
  return <Overlay title={previous ? 'Registar renovação' : 'Registar certificação'} onClose={close}>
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
      <Field label="Nome"><input required name="name" defaultValue={previous?.name} /></Field>
      <Field label="Emissor"><input required name="issuer" defaultValue={previous?.issuer} /></Field>
      <div className="fields two">
        <Field label="Data de obtenção"><input required name="obtained" type="date" /></Field>
        <Field label="Data de expiração"><input required name="expiration" type="date" /></Field>
      </div>
      <Field label="Referência da evidência"><input required name="evidence" /></Field>
      <Field label="Custo (EUR)"><input name="cost" type="number" step="0.01" min="0" defaultValue={0} /></Field>
      <label className="check"><input name="relevant" type="checkbox" defaultChecked={previous?.roleRelevant} /> Relevante para a função</label>
      <Feedback value={action.feedback} />
      <div className="form-actions"><button className="btn primary" disabled={action.busy}>Registar</button></div>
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
    { value: 'por-validar', label: 'Por validar', code: 'PENDING' },
    { value: 'validadas', label: 'Validadas', code: 'VALIDATED' },
    { value: 'rejeitadas', label: 'Rejeitadas', code: 'REJECTED' },
    { value: 'todas', label: 'Todas', code: '' },
  ]
  const current = options.find(option => option.value === tab)?.code
  const rows = all.filter(item => !current || item.validationState === current)
  const validate = (items: Certification[], decision: 'VALIDATED' | 'REJECTED', clear?: () => void) => void action.run(async () => {
    const outcome = await runBatch(items, row =>
      learningHubApi.validateCertification(session, row.certificationId, decision, row.roleRelevant))
    result.retry()
    clear?.()
    if (outcome.errors.length) throw new Error(`${outcome.succeeded} registadas · ${outcome.errors.length} falharam. ${outcome.errors[0]}`)
    return `${outcome.succeeded} ${outcome.succeeded === 1 ? 'decisão registada' : 'decisões registadas'}.`
  })
  const validateActions = (items: Certification[], clear?: () => void) => <div className="actions">
    <button className="btn small-btn primary" disabled={action.busy} onClick={() => validate(items, 'VALIDATED', clear)}>{clear ? 'Validar selecionadas' : 'Validar'}</button>
    <button className="btn small-btn danger" disabled={action.busy} onClick={() => validate(items, 'REJECTED', clear)}>{clear ? 'Rejeitar selecionadas' : 'Rejeitar'}</button>
  </div>
  return <>
    <PageTitle title="Certificações" actions={!training && <button className="btn primary" onClick={() => setForm(null)}><Icon name="plus" size={16} /> Registar certificação</button>} />
    <Card>
      <Feedback value={action.feedback} />
      {!result.value ? <Loading {...result} /> : <>
        <StatusTabs label="Estado das certificações" value={tab} options={options.map(option => ({
          ...option, count: option.code ? all.filter(row => row.validationState === option.code).length : all.length,
        }))} onChange={value => filters.set({ estado: value, 'certificacoes.pagina': null })} />
        <DataTable scope="certificacoes" label="Certificações" rows={rows} rowId={row => row.certificationId}
          rowAttention={row => attentionOf(row.expiryStatus ?? row.compliance)}
          search={row => [row.name, row.employeeName, row.issuer, row.businessUnit].filter(Boolean).join(' ')}
          defaultSort={(a, b) => (a.daysToExpiry ?? Infinity) - (b.daysToExpiry ?? Infinity)}
          filters={training ? [{ key: 'bu', label: 'BU', value: row => row.businessUnit ?? '', options: tableOptions(all.map(row => row.businessUnit)) }] : undefined}
          emptyState={{ message: 'Não há certificações neste estado.', action: training
            ? <button className="btn small-btn" onClick={() => filters.set({ estado: 'todas' })}>Ver todas</button>
            : <button className="btn small-btn" onClick={() => setForm(null)}>Registar certificação</button> }}
          bulk={training ? { eligible: row => row.validationState === 'PENDING', actions: validateActions } : undefined}
          columns={[
            ...(training ? [{ key: 'pessoa', label: 'Colaborador', sort: (row: Certification) => row.employeeName,
              cell: (row: Certification) => <div className="tight-stack">{row.employeeName}<small className="muted">{row.businessUnit ?? 'Sem BU'}</small></div> }] : []),
            { key: 'nome', label: 'Certificação', sort: row => row.name, cell: row => <Truncate>{row.name}</Truncate> },
            { key: 'emissor', label: 'Emissor', sort: row => row.issuer, cell: row => row.issuer },
            { key: 'expira', label: 'Expiração', sort: row => row.expirationDate, cell: row => date(row.expirationDate) },
            { key: 'validacao', label: 'Validação', sort: row => row.validationState,
              cell: row => <ApiStatus value={row.validationState} label={row.validationState === 'PENDING' ? 'Em validação' : undefined} /> },
            { key: 'estado', label: 'Estado do prazo', sort: row => row.daysToExpiry, cell: row => {
              const expired = row.expiryStatus === 'NON_COMPLIANT'
              const hint = expired ? `Expirou a ${date(row.expirationDate)}` : dayHint(row.daysToExpiry)
              return <ApiStatus value={row.expiryStatus ?? row.compliance} hint={[hint, row.validationState === 'PENDING' ? 'Aguarda validação da Formação' : null].filter(Boolean).join(' · ')} />
            } },
            { key: 'acoes', label: 'Ações', cell: row => training && row.validationState === 'PENDING' ? validateActions([row])
              : !training && row.validationState === 'VALIDATED' ? <button className="btn small-btn" onClick={() => setForm(row)}>Renovar</button> : null },
          ]} />
      </>}
    </Card>
    {form !== undefined && <CertificationForm session={session} previous={form} close={() => setForm(undefined)} done={() => { setForm(undefined); result.retry() }} />}
  </>
}
