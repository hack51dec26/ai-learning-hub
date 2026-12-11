import { useState } from 'react'
import { Badge, Card, date, Empty, Field, formData, Icon, metricValue, Overlay, PageTitle, ProviderMark, Table } from '../components/ui'
import { useApp } from '../data/context'
import { providers, type Provider, type Settings as Rules } from '../data/model'

export function Notifications() {
  const { data, run, busy } = useApp()
  return <>
    <PageTitle title="Notificações" description="Acompanhe novas atribuições, lembretes e decisões." actions={
      data.notifications.some(item => !item.read) && <button className="btn" disabled={busy} onClick={() => void run({ type: 'readNotifications' })}>Marcar todas como lidas</button>} />
    <Card>
      {!data.notifications.length && <Empty>Sem notificações nesta sessão.</Empty>}
      <div className="notice-list">{data.notifications.map(item => <article key={item.id}>
        <span className="tile-icon"><Icon name="bell" size={18} /></span>
        <div><h3>{item.title} {!item.read && <Badge tone="green">Nova</Badge>}</h3><p>{item.detail}</p></div>
        <time dateTime={item.at} className="small muted">{date(item.at)}</time>
      </article>)}</div>
    </Card>
  </>
}

export function Imports() {
  const { data, upload, busy, api } = useApp()
  const [selected, setSelected] = useState('')
  const [file, setFile] = useState<File>()
  const [provider, setProvider] = useState<Provider>('IFCAM')
  const result = data.imports.find(row => row.id === selected) ?? data.imports[0]
  return <>
    <PageTitle title="Importações" description="Carregue ficheiros de atividade e consulte os diagnósticos de cada importação." />
    {api.demo && <p className="info-message">A importação de ficheiros de fornecedor fica disponível ao ligar a API Java.</p>}
    <div className="split dashboard-split">
      <Card title="Nova importação">
        <form className="form" onSubmit={async event => {
          event.preventDefault()
          const form = event.currentTarget
          if (file && await upload(provider, file)) { form.reset(); setFile(undefined); setSelected('') }
        }}>
          <Field label="Fornecedor"><select value={provider} onChange={event => setProvider(event.target.value as Provider)}>{providers.map(item => <option key={item}>{item}</option>)}</select></Field>
          <Field label="Ficheiro CSV"><input type="file" accept=".csv,text/csv" required onChange={event => setFile(event.target.files?.[0])} /></Field>
          <div className="form-actions"><button className="btn primary" disabled={!file || busy || api.demo}><Icon name="upload" size={17} /> Importar</button></div>
        </form>
      </Card>
      <Card title="Histórico de importações">
        {!data.imports.length && <Empty>Sem importações registadas.</Empty>}
        <div className="queue">{data.imports.map(row => <button className="queue-item" key={row.id} aria-pressed={result?.id === row.id}
          onClick={() => setSelected(row.id)}><ProviderMark provider={row.provider} /><span><strong>{row.file}</strong><small>{row.provider} · {date(row.at)}</small></span><Icon name="chevron" size={16} /></button>)}</div>
      </Card>
    </div>
    {result && <Card title={`Diagnóstico · ${result.file}`}>
      <dl className="details"><dt>Novos registos</dt><dd>{result.added}</dd><dt>Conclusões</dt><dd>{result.completed}</dd>
        <dt>Horas observadas</dt><dd>{metricValue({ value: result.observedHours, format: 'hours' })}</dd></dl>
      <Table headers={['Linha de origem', 'Gravidade', 'Diagnóstico']} empty="Sem problemas identificados." rows={result.diagnostics.map((row, index) => ({
        id: `${row.row}-${index}`, cells: [row.row, row.severity, row.detail],
      }))} />
    </Card>}
  </>
}

export function Ifcam() {
  const { data, api, busy, run, download } = useApp()
  const sync = data.sync
  return <>
    <PageTitle title="Diretório IFCAM" description="Gere o ficheiro de diretório na data de referência e reveja as alterações."
      actions={<button className="btn primary" disabled={busy || api.demo} onClick={() => void run({ type: 'sync' }, 'Sincronização concluída.')}>
        <Icon name="sync" size={17} /> {sync ? 'Gerar novamente' : 'Gerar ficheiro'}</button>} />
    {api.demo && <p className="info-message">A geração do CSV IFCAM e do relatório de mudanças requer a API Java e os dados de origem.</p>}
    {sync ? <Card title={`Relatório de mudanças · ${date(sync.referenceDate)}`} action={<div className="actions">
      <button className="btn small-btn" disabled={busy} onClick={() => void download('directory', 'ifcam-diretorio.csv', sync.id)}><Icon name="download" size={16} /> Diretório CSV</button>
      <button className="btn small-btn" disabled={busy} onClick={() => void download('changes', 'ifcam-relatorio.csv', sync.id)}><Icon name="download" size={16} /> Relatório CSV</button>
    </div>}>
      <Table headers={['Tipo', 'ExternalId', 'Campo', 'Anterior', 'Atual']} rows={sync.changes.map(row => ({
        id: row.id, cells: [<Badge>{row.action}</Badge>, row.externalId, row.field, row.previous, row.current],
      }))} />
    </Card> : <Card><Empty>Sem sincronizações registadas.</Empty></Card>}
  </>
}

