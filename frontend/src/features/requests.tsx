import { useState } from 'react'
import { Badge, Card, date, Empty, Field, formData, Icon, money, Overlay, PageTitle, Tile } from '../components/ui'
import { useApp } from '../data/context'
import { roleNames, stages, type Course, type Request } from '../data/model'

export function RequestForm({ course, onClose }: { course?: Course; onClose: () => void }) {
  const { data, run, busy } = useApp()
  const [kind, setKind] = useState<Request['kind']>('Course')
  const [courseId, setCourseId] = useState(course?.id ?? '')
  const selected = data.courses.find(item => item.id === courseId && item.active)
  return <Overlay title={course ? 'Pedir aprovação' : 'Novo pedido'} onClose={onClose}>
    <form className="form" onSubmit={async event => {
      const field = formData(event)
      if (await run({ type: 'request', input: {
        kind, courseId: kind === 'Course' ? courseId : null,
        title: kind === 'Course' ? selected?.title ?? '' : field('title'),
        cost: Number(field('cost')), hours: Number(field('hours')),
        justification: field('justification'), costCentre: field('costCentre'),
      } }, 'Pedido enviado para aprovação.')) onClose()
    }}>
      {!course && <Field label="Tipo de pedido"><select value={kind} onChange={event => setKind(event.target.value as Request['kind'])}>
        <option value="Course">Formação</option><option value="Certification">Certificação</option>
      </select></Field>}
      {kind === 'Course' && (course ? <p><strong>{course.title}</strong></p> : <Field label="Formação">
        <select required value={courseId} onChange={event => setCourseId(event.target.value)}>
          <option value="">Selecione uma formação</option>{data.courses.filter(item => item.active && item.cost > 0).map(item => <option key={item.id} value={item.id}>{item.title}</option>)}
        </select>
      </Field>)}
      {kind === 'Certification' && <Field label="Nome da certificação"><input name="title" required /></Field>}
      <div className="fields two" key={kind + (selected?.id ?? '')}>
        <Field label="Custo (EUR)"><input name="cost" min={kind === 'Certification' ? '0.01' : '0'} step="0.01" type="number" required defaultValue={kind === 'Course' ? selected?.cost : undefined} /></Field>
        <Field label="Duração (horas)"><input name="hours" min="0" step="any" type="number" required defaultValue={kind === 'Course' ? selected?.hours ?? undefined : undefined} /></Field>
      </div>
      <Field label="Justificação"><textarea rows={3} required name="justification" /></Field>
      <Field label="Centro de custo (opcional)"><input name="costCentre" /></Field>
      <div className="form-actions"><button type="button" className="btn" onClick={onClose}>Cancelar</button><button className="btn primary" disabled={busy}>Enviar pedido</button></div>
    </form>
  </Overlay>
}

function RequestStatus({ request }: { request: Request }) {
  return <Badge tone={request.status === 'Approved' ? 'green' : request.status === 'Rejected' ? 'red' : 'amber'}>
    {{ Pending: 'Pendente', Approved: 'Aprovado', Rejected: 'Rejeitado' }[request.status]}
  </Badge>
}

function RequestDetails({ request }: { request: Request }) {
  const applicable = request.cost ? stages : stages.slice(0, 2)
  return <>
    <div className="card-heading"><div><span className="muted small">{request.kind === 'Course' ? 'Formação' : 'Certificação'} · {date(request.submitted)}</span><h2>{request.title}</h2></div><RequestStatus request={request} /></div>
    <dl className="details">
      <dt>Colaborador</dt><dd>{request.personName}</dd>
      <dt>Custo</dt><dd>{money(request.cost)}</dd>
      <dt>Duração</dt><dd>{request.hours} h</dd>
      <dt>Centro de custo</dt><dd>{request.costCentre || '—'}</dd>
      <dt>Justificação</dt><dd>{request.justification}</dd>
    </dl>
    <h3>Cadeia de aprovação</h3>
    <ol className="timeline">{applicable.map(stage => {
      const decision = request.decisions.find(item => item.stage === stage)
      const tone = request.stage === stage ? 'amber' : decision?.decision === 'Approved' ? 'green' : decision ? 'red' : 'neutral'
      const label = decision ? decision.decision === 'Approved' ? 'Aprovado' : 'Rejeitado'
        : request.stage === stage ? 'A aguardar decisão' : request.status === 'Rejected' ? 'Encerrado' : 'Por iniciar'
      return <li className={tone} key={stage}><strong>{roleNames[stage]}</strong><span>{label}{decision && ` · ${date(decision.at)}`}</span>
        {decision?.comment && <small>{decision.comment}</small>}</li>
    })}</ol>
  </>
}

export function MyRequests() {
  const { data, go } = useApp()
  const [form, setForm] = useState(false)
  return <>
    <PageTitle title="Os meus pedidos" description="Acompanhe os pedidos de formação e certificação e as decisões de cada etapa." actions={<>
      <button className="btn" onClick={() => go('catalog')}>Abrir catálogo</button>
      <button className="btn primary" onClick={() => setForm(true)}><Icon name="plus" size={17} /> Novo pedido</button>
    </>} />
    {data.requests.length ? <div className="tile-grid two">{data.requests.map(request => <Card key={request.id}><RequestDetails request={request} /></Card>)}</div>
      : <Card><Empty>Ainda não tem pedidos registados.</Empty></Card>}
    {form && <RequestForm onClose={() => setForm(false)} />}
  </>
}

export function Approvals() {
  const { data, session, busy, run } = useApp()
  const [selected, setSelected] = useState<string>()
  const rows = data.requests.filter(request => request.status === 'Pending' && request.stage === session.role &&
    (session.role !== 'Finance' || request.cost > 0))
  const request = rows.find(row => row.id === selected) ?? rows[0]
  return <>
    <PageTitle title={session.role === 'Finance' ? 'Pedidos pagos' : 'Aprovações'} description="Reveja os pedidos que aguardam a decisão da sua etapa." />
    <div className="tile-grid two">
      <Tile label="A aguardar decisão" value={rows.length} icon="file" />
      <Tile label="Valor pendente" value={money(rows.reduce((total, row) => total + row.cost, 0))} icon="chart" />
    </div>
    <div className="split approvals-split">
      <Card title="Fila de pedidos">
        {!rows.length && <Empty>Não há pedidos pendentes para esta etapa.</Empty>}
        <div className="queue">{rows.map(row => <button key={row.id} className="queue-item" aria-pressed={request?.id === row.id}
          onClick={() => setSelected(row.id)}><span><strong>{row.title}</strong><small>{row.personName} · {money(row.cost)}</small></span><Icon name="chevron" size={16} /></button>)}</div>
      </Card>
      {request && <Card key={request.id}>
        <RequestDetails request={request} />
        <form className="form" onSubmit={async event => {
          const decision = (event.nativeEvent as SubmitEvent).submitter?.getAttribute('value')
          const field = formData(event)
          if (decision !== 'Approved' && decision !== 'Rejected') return
          if (await run({ type: 'decide', id: request.id, decision, comment: field('comment') }, 'Decisão registada.')) setSelected(undefined)
        }}>
          <Field label="Comentário (opcional)"><textarea rows={3} name="comment" /></Field>
          <div className="form-actions"><button className="btn danger" value="Rejected" disabled={busy}>Rejeitar</button>
            <button className="btn primary" value="Approved" disabled={busy}>Aprovar</button></div>
        </form>
      </Card>}
    </div>
  </>
}
