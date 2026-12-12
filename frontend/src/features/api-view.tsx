import { useEffect, useRef, useState } from 'react'
import { ErrorMessage, count } from '../components/ui'
import type { Page } from '../data/api-contracts'
import type { ApiSession } from '../data/gateway'

export type SessionProps = { session: ApiSession }

const errorMessage = (error: unknown) => error instanceof Error ? error.message : 'The API could not complete the request.'

export function useLoad<T>(load: (signal: AbortSignal) => Promise<T>, key: string | number = '') {
  const [attempt, setAttempt] = useState(0)
  const [result, setResult] = useState<{ key: string | number; attempt: number; value?: T; error?: string }>()
  const loader = useRef(load)
  loader.current = load
  useEffect(() => {
    const controller = new AbortController()
    loader.current(controller.signal).then(
      value => { if (!controller.signal.aborted) setResult({ key, attempt, value }) },
      error => { if (!controller.signal.aborted) setResult({ key, attempt, error: errorMessage(error) }) },
    )
    return () => controller.abort()
  }, [attempt, key])
  const active = result?.key === key && result.attempt === attempt ? result : undefined
  return { value: active?.value, error: active?.error, retry: () => setAttempt(value => value + 1) }
}

export function Loading({ error, retry }: { error?: string; retry: () => void }) {
  return error ? <><ErrorMessage>{error}</ErrorMessage><button className="btn" onClick={retry}>Try again</button></>
    : <p role="status">A carregar…</p>
}

export function useAction() {
  const lock = useRef(false)
  const [busy, setBusy] = useState(false)
  const [feedback, setFeedback] = useState<{ message: string; error: boolean }>()
  async function run(task: () => Promise<string | void>) {
    if (lock.current) return false
    lock.current = true
    setBusy(true)
    setFeedback(undefined)
    try {
      const message = await task()
      if (message) setFeedback({ message, error: false })
      return true
    } catch (error) {
      setFeedback({ message: errorMessage(error), error: true })
      return false
    } finally {
      lock.current = false
      setBusy(false)
    }
  }
  return { busy, run, feedback }
}

export function Feedback({ value }: { value?: { error: boolean; message: string } }) {
  return value ? value.error ? <ErrorMessage>{value.message}</ErrorMessage> : <p role="status">{value.message}</p> : null
}

export function Pagination({ result, change }: { result: Page<unknown>; change: (index: number) => void }) {
  const pages = Math.ceil(result.totalElements / result.size)
  if (pages <= 1) return null
  return <div className="form-actions">
    <button className="btn" disabled={result.page === 0} onClick={() => change(result.page - 1)}>Previous</button>
    <span className="muted small">Page {result.page + 1} de {pages} · {count(result.totalElements)} registos</span>
    <button className="btn" disabled={result.page + 1 >= pages} onClick={() => change(result.page + 1)}>Next</button>
  </div>
}

export async function saveDownload(file: Promise<Blob>, name: string) {
  const url = URL.createObjectURL(await file)
  const link = document.createElement('a')
  link.href = url
  link.download = name
  document.body.append(link)
  link.click()
  link.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}

const labels: Record<string, string> = {
  PENDING: 'Pending', APPROVED: 'Approved', REJECTED: 'Rejected', VALIDATED: 'Validated',
  MANDATORY: 'Mandatory', RECOMMENDATION: 'Recommendation', VOLUNTARY: 'Voluntary',
  COMPLIANT: 'On track', AT_RISK: 'At risk', NON_COMPLIANT: 'Overdue', NOT_APPLICABLE: 'Not applicable',
  UNRESOLVED: 'Unresolved', COMPLETED: 'Completed', NOT_COMPLETED: 'Incomplete',
  IN_PROGRESS: 'In progress', NOT_STARTED: 'Not started', ACTIVE: 'Active', INACTIVE: 'Inactive', UNKNOWN: 'Unknown',
  MANAGER: 'Manager', TRAINING: 'Training', FINANCE: 'Finance', EMPLOYEE: 'Employee',
  PENDING_ME: 'Awaiting your decision', APPLIED: 'Applied', NOT_YET_EFFECTIVE: 'Not yet effective',
  READ: 'Read', UNREAD: 'Unread', ERROR: 'Error', WARNING: 'Warning', INFO: 'Information',
  ADDED: 'Added', MODIFIED: 'Modified', REMOVED: 'Removed', UNCHANGED: 'No change',
  NOT_RELEVANT: 'Not relevant', REPLACED: 'Replaced', IN_FORCE: 'Effective',
  LINKEDIN: 'LinkedIn', PLURALSIGHT: 'Pluralsight', IFCAM: 'IFCAM', SUPPLEMENTARY: 'Supplementary',
}
export const labelOf = (value: string | null) => value === null ? '—' : labels[value] ?? value

export function relativeDays(value: string | null, reference: string) {
  if (!value) return null
  const days = Math.round((Date.parse(value.slice(0, 10)) - Date.parse(reference.slice(0, 10))) / 86400000)
  return Number.isFinite(days) ? days : null
}
export function dayHint(days: number | null) {
  if (days === null) return undefined
  if (days === 0) return 'Today'
  const total = Math.abs(days)
  return days < 0 ? `${total} ${total === 1 ? 'day' : 'days'} ago` : `Due in ${total} ${total === 1 ? 'day' : 'days'}`
}

export async function runBatch<T>(rows: T[], execute: (row: T) => Promise<unknown>) {
  let succeeded = 0
  const errors: string[] = []
  for (const row of rows) {
    try {
      await execute(row)
      succeeded++
    } catch (error) {
      errors.push(errorMessage(error))
    }
  }
  return { succeeded, errors }
}
