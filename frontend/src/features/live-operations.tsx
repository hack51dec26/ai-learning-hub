import { useEffect, useState } from 'react'
import { Card, count, date, Field, formData, Icon, PageTitle, Progress, Tile, Truncate } from '../components/ui'
import { learningHubApi } from '../data/gateway'
import type { IfcamRun, ProviderCode } from '../data/api-contracts'
import { Feedback, labelOf, Loading, localRate, Pagination, saveDownload, type SessionProps, useAction, useLoad } from './api-view'
import { ProviderOptions } from './live-catalog'
import { DataTable, FilterChips, StatusTabs, tableOptions } from '../components/data-table'
import { routeHref, useFilters } from '../data/navigation'
import { ApiStatus, attentionOf } from './status'

const sources: Record<string, string> = {
  HR_REGISTER: 'Registo de RH', IFCAM_STRUCTURE: 'Estrutura IFCAM', PIFOR_LIST: 'Lista PIFOR', IFCAM_SPEC: 'Especificação IFCAM',
  IFCAM_DIRECTORY_PREVIOUS: 'Diretório IFCAM anterior', CONTRACT_HISTORY: 'Histórico contratual', MOVEMENTS: 'Movimentos de RH',
  CATALOGUE: 'Catálogo', PIFOR_MAPPING: 'Mapeamento PIFOR', ASSIGNMENTS: 'Atribuições', REQUESTS: 'Pedidos',
  APPROVALS: 'Aprovações', CERTIFICATIONS: 'Certificações', PLATFORM_ACCESS: 'Acesso a plataformas',
  SUPPLEMENTARY_ACTIVITY: 'Atividade complementar', LEARNING_PATHS: 'Percursos de aprendizagem',
  LEARNING_PATH_ASSIGNMENTS: 'Atribuições de percursos', IFCAM_ACTIVITY: 'Atividade IFCAM',
  LINKEDIN_ACTIVITY: 'Atividade LinkedIn', PLURALSIGHT_ACTIVITY: 'Atividade Pluralsight',
  IFCAM: 'IFCAM', LINKEDIN: 'LinkedIn', PLURALSIGHT: 'Pluralsight',
}
const sourceName = (code: string) => sources[code.toUpperCase()] ?? 'Outra origem'

function ImportDiagnostics({ session, batchId, severity }: SessionProps & { batchId: number; severity: string }) {
  const params = useFilters('diagnostico')
  const page = Math.max(0, Number(params.get('pagina')) || 0)
  const result = useLoad(signal => learningHubApi.diagnostics(session, batchId, page, signal, severity || undefined), `${batchId}:${page}:${severity}`)
  return <Card title={`Diagnóstico do lote ${batchId}`}>
    {result.value ? <>
      <DataTable scope="linhas" label="Diagnósticos" rows={result.value.items} rowId={row => String(row.diagnosticId)}
        rowAttention={row => attentionOf(row.severity)}
        search={row => row.message} emptyState={{ message: 'Não há diagnósticos nesta seleção.', action: <a className="btn small-btn" href={routeHref('imports')}>Voltar aos lotes</a> }}
        columns={[
          { key: 'linha', label: 'Linha', sort: row => row.sourceRow, cell: row => row.sourceRow },
          { key: 'gravidade', label: 'Gravidade', sort: row => row.severity, cell: row => <ApiStatus value={row.severity} /> },
          { key: 'descricao', label: 'Descrição', sort: row => row.message, cell: row => row.message },
        ]} />
      <Pagination result={result.value} change={index => params.set({ pagina: String(index) })} />
    </> : <Loading {...result} />}
  </Card>
}