const settingsFields: { key: keyof Rules; label: string; type: string }[] = [
  { key: 'referenceDate', label: 'Data de referência', type: 'date' },
  { key: 'reportingStart', label: 'Início do período de reporte', type: 'date' },
  { key: 'movementDate', label: 'Data efetiva dos movimentos', type: 'date' },
  { key: 'shortHours', label: 'Limite de duração de formação curta (horas)', type: 'number' },
  { key: 'shortWarning', label: 'Aviso para formações curtas (dias)', type: 'number' },
  { key: 'longWarning', label: 'Aviso para formações longas (dias)', type: 'number' },
  { key: 'certificationWarning', label: 'Aviso de expiração de certificações (dias)', type: 'number' },
  { key: 'trainingApprover', label: 'Responsável de Formação', type: 'email' },
  { key: 'financeApprover', label: 'Responsável de Financeiro', type: 'email' },
]

export function Settings() {
  const { data, api, run, busy } = useApp()
  const [confirm, setConfirm] = useState(false)
  const settings = data.settings
  return <>
    <PageTitle title="Regras" description="Defina a data de referência, os prazos de aviso e os responsáveis de aprovação." />
    {api.demo && <p className="info-message">A demonstração guarda os parâmetros neste navegador. O recálculo de compliance requer a API Java.</p>}
    {settings ? <Card className="wizard" title="Parâmetros de negócio">
      <form className="form" key={JSON.stringify(settings)} onSubmit={event => {
        const field = formData(event)
        const input = {
          referenceDate: field('referenceDate'), reportingStart: field('reportingStart'), movementDate: field('movementDate'),
          shortHours: Number(field('shortHours')), shortWarning: Number(field('shortWarning')), longWarning: Number(field('longWarning')),
          certificationWarning: Number(field('certificationWarning')), trainingApprover: field('trainingApprover'), financeApprover: field('financeApprover'),
        }
        void run({ type: 'settings', input }, 'Parâmetros guardados.')
      }}>
        <div className="fields two">{settingsFields.map(item => <Field label={item.label} key={item.key}><input required
          defaultValue={settings[item.key]} name={item.key} type={item.type} min={item.type === 'number' ? 0 : undefined}
          step={item.key === 'shortHours' ? 'any' : undefined} /></Field>)}</div>
        <div className="form-actions"><button type="button" className="btn" disabled={busy} onClick={() => setConfirm(true)}>Restaurar valores iniciais</button>
          <button className="btn primary" disabled={busy}>Guardar regras</button></div>
      </form>
    </Card> : <Card><Empty>Parâmetros indisponíveis.</Empty></Card>}
    {confirm && <Overlay title="Restaurar valores iniciais" onClose={() => setConfirm(false)}>
      <p>Os parâmetros guardados serão substituídos pelos valores iniciais.</p>
      <div className="form-actions"><button className="btn" onClick={() => setConfirm(false)}>Cancelar</button>
        <button className="btn primary" disabled={busy} onClick={async () => { if (await run({ type: 'settings', input: null }, 'Valores iniciais restaurados.')) setConfirm(false) }}>Restaurar</button></div>
    </Overlay>}
  </>
}

export function Audit() {
  const { data, busy, download } = useApp()
  const [action, setAction] = useState('')
  const actions = [...new Set(data.audit.map(row => row.action))].sort()
  return <>
    <PageTitle title="Auditoria" description="Consulte os eventos e exporte os resultados disponíveis para a sua sessão." actions={<>
      <button className="btn" disabled={busy} onClick={() => void download('audit', 'auditoria.csv')}><Icon name="download" size={16} /> Auditoria CSV</button>
      <button className="btn primary" disabled={busy} onClick={() => void download('learning', 'formacao-compliance.csv')}><Icon name="download" size={16} /> Formação e compliance CSV</button>
    </>} />
    <Card>
      <Field label="Tipo de ação"><select value={action} onChange={event => setAction(event.target.value)}>
        <option value="">Todas</option>{actions.map(item => <option key={item}>{item}</option>)}</select></Field>
      <Table headers={['Quando', 'Quem', 'Ação', 'Alvo', 'Detalhe']} rows={data.audit.filter(row => !action || row.action === action).map(row => ({
        id: row.id, cells: [<time dateTime={row.at}>{date(row.at)} {row.at.slice(11, 16)}</time>, row.actor, row.action, row.target, row.detail],
      }))} />
    </Card>
  </>
}
