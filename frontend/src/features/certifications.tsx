import { useState } from 'react'
import { Badge, Card, date, Field, formData, Icon, Overlay, PageTitle, Status, Table } from '../components/ui'
import { useApp } from '../data/context'
import type { Certification } from '../data/model'

function CertificationForm({ renews, onClose }: { renews: Certification | null; onClose: () => void }) {
  const { run, busy } = useApp()
  const [obtained, setObtained] = useState('')
  return <Overlay title={renews ? 'Registar renovação' : 'Registar certificação'} onClose={onClose}>
    <form className="form" onSubmit={async event => {
      const field = formData(event)
      if (await run({ type: 'certify', input: {
        name: field('name'), issuer: field('issuer'), obtained: field('obtained'), expiry: field('expiry'),
        relevant: field('relevant') === 'on', evidence: field('evidence'), renews: renews?.id ?? null,
      } }, 'Certificação enviada para validação.')) onClose()
    }}>
      {renews && <p className="muted">Renovação de {renews.name} · expira em {date(renews.expiry)}</p>}
      <Field label="Nome"><input name="name" required defaultValue={renews?.name} /></Field>
      <Field label="Emissor"><input name="issuer" required defaultValue={renews?.issuer} /></Field>
      <div className="fields two">
        <Field label="Data de obtenção"><input name="obtained" required type="date" value={obtained} onChange={event => setObtained(event.target.value)} /></Field>
        <Field label="Data de expiração"><input name="expiry" required type="date" min={obtained || undefined} /></Field>
      </div>
      <label className="check"><input name="relevant" type="checkbox" defaultChecked={renews?.relevant} /> Relevante para a função</label>
      <Field label="Referência da evidência"><input name="evidence" required placeholder="Ex.: evidence://CERT001" /></Field>
      <div className="form-actions"><button className="btn" type="button" onClick={onClose}>Cancelar</button><button className="btn primary" disabled={busy}>Enviar para validação</button></div>
    </form>
  </Overlay>
}

export function Certifications() {
  const { data, session, busy, run, go, params } = useApp()
  const training = session.role === 'Training'
  const [renewal, setRenewal] = useState<Certification | null | undefined>(undefined)
  const filter = params.get('state') ?? (training ? 'Pending' : 'All')
  const rows = data.certifications.filter(row => (filter === 'All' || row.state === filter) && (training || row.personId === session.personId))
  return <>
    <PageTitle title={training ? 'Validar certificações' : 'Certificações'} description={training ? 'Reveja as evidências e valide os registos dos colaboradores.' : 'Registe certificações, acompanhe a validação e consulte as datas de expiração.'}
      actions={!training && <><button className="btn" onClick={() => go('requests')}>Pedir certificação paga</button><button className="btn primary" onClick={() => setRenewal(null)}><Icon name="plus" size={17} /> Registar certificação</button></>} />
    <Card>
      <Field label="Estado de validação"><select value={filter} onChange={event => go('certifications', { state: event.target.value })}>
        <option value="All">Todos</option><option value="Pending">Pendentes</option><option value="Validated">Validadas</option><option value="Rejected">Rejeitadas</option>
      </select></Field>
      <Table headers={['Certificação', training ? 'Colaborador' : 'Emissor', 'Expira', 'Estado', 'Ações']} rows={rows.map(row => ({
        id: row.id,
        cells: [
          <><strong>{row.name}</strong><div className="small muted">{row.evidence}{row.renews && ' · Renovação'} · {row.relevant ? 'Relevante' : 'Sem relevância para a função'}</div></>,
          training ? row.personName : row.issuer, date(row.expiry),
          <div className="cell-status"><Badge tone={row.state === 'Validated' ? 'green' : row.state === 'Rejected' ? 'red' : 'amber'}>{{ Pending: 'Pendente', Validated: 'Validada', Rejected: 'Rejeitada' }[row.state]}</Badge>
            {row.compliance && <Status value={row.compliance} />}</div>,
          training && row.state === 'Pending' ? <div className="actions">
            <button className="btn small-btn primary" disabled={busy} onClick={() => void run({ type: 'validate', id: row.id, state: 'Validated' }, 'Certificação validada.')}>Validar</button>
            <button className="btn small-btn danger" disabled={busy} onClick={() => void run({ type: 'validate', id: row.id, state: 'Rejected' }, 'Certificação rejeitada.')}>Rejeitar</button>
          </div> : !training && row.state === 'Validated' ? <button className="btn small-btn" onClick={() => setRenewal(row)}>Renovar</button> : null,
        ],
      }))} />
    </Card>
    {renewal !== undefined && <CertificationForm renews={renewal} onClose={() => setRenewal(undefined)} />}
  </>
}