export function LiveImports({ session }: SessionProps) {
  const params = useFilters()
  const batchId = Number(params.get('lote'))
  const tab = params.get('estado') || 'todos'
  const severity = params.get('gravidade')
  const batches = useLoad(signal => learningHubApi.imports(session, signal))
  const all = batches.value ?? []
  const withErrors = all.filter(row => (row.diagnosticsBySeverity?.ERROR ?? 0) > 0)
  const action = useAction()
  return <div className="stack">
    <PageTitle title="Importações" description="Carregue um extrato e consulte os diagnósticos registados." />
    <Card title="Nova importação">
      <form className="form" onSubmit={event => {
        event.preventDefault()
        const form = event.currentTarget
        const data = new FormData(form)
        const file = data.get('file')
        const provider = data.get('provider') as ProviderCode
        void action.run(async () => {
          if (!(file instanceof File) || !file.name.toLowerCase().endsWith('.csv') || file.size === 0 || file.size > 24 * 1024 * 1024) {
            throw new Error('Selecione um ficheiro CSV com até 24 MB.')
          }
          const report = await learningHubApi.importFile(session, provider, file)
          form.reset()
          params.set({ lote: String(report.importBatchId), gravidade: null, 'diagnostico.pagina': null })
          batches.retry()
          return report.fileAlreadyImported ? 'Este ficheiro já tinha sido importado.' : `Importação concluída. Linhas processadas: ${count(report.rows)}.`
        })
      }}>
        <div className="fields two">
          <Field label="Fornecedor"><select name="provider"><ProviderOptions /></select></Field>
          <Field label="Ficheiro CSV"><input name="file" required type="file" accept=".csv,text/csv" /></Field>
        </div>
        <Feedback value={action.feedback} />
        <div className="form-actions"><button className="btn primary" disabled={action.busy}><Icon name="upload" size={16} /> Importar</button></div>
      </form>
    </Card>
    <Card title="Histórico de importações">
      {batches.value ? <>
        <StatusTabs label="Estado das importações" value={tab} options={[
          { value: 'todos', label: 'Todas', count: all.length },
          { value: 'erros', label: 'Com erros', count: withErrors.length, attention: 'overdue' },
        ]} onChange={value => params.set({ estado: value, 'importacoes.pagina': null })} />
        <DataTable scope="importacoes" label="Histórico de importações" rows={tab === 'erros' ? withErrors : all}
          rowAttention={row => row.diagnosticsBySeverity?.ERROR ? 'overdue' : row.diagnosticsBySeverity?.WARNING ? 'at-risk' : undefined}
          search={row => row.fileName + ' ' + sourceName(row.fileKind)} rowId={row => String(row.importBatchId)} dateValue={row => row.importedAt.slice(0, 10)}
          emptyState={{ message: tab === 'erros' ? 'Não há importações com erros.' : 'Ainda não há importações.', action: <a className="btn small-btn" href={routeHref('imports')}>Ver importações</a> }}
          columns={[
            { key: 'ficheiro', label: 'Ficheiro', sort: row => row.fileName, cell: row => <button className="text-btn" onClick={() =>
              params.set({ lote: String(row.importBatchId), gravidade: null, 'diagnostico.pagina': null })}><Truncate>{row.fileName}</Truncate></button> },
            { key: 'origem', label: 'Origem', sort: row => sourceName(row.fileKind), cell: row => sourceName(row.fileKind) },
            { key: 'data', label: 'Data', sort: row => row.importedAt, cell: row => date(row.importedAt) },
            { key: 'linhas', label: 'Linhas', align: 'right', sort: row => row.rowCount, cell: row => row.rowCount },
            ...(['ERROR', 'WARNING'] as const).map(code => ({
              key: code, label: code === 'ERROR' ? 'Erros' : 'Avisos', align: 'right' as const,
              sort: (row: typeof all[number]) => row.diagnosticsBySeverity?.[code] ?? 0,
              cell: (row: typeof all[number]) => row.diagnosticsBySeverity?.[code] ? <button className="text-btn attention-count"
                data-attention={attentionOf(code)} aria-label={`Ver ${row.diagnosticsBySeverity[code]} ${code === 'ERROR' ? 'erros' : 'avisos'}`} onClick={() =>
                params.set({ lote: String(row.importBatchId), gravidade: code, 'diagnostico.pagina': null })}>{row.diagnosticsBySeverity[code]}</button> : '0',
            })),
            { key: 'estado', label: 'Estado', sort: row => row.status, cell: row => <ApiStatus value={row.status} /> },
          ]} />
      </> : <Loading {...batches} />}
    </Card>
    {batchId > 0 && <ImportDiagnostics key={batchId + ':' + severity} session={session} batchId={batchId} severity={severity} />}
  </div>
}

