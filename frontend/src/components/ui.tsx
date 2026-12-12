import { useContext, useEffect, useId, useRef, type ReactNode } from 'react'
import { AppContext } from '../data/context'
import type { Compliance, Metric, Provider, TrainingStatus } from '../data/model'

const paths = {
  home: 'M3 10.5 12 3l9 7.5V21h-6v-6H9v6H3z',
  book: 'M4 19V5a2 2 0 0 1 2-2h14v18H6a2 2 0 1 1 0-4h14M8 7h8',
  catalog: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z',
  file: 'M6 3h8l4 4v14H6zM14 3v5h4M9 12h6m-6 4h6',
  award: 'M12 14a5 5 0 1 0 0-10 5 5 0 0 0 0 10Zm-3-1-2 7 5-2 5 2-2-7',
  layers: 'm12 3 9 5-9 5-9-5 9-5Zm-9 9 9 5 9-5m-18 4 9 5 9-5',
  key: 'M14 9a5 5 0 1 0-3.5 4.8L4 20h4v-3h3v-3l1-1',
  users: 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2m20 0v-2a4 4 0 0 0-3-4m-6-7a4 4 0 1 1-8 0 4 4 0 0 1 8 0Zm4-4a4 4 0 0 1 0 8',
  chart: 'M4 3v17h17M9 15v-4m5 4V7m5 8v-6',
  upload: 'M12 16V4M7 9l5-5 5 5M4 16v4h16v-4',
  sync: 'M19 11a7 7 0 0 0-12-5L4 9m0-5v5h5m-4 4a7 7 0 0 0 12 5l3-3m0 5v-5h-5',
  settings: 'M4 7h16M4 17h16M9 4v6m6 4v6',
  arrow: 'M4 12h15m-6-6 6 6-6 6',
  external: 'M13 5h6v6m0-6-9 9m7-1v6H5V7h6',
  spark: 'M12 3l2 5 5 2-5 2-2 5-2-5-5-2 5-2 2-5Zm6 12 1 2 2 1-2 1-1 2-1-2-2-1 2-1 1-2Z',
  bell: 'M5 17h14l-2-3V9A5 5 0 0 0 7 9v5zm5 3a2 2 0 0 0 4 0',
  calendar: 'M4 6h16v14H4zM8 3v6m8-6v6M4 11h16',
  clock: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18Zm0-14v5l3 2',
  alert: 'M12 3 2 20h20L12 3Zm0 6v5m0 3h.01',
  check: 'm5 12 4 4L19 6',
  x: 'm6 6 12 12M18 6 6 18',
  menu: 'M4 6h16M4 12h16M4 18h16',
  download: 'M12 4v12m-5-5 5 5 5-5M4 17v3h16v-3',
  plus: 'M12 5v14M5 12h14',
  search: 'M16 10a6 6 0 1 1-12 0 6 6 0 0 1 12 0Zm-2 4 5 5',
  chevron: 'm9 6 6 6-6 6',
}
export type IconName = keyof typeof paths
export function Icon({ name, size = 20 }: { name: IconName; size?: number }) {
  return <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor"
    strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={paths[name]} /></svg>
}

