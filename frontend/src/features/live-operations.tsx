import { useEffect, useState } from 'react'
import { Card, count, date, Field, formData, Icon, PageTitle, Progress, Tile, Truncate } from '../components/ui'
import { learningHubApi } from '../data/gateway'
import type { IfcamRun, ProviderCode } from '../data/api-contracts'
import { Feedback, labelOf, Loading, Pagination, saveDownload, type SessionProps, useAction, useLoad } from './api-view'
import { ProviderOptions } from './live-catalog'
import { DataTable, FilterChips, StatusTabs, tableOptions } from '../components/data-table'
import { routeHref, useFilters } from '../data/navigation'
import { ApiStatus, attentionOf } from './status'

const sources: Record<string, string> = {
  HR_REGISTER: 'HR register', IFCAM_STRUCTURE: 'IFCAM structure', PIFOR_LIST: 'PIFOR list', IFCAM_SPEC: 'IFCAM specification',
  IFCAM_DIRECTORY_PREVIOUS: 'Previous IFCAM directory', CONTRACT_HISTORY: 'Contract history', MOVEMENTS: 'HR movements',
  CATALOGUE: 'Catalogue', PIFOR_MAPPING: 'PIFOR mapping', ASSIGNMENTS: 'Assignments', REQUESTS: 'Requests',
  APPROVALS: 'Approvals', CERTIFICATIONS: 'Certifications', PLATFORM_ACCESS: 'Platform access',
  SUPPLEMENTARY_ACTIVITY: 'Supplementary activity', LEARNING_PATHS: 'Learning paths',
  LEARNING_PATH_ASSIGNMENTS: 'Learning path assignments', IFCAM_ACTIVITY: 'IFCAM activity',
  LINKEDIN_ACTIVITY: 'LinkedIn activity', PLURALSIGHT_ACTIVITY: 'Pluralsight activity',
  IFCAM: 'IFCAM', LINKEDIN: 'LinkedIn', PLURALSIGHT: 'Pluralsight',
}
const sourceName = (code: string) => sources[code.toUpperCase()] ?? 'Other source'