function IfcamChanges({ session, run }: SessionProps & { run: IfcamRun }) {
  const [page, setPage] = useState(0)
  const changes = useLoad(signal => learningHubApi.ifcamChanges(session, run.runId, page, signal), page)
  const action = useAction()
  const download = (name: 'export' | 'change-report') => void action.run(() => saveDownload(
    learningHubApi.download(session, `/ifcam/runs/${run.runId}/${name}.csv`), `ifcam-${name}-${run.runId}.csv`,
  ))
  return <Card title={`Sincronização de ${date(run.referenceDate)}`} action={<div className="actions">
    <button className="btn small-btn" disabled={action.busy} onClick={() => download('export')}>Diretório CSV</button>
    <button className="btn small-btn" disabled={action.busy} onClick={() => download('change-report')}>Relatório CSV</button>
  </div>}>
    <Feedback value={action.feedback} />
    {changes.value ? <>
      <DataTable scope="alteracoes" label="Alterações IFCAM" rows={changes.value.items}
        rowId={row => [row.externalId, row.field, row.action].join(':')}
        search={row => [row.externalId, labelOf(row.action), row.field].join(' ')}
        emptyState={{ message: 'Não há alterações neste relatório.' }}
        columns={[
          { key: 'id', label: 'ID externo', sort: row => row.externalId, cell: row => row.externalId },
          { key: 'acao', label: 'Ação', sort: row => row.action, cell: row => <ApiStatus value={row.action} /> },
          { key: 'campo', label: 'Campo', sort: row => row.field, cell: row => row.field },
          { key: 'anterior', label: 'Anterior', cell: row => row.before },
          { key: 'atual', label: 'Atual', cell: row => row.after },
        ]} />
      <Pagination result={changes.value} change={setPage} />
    </> : <Loading {...changes} />}
  </Card>
}