export const complianceLabels: Record<Compliance, string> = {
  Compliant: 'On track', 'At Risk': 'At risk', 'Non-Compliant': 'Overdue', Unresolved: 'Unresolved', 'Not Applicable': 'Not applicable',
}
const complianceTones: Record<Compliance, string> = {
  Compliant: 'green', 'At Risk': 'amber', 'Non-Compliant': 'red', Unresolved: 'neutral', 'Not Applicable': 'neutral',
}
export const trainingLabels: Record<TrainingStatus, string> = {
  Completed: 'Completed', 'Not Completed': 'Incomplete', 'In Progress': 'In progress', 'Not Started': 'Not started',
}
export const learningTypes = { Mandatory: 'Mandatory', Recommendation: 'Recommendation', Voluntary: 'Voluntary' }
export const count = (value: number) => value.toLocaleString('en-GB')
export const money = (value: number) => new Intl.NumberFormat('en-GB', { style: 'currency', currency: 'EUR' }).format(value)
export const number = (value: number, precision: number) => value.toLocaleString('en-GB', { minimumFractionDigits: precision, maximumFractionDigits: precision })
const dateFormat = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' })
export function date(value: string | null) {
  const timestamp = value ? Date.parse(value.slice(0, 10)) : NaN
  return Number.isFinite(timestamp) ? dateFormat.format(timestamp) : '—'
}
export function metricValue(metric: Pick<Metric, 'value' | 'format'>) {
  if (metric.value === null) return 'N/A'
  if (metric.format === 'percent') return number(metric.value, 2) + '%'
  if (metric.format === 'hours') return number(metric.value, 4) + ' h'
  return count(metric.value)
}