function ImportDiagnostics({ session, batchId, severity }: SessionProps & { batchId: number; severity: string }) {
  const params = useFilters('diagnostico')
  const page = Math.max(0, Number(params.get('pagina')) || 0)
  const result = useLoad(signal => learningHubApi.diagnostics(session, batchId, page, signal, severity || undefined), `${batchId}:${page}:${severity}`)
  return <Card title={`Batch diagnostics ${batchId}`}>
    {result.value ? <>
      <DataTable scope="linhas" label="Diagnostics" rows={result.value.items} rowId={row => String(row.diagnosticId)}
        rowAttention={row => attentionOf(row.severity)}
        search={row => row.message} emptyState={{ message: 'There are no diagnostics for this selection.', action: <a className="btn small-btn" href={routeHref('imports')}>Back to batches</a> }}
        columns={[
          { key: 'linha', label: 'Row', sort: row => row.sourceRow, cell: row => row.sourceRow },
          { key: 'gravidade', label: 'Severity', sort: row => row.severity, cell: row => <ApiStatus value={row.severity} /> },
          { key: 'descricao', label: 'Description', sort: row => row.message, cell: row => row.message },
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
    <PageTitle title="Imports" description="Upload an extract and review import diagnostics." />
    <Card title="New import">
      <form className="form" onSubmit={event => {
        event.preventDefault()
        const form = event.currentTarget
        const data = new FormData(form)
        const file = data.get('file')
        const provider = data.get('provider') as ProviderCode
        void action.run(async () => {
          if (!(file instanceof File) || !file.name.toLowerCase().endsWith('.csv') || file.size === 0 || file.size > 24 * 1024 * 1024) {
            throw new Error('Choose a CSV file up to 24 MB.')
          }
          const report = await learningHubApi.importFile(session, provider, file)
          form.reset()
          params.set({ lote: String(report.importBatchId), gravidade: null, 'diagnostico.pagina': null })
          batches.retry()
          return report.fileAlreadyImported ? 'This file has already been imported.' : `Import complete. Rows processed: ${count(report.rows)}.`
        })
      }}>
        <div className="fields two">
          <Field label="Provider"><select name="provider"><ProviderOptions /></select></Field>
          <Field label="CSV file"><input name="file" required type="file" accept=".csv,text/csv" /></Field>
        </div>
        <Feedback value={action.feedback} />
        <div className="form-actions"><button className="btn primary" disabled={action.busy}><Icon name="upload" size={16} /> Import</button></div>
      </form>
    </Card>
    <Card title="Import history">
      {batches.value ? <>
        <StatusTabs label="Import status" value={tab} options={[
          { value: 'todos', label: 'All', count: all.length },
          { value: 'errors', label: 'With errors', count: withErrors.length, attention: 'overdue' },
        ]} onChange={value => params.set({ estado: value, 'importacoes.pagina': null })} />
        <DataTable scope="importacoes" label="Import history" rows={tab === 'errors' ? withErrors : all}
          rowAttention={row => row.diagnosticsBySeverity?.ERROR ? 'overdue' : row.diagnosticsBySeverity?.WARNING ? 'at-risk' : undefined}
          search={row => row.fileName + ' ' + sourceName(row.fileKind)} rowId={row => String(row.importBatchId)} dateValue={row => row.importedAt.slice(0, 10)}
          emptyState={{ message: tab === 'errors' ? 'No imports have errors.' : 'No imports yet.', action: <a className="btn small-btn" href={routeHref('imports')}>View imports</a> }}
          columns={[
            { key: 'ficheiro', label: 'File', sort: row => row.fileName, cell: row => <button className="text-btn" onClick={() =>
              params.set({ lote: String(row.importBatchId), gravidade: null, 'diagnostico.pagina': null })}><Truncate>{row.fileName}</Truncate></button> },
            { key: 'origem', label: 'Source', sort: row => sourceName(row.fileKind), cell: row => sourceName(row.fileKind) },
            { key: 'data', label: 'Date', sort: row => row.importedAt, cell: row => date(row.importedAt) },
            { key: 'linhas', label: 'Rows', align: 'right', sort: row => row.rowCount, cell: row => row.rowCount },
            ...(['ERROR', 'WARNING'] as const).map(code => ({
              key: code, label: code === 'ERROR' ? 'Errors' : 'Warnings', align: 'right' as const,
              sort: (row: typeof all[number]) => row.diagnosticsBySeverity?.[code] ?? 0,
              cell: (row: typeof all[number]) => row.diagnosticsBySeverity?.[code] ? <button className="text-btn attention-count"
                data-attention={attentionOf(code)} aria-label={`View ${row.diagnosticsBySeverity[code]} ${code === 'ERROR' ? 'errors' : 'warnings'}`} onClick={() =>
                params.set({ lote: String(row.importBatchId), gravidade: code, 'diagnostico.pagina': null })}>{row.diagnosticsBySeverity[code]}</button> : '0',
            })),
            { key: 'estado', label: 'Status', sort: row => row.status, cell: row => <ApiStatus value={row.status} /> },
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
  return <Card title={`Synchronisation on ${date(run.referenceDate)}`} action={<div className="actions">
    <button className="btn small-btn" disabled={action.busy} onClick={() => download('export')}>Directory CSV</button>
    <button className="btn small-btn" disabled={action.busy} onClick={() => download('change-report')}>Report CSV</button>
  </div>}>
    <Feedback value={action.feedback} />
    {changes.value ? <>
      <DataTable scope="alteracoes" label="IFCAM changes" rows={changes.value.items}
        rowId={row => [row.externalId, row.field, row.action].join(':')}
        search={row => [row.externalId, labelOf(row.action), row.field].join(' ')}
        emptyState={{ message: 'This report contains no changes.' }}
        columns={[
          { key: 'id', label: 'ID externo', sort: row => row.externalId, cell: row => row.externalId },
          { key: 'acao', label: 'Action', sort: row => row.action, cell: row => <ApiStatus value={row.action} /> },
          { key: 'campo', label: 'Field', sort: row => row.field, cell: row => row.field },
          { key: 'anterior', label: 'Previous', cell: row => row.before },
          { key: 'atual', label: 'Current', cell: row => row.after },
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
    <PageTitle title="IFCAM directory" description="View synchronisation runs, generate the directory and download CSV files." />
    <Card title="Synchronisation runs" action={<div className="actions">
      <label className="check"><input type="checkbox" checked={applyMovements} onChange={event => setApplyMovements(event.target.checked)} /> Apply HR movements</label>
      <button className="btn primary" disabled={action.busy} onClick={() => void action.run(async () => {
        const run = await learningHubApi.ifcamSync(session, applyMovements)
        setSelected(run)
        result.retry()
        return 'Synchronisation complete.'
      })}><Icon name="sync" size={16} /> Generate file</button>
    </div>}>
      <Feedback value={action.feedback} />
      {result.value ? <DataTable scope="sincronizacoes" label="Synchronisation runs" rows={result.value} rowId={row => String(row.runId)}
        emptyState={{ message: 'No synchronisation runs yet. Generate the first file to view its report.' }}
        columns={[
          { key: 'execucao', label: 'Run', sort: row => row.runId, cell: row => <button className="text-btn" onClick={() => setSelected(row)}>#{row.runId}</button> },
          { key: 'referencia', label: 'Reference date', sort: row => row.referenceDate, cell: row => date(row.referenceDate) },
          { key: 'inicio', label: 'Start', sort: row => row.startedAt, cell: row => date(row.startedAt) },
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
    <PageTitle title="Notifications" actions={<button className="btn" onClick={result.retry}><Icon name="sync" size={16} /> Refresh</button>} />
    <Card>
      <Feedback value={action.feedback} />
      {result.value ? <>
        <DataTable scope="warnings" label="Notifications" rows={result.value.items} rowId={row => String(row.notificationId)}
          rowAttention={row => attentionOf(row.type)}
          search={row => row.message}
          emptyState={{ message: 'No new notifications.', action: <button className="btn small-btn" onClick={result.retry}>Refresh</button> }}
          columns={[
            { key: 'mensagem', label: 'Message', sort: row => row.message, cell: row => attentionOf(row.type)
              ? <div className="tight-stack"><ApiStatus value={row.type} />{row.message}</div> : row.message },
            { key: 'data', label: 'Date', sort: row => row.createdAt, cell: row => date(row.createdAt) },
            { key: 'estado', label: 'Status', sort: row => row.readAt ? 1 : 0, cell: row => <ApiStatus value={row.readAt ? 'READ' : 'UNREAD'} /> },
            { key: 'acao', label: 'Action', cell: row => !row.readAt && <button className="btn small-btn" disabled={action.busy} onClick={() => void action.run(async () => {
              await learningHubApi.readNotice(session, row.notificationId)
              result.retry()
            })}>Mark as read</button> },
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
    <PageTitle title="Executive dashboard" description={kpis ? `${date(kpis.from)} a ${date(kpis.to)} · Reference date ${date(kpis.referenceDate)}` : undefined}
      actions={<><button className="btn" disabled={action.busy} onClick={() => download('learning')}>Export training</button>
        <button className="btn" disabled={action.busy} onClick={() => download('compliance')}>Export compliance</button></>} />
    <Feedback value={action.feedback} />
    <Card>
      <div className="fields filters">
        <Field label="Start date"><input type="date" value={filters.from} onChange={event => params.set({ inicio: event.target.value })} /></Field>
        <Field label="End date"><input type="date" value={filters.to} onChange={event => params.set({ fim: event.target.value })} /></Field>
      </div>
      <div className="spaced"><FilterChips fields={[{ key: 'bu', label: 'Business Unit', options: tableOptions(units.value?.byBusinessUnit.map(row => row.businessUnit) ?? []) }]}
        active={params.list} onChange={(key, values) => params.set({ [key]: values })} onClear={() => params.set({ bu: null })} /></div>
      {units.error && <Loading {...units} />}
    </Card>
    {!kpis ? <Card><Loading {...result} /></Card> : <>
      <div className="tile-grid three">
        <Tile label="Active employees" value={count(kpis.activePeople)} icon="users" />
        <Tile label="Training requests" value={count(kpis.trainingRequests)} icon="file" />
        <Tile label="Implemented training" value={count(kpis.implementedTrainings)} detail={kpis.implementationRate.display} icon="check" />
        <div title="Total hours recorded by providers. The average includes all active employees in the selected scope.">
          <Tile label="Recorded hours" value={kpis.totalTrainingHours.total === null ? '—' : count(kpis.totalTrainingHours.total)} detail={`Average ${kpis.averageTrainingHours.display}`} icon="clock" />
        </div>
        <Tile label="Distinct courses" value={count(kpis.distinctCourses)} detail={`${count(kpis.individualParticipations)} participations`} icon="book" />
        <Tile label="Employee compliance rate" value={kpis.compliance.rates.employee.display} icon="award" />
      </div>
      <Card title="Compliance by business unit">
        <DataTable scope="taxas" label="Compliance by business unit" rows={Object.entries(kpis.compliance.byBusinessUnit).map(([bu, rates]) => ({ bu, rate: rates.employee }))}
          rowId={row => row.bu} search={row => row.bu} defaultSort={(a, b) => (a.rate.percent ?? Infinity) - (b.rate.percent ?? Infinity)}
          emptyState={{ message: 'There are no business units in the selected scope.' }}
          columns={[
            { key: 'bu', label: 'BU', sort: row => row.bu, cell: row => row.bu === 'Unknown' ? 'No business unit' : row.bu },
            { key: 'taxa', label: 'Rate', sort: row => row.rate.percent, cell: row => row.rate.percent === null ? <ApiStatus label="N/A" />
              : <span className={`inline-progress ${row.rate.percent === 0 ? 'zero-rate' : ''}`}><Progress value={row.rate.percent} label={`Rate for ${row.bu}`} />
                {row.rate.display}</span> },
            { key: 'conformes', label: 'Compliant', align: 'right', sort: row => row.rate.numerator, cell: row => row.rate.numerator },
            { key: 'ativos', label: 'Eligible active employees', align: 'right', sort: row => row.rate.denominator, cell: row => row.rate.denominator },
          ]} />
      </Card>
      <Card title="Provider coverage">
        <DataTable scope="cobertura" label="Provider coverage" rows={kpis.coverage} rowId={row => row.provider}
          emptyState={{ message: 'No provider coverage in the selected period.' }}
          columns={[
            { key: 'fornecedor', label: 'Provider', sort: row => row.provider, cell: row => labelOf(row.provider) },
            { key: 'registos', label: 'Records', align: 'right', sort: row => row.records, cell: row => count(row.records) },
            { key: 'primeira', label: 'First activity', sort: row => row.firstActivity, cell: row => date(row.firstActivity) },
            { key: 'ultima', label: 'Last activity', sort: row => row.lastActivity, cell: row => date(row.lastActivity) },
            { key: 'cobertura', label: 'Coverage', cell: row => row.note },
          ]} />
      </Card>
    </>}
  </div>
}