export function LiveIfcam({ session }: SessionProps) {
  const result = useLoad(signal => learningHubApi.ifcamRuns(session, signal))
  const [selected, setSelected] = useState<IfcamRun>()
  const [applyMovements, setApplyMovements] = useState(false)
  const action = useAction()
  return <div className="stack">
    <PageTitle title="Diretório IFCAM" description="Consulte as sincronizações, gere o diretório e descarregue os CSV." />
    <Card title="Sincronizações" action={<div className="actions">
      <label className="check"><input type="checkbox" checked={applyMovements} onChange={event => setApplyMovements(event.target.checked)} /> Aplicar movimentos de RH</label>
      <button className="btn primary" disabled={action.busy} onClick={() => void action.run(async () => {
        const run = await learningHubApi.ifcamSync(session, applyMovements)
        setSelected(run)
        result.retry()
        return 'Sincronização concluída.'
      })}><Icon name="sync" size={16} /> Gerar ficheiro</button>
    </div>}>
      <Feedback value={action.feedback} />
      {result.value ? <DataTable scope="sincronizacoes" label="Sincronizações" rows={result.value} rowId={row => String(row.runId)}
        emptyState={{ message: 'Ainda não há sincronizações. Gere o primeiro ficheiro para consultar o relatório.' }}
        columns={[
          { key: 'execucao', label: 'Execução', sort: row => row.runId, cell: row => <button className="text-btn" onClick={() => setSelected(row)}>#{row.runId}</button> },
          { key: 'referencia', label: 'Data de referência', sort: row => row.referenceDate, cell: row => date(row.referenceDate) },
          { key: 'inicio', label: 'Início', sort: row => row.startedAt, cell: row => date(row.startedAt) },
        ]} /> : <Loading {...result} />}
    </Card>
    {selected && <IfcamChanges key={selected.runId} session={session} run={selected} />}
  </div>
}

function useNotificationVersion(session: SessionProps['session']) {
  const [version, bump] = useState(0)
  useEffect(() => {
    const controller = new AbortController()
    let socket: WebSocket | undefined
    let retry: number | undefined
    async function connect() {
      try {
        const url = await learningHubApi.notificationSocketUrl(session, controller.signal)
        if (controller.signal.aborted) return
        socket = new WebSocket(url)
        socket.onmessage = event => {
          if (typeof event.data !== 'string') return
          try {
            const data = JSON.parse(event.data) as { event?: string }
            if (data.event === 'notification') bump(value => value + 1)
          } catch { /* Ignore messages outside the notifications contract. */ }
        }
        socket.onclose = () => { if (!controller.signal.aborted) retry = window.setTimeout(connect, 5000) }
      } catch {
        if (!controller.signal.aborted) retry = window.setTimeout(connect, 10000)
      }
    }
    void connect()
    return () => {
      controller.abort()
      window.clearTimeout(retry)
      socket?.close()
    }
  }, [session])
  return version
}

export function LiveNotifications({ session }: SessionProps) {
  const [page, setPage] = useState(0)
  const version = useNotificationVersion(session)
  const result = useLoad(signal => learningHubApi.notices(session, page, signal), `${page}:${version}`)
  const action = useAction()
  return <>
    <PageTitle title="Notificações" actions={<button className="btn" onClick={result.retry}><Icon name="sync" size={16} /> Atualizar</button>} />
    <Card>
      <Feedback value={action.feedback} />
      {result.value ? <>
        <DataTable scope="avisos" label="Notificações" rows={result.value.items} rowId={row => String(row.notificationId)}
          rowAttention={row => attentionOf(row.type)}
          search={row => row.message}
          emptyState={{ message: 'Não há novas notificações.', action: <button className="btn small-btn" onClick={result.retry}>Atualizar</button> }}
          columns={[
            { key: 'mensagem', label: 'Mensagem', sort: row => row.message, cell: row => attentionOf(row.type)
              ? <div className="tight-stack"><ApiStatus value={row.type} />{row.message}</div> : row.message },
            { key: 'data', label: 'Data', sort: row => row.createdAt, cell: row => date(row.createdAt) },
            { key: 'estado', label: 'Estado', sort: row => row.readAt ? 1 : 0, cell: row => <ApiStatus value={row.readAt ? 'READ' : 'UNREAD'} /> },
            { key: 'acao', label: 'Ação', cell: row => !row.readAt && <button className="btn small-btn" disabled={action.busy} onClick={() => void action.run(async () => {
              await learningHubApi.readNotice(session, row.notificationId)
              result.retry()
            })}>Marcar como lida</button> },
          ]} />
        <Pagination result={result.value} change={setPage} />
      </> : <Loading {...result} />}
    </Card>
  </>
}

export function LiveKpis({ session }: SessionProps) {
  const params = useFilters()
  const units = useLoad(signal => learningHubApi.population(session, signal))
  const filters = { from: params.get('inicio'), to: params.get('fim'), businessUnits: params.list('bu') }
  const result = useLoad(signal => learningHubApi.kpis(session, filters, signal), JSON.stringify(filters))
  const action = useAction()
  const kpis = result.value
  const download = (kind: 'learning' | 'compliance') => void action.run(() => {
    const query = new URLSearchParams()
    for (const bu of filters.businessUnits) query.append('businessUnits', bu)
    if (kind === 'learning' && filters.from) query.set('from', filters.from)
    if (kind === 'learning' && filters.to) query.set('to', filters.to)
    return saveDownload(learningHubApi.download(session, `/exports/${kind}.csv?${query}`), `${kind}.csv`)
  })
  return <div className="stack">
    <PageTitle title="Dashboard executivo" description={kpis ? `${date(kpis.from)} a ${date(kpis.to)} · Referência ${date(kpis.referenceDate)}` : undefined}
      actions={<><button className="btn" disabled={action.busy} onClick={() => download('learning')}>Exportar formações</button>
        <button className="btn" disabled={action.busy} onClick={() => download('compliance')}>Exportar compliance</button></>} />
    <Feedback value={action.feedback} />
    <Card>
      <div className="fields filters">
        <Field label="Data inicial"><input type="date" value={filters.from} onChange={event => params.set({ inicio: event.target.value })} /></Field>
        <Field label="Data final"><input type="date" value={filters.to} onChange={event => params.set({ fim: event.target.value })} /></Field>
      </div>
      <div className="spaced"><FilterChips fields={[{ key: 'bu', label: 'Business Unit', options: tableOptions(units.value?.byBusinessUnit.map(row => row.businessUnit) ?? []) }]}
        active={params.list} onChange={(key, values) => params.set({ [key]: values })} onClear={() => params.set({ bu: null })} /></div>
      {units.error && <Loading {...units} />}
    </Card>
    {!kpis ? <Card><Loading {...result} /></Card> : <>
      <div className="tile-grid three">
        <Tile label="População ativa" value={count(kpis.activePeople)} icon="users" />
        <Tile label="Pedidos de formação" value={count(kpis.trainingRequests)} icon="file" />
        <Tile label="Formações implementadas" value={count(kpis.implementedTrainings)} detail={localRate(kpis.implementationRate.display)} icon="check" />
        <div title="Soma das horas registadas pelos fornecedores. A média usa todos os colaboradores ativos do âmbito selecionado.">
          <Tile label="Horas observadas" value={kpis.totalTrainingHours.total === null ? '—' : count(kpis.totalTrainingHours.total)} detail={`Média ${kpis.averageTrainingHours.display}`} icon="clock" />
        </div>
        <Tile label="Cursos distintos" value={count(kpis.distinctCourses)} detail={`${count(kpis.individualParticipations)} participações`} icon="book" />
        <Tile label="Taxa de compliance de colaboradores" value={localRate(kpis.compliance.rates.employee.display)} icon="award" />
      </div>
      <Card title="Compliance por Business Unit">
        <DataTable scope="taxas" label="Compliance por BU" rows={Object.entries(kpis.compliance.byBusinessUnit).map(([bu, rates]) => ({ bu, rate: rates.employee }))}
          rowId={row => row.bu} search={row => row.bu} defaultSort={(a, b) => (a.rate.percent ?? Infinity) - (b.rate.percent ?? Infinity)}
          emptyState={{ message: 'Não há Business Units no âmbito selecionado.' }}
          columns={[
            { key: 'bu', label: 'BU', sort: row => row.bu, cell: row => row.bu === 'Unknown' ? 'Sem BU' : row.bu },
            { key: 'taxa', label: 'Taxa', sort: row => row.rate.percent, cell: row => row.rate.percent === null ? <ApiStatus label="N/A" />
              : <span className={`inline-progress ${row.rate.percent === 0 ? 'zero-rate' : ''}`}><Progress value={row.rate.percent} label={`Taxa de ${row.bu}`} />
                {localRate(row.rate.display)}</span> },
            { key: 'conformes', label: 'Em conformidade', align: 'right', sort: row => row.rate.numerator, cell: row => row.rate.numerator },
            { key: 'ativos', label: 'Ativos elegíveis', align: 'right', sort: row => row.rate.denominator, cell: row => row.rate.denominator },
          ]} />
      </Card>
      <Card title="Cobertura dos fornecedores">
        <DataTable scope="cobertura" label="Cobertura dos fornecedores" rows={kpis.coverage} rowId={row => row.provider}
          emptyState={{ message: 'Não há cobertura no período selecionado.' }}
          columns={[
            { key: 'fornecedor', label: 'Fornecedor', sort: row => row.provider, cell: row => labelOf(row.provider) },
            { key: 'registos', label: 'Registos', align: 'right', sort: row => row.records, cell: row => count(row.records) },
            { key: 'primeira', label: 'Primeira atividade', sort: row => row.firstActivity, cell: row => date(row.firstActivity) },
            { key: 'ultima', label: 'Última atividade', sort: row => row.lastActivity, cell: row => date(row.lastActivity) },
            { key: 'cobertura', label: 'Cobertura', cell: row => row.note },
          ]} />
      </Card>
    </>}
  </div>
}