export function Badge({ children, tone = 'neutral' }: { children: ReactNode; tone?: string }) {
  return <span className={`badge ${tone}`}>{children}</span>
}
export function Status({ value }: { value: Compliance | null }) {
  return <Badge tone={value ? complianceTones[value] : 'neutral'}>{value ? complianceLabels[value] : 'Unavailable'}</Badge>
}
export function ProviderMark({ provider }: { provider: Provider }) {
  return <span className={`provider ${provider.toLowerCase()}`} aria-hidden="true">{{ IFCAM: 'IF', LinkedIn: 'in', Pluralsight: 'PS' }[provider]}</span>
}
export function PageTitle({ title, description, actions }: { title: string; description?: string; actions?: ReactNode }) {
  return <div className="page-title"><div><h1>{title}</h1>{description && <p>{description}</p>}</div>{actions && <div className="actions">{actions}</div>}</div>
}
export function Card({ children, title, action, className = '' }: { children: ReactNode; title?: string; action?: ReactNode; className?: string }) {
  return <section className={`card ${className}`}>{(title || action) && <div className="card-heading">{title && <h2>{title}</h2>}{action}</div>}{children}</section>
}
export function Empty({ children }: { children: ReactNode }) {
  return <p className="empty">{children}</p>
}
export function ErrorMessage({ children }: { children: ReactNode }) {
  return <p className="error-message" role="alert">{children}</p>
}
export function Tile({ label, value, detail, icon, tone, attention, onClick }: {
  label: string; value: ReactNode; detail?: string; icon: IconName; tone?: string; attention?: AttentionTone; onClick?: () => void;
}) {
  const contents = <><span className="tile-top"><span className={`tile-icon ${tone ?? ''}`}><Icon name={icon} size={19} /></span>{onClick && <Icon name="arrow" size={16} />}</span>
    <span className="tile-label">{label}</span><strong>{value}</strong>{detail && <span className="muted small">{detail}</span>}</>
  return onClick ? <button className="tile" data-attention={attention} onClick={onClick}>{contents}</button>
    : <div className="tile" data-attention={attention}>{contents}</div>
}
export function Table({ headers, rows, empty = 'No records to display.' }: {
  headers: string[]; rows: { id: string; cells: ReactNode[] }[]; empty?: string;
}) {
  if (!rows.length) return <Empty>{empty}</Empty>
  return <div className="table-scroll" tabIndex={0} role="region" aria-label="Results table"><table>
    <thead><tr>{headers.map((header, index) => <th key={index} scope="col">{header}</th>)}</tr></thead>
    <tbody>{rows.map(row => <tr key={row.id}>{row.cells.map((cell, index) => <td key={index}>{cell ?? '—'}</td>)}</tr>)}</tbody>
  </table></div>
}
export function Field({ label, children }: { label: string; children: ReactNode }) {
  return <label className="field">{label}{children}</label>
}
export function Progress({ value, label }: { value: number; label: string }) {
  return <progress className="progress" max={100} value={value} aria-label={label}>{value}%</progress>
}
export function Overlay({ title, children, onClose, drawer = false, className = '' }: {
  title: string; children: ReactNode; onClose: () => void; drawer?: boolean; className?: string
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  const heading = useId()
  const error = useContext(AppContext)?.error
  useEffect(() => {
    const element = dialog.current
    element?.showModal()
    return () => { if (element?.open) element.close() }
  }, [])
  return <dialog ref={dialog} className={`dialog${drawer ? ' drawer' : ''} ${className}`} aria-labelledby={heading}
    onCancel={event => { event.preventDefault(); onClose() }}>
    <div className="dialog-heading"><h2 id={heading}>{title}</h2><button className="icon-btn" type="button" aria-label="Close" onClick={onClose}><Icon name="x" /></button></div>
    <div className="dialog-body">{error && <ErrorMessage>{error}</ErrorMessage>}{children}</div>
  </dialog>
}
export function ExternalLink({ url, children = 'Open course' }: { url: string; children?: ReactNode }) {
  if (!/^https?:\/\//i.test(url)) return null
  return <a className="btn small-btn" href={url} target="_blank" rel="noopener noreferrer">{children}<Icon name="external" size={14} /></a>
}
export function formData(event: React.FormEvent<HTMLFormElement>) {
  event.preventDefault()
  const data = new FormData(event.currentTarget)
  return (key: string) => String(data.get(key) ?? '').trim()
}

export type AttentionTone = 'overdue' | 'at-risk'
export type StatusVariant = AttentionTone | 'on-track' | 'done' | 'pending-me' | 'pending' | 'rejected' | 'na'
const statusPresentation: Record<StatusVariant, { label: string; icon: IconName }> = {
  overdue: { label: 'Overdue', icon: 'alert' },
  'at-risk': { label: 'At risk', icon: 'clock' },
  'on-track': { label: 'On track', icon: 'check' },
  done: { label: 'Completed', icon: 'check' },
  'pending-me': { label: 'Awaiting your decision', icon: 'arrow' },
  pending: { label: 'Pending', icon: 'clock' },
  rejected: { label: 'Rejected', icon: 'x' },
  na: { label: '—', icon: 'file' },
}
export function StatusBadge({ variant, label, hint }: { variant: StatusVariant; label?: string; hint?: string }) {
  const presentation = statusPresentation[variant]
  return <span className="status-cell">
    <span className={`status-badge status-${variant}`}><Icon name={presentation.icon} size={14} />{label ?? presentation.label}</span>
    {hint && <span className="status-hint">{hint}</span>}
  </span>
}
export function Truncate({ children }: { children: string }) {
  return <span className="truncate-two" title={children}>{children}</span>
}
export function AttentionCount({ value, attention }: { value: number; attention: AttentionTone }) {
  return value > 0 ? <span className="attention-count" data-attention={attention}>{count(value)}</span> : count(value)
}
export function ActionInbox({ children, empty, action, attention }: {
  children?: ReactNode; empty?: string; action?: ReactNode; attention?: AttentionTone
}) {
  return <section className="action-inbox" data-attention={attention}>
    <div className="action-heading"><span className="tile-icon"><Icon name={empty ? 'check' : 'bell'} size={19} /></span><h2>Action needed</h2></div>
    {empty ? <div className="table-empty"><p>{empty}</p>{action}</div> : <div className="action-items">{children}</div>}
  </section>
}
export function InboxItem({ title, children, icon, action, status, attention }: {
  title: ReactNode; children?: ReactNode; icon: IconName; action?: ReactNode; status?: ReactNode; attention?: AttentionTone
}) {
  return <article className="inbox-item" data-attention={attention}><span className="tile-icon"><Icon name={icon} size={18} /></span>
    <div className="inbox-copy"><h3>{title}</h3>{children && <p>{children}</p>}</div>
    {status}{action && <div className="inbox-action">{action}</div>}
  </article>
}
