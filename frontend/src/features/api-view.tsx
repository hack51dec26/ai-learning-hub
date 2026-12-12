import { useEffect, useRef, useState } from 'react'
import { ErrorMessage, count } from '../components/ui'
import type { Page } from '../data/api-contracts'
import type { ApiSession } from '../data/gateway'

export type SessionProps = { session: ApiSession }

const errorMessage = (error: unknown) => error instanceof Error ? error.message : 'Ocorreu um erro ao consultar a API.'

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
  return error ? <><ErrorMessage>{error}</ErrorMessage><button className="btn" onClick={retry}>Tentar novamente</button></>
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
    <button className="btn" disabled={result.page === 0} onClick={() => change(result.page - 1)}>Anterior</button>
    <span className="muted small">Página {result.page + 1} de {pages} · {count(result.totalElements)} registos</span>
    <button className="btn" disabled={result.page + 1 >= pages} onClick={() => change(result.page + 1)}>Seguinte</button>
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
  PENDING: 'Pendente', APPROVED: 'Aprovado', REJECTED: 'Rejeitado', VALIDATED: 'Validada',
  MANDATORY: 'Obrigatória', RECOMMENDATION: 'Recomendação', VOLUNTARY: 'Voluntária',
  COMPLIANT: 'Em dia', AT_RISK: 'Em risco', NON_COMPLIANT: 'Em atraso', NOT_APPLICABLE: 'Não aplicável',
  UNRESOLVED: 'Por resolver', COMPLETED: 'Concluída', NOT_COMPLETED: 'Não concluída',
  IN_PROGRESS: 'Em curso', NOT_STARTED: 'Por iniciar', ACTIVE: 'Ativo', INACTIVE: 'Inativo', UNKNOWN: 'Desconhecido',
  MANAGER: 'Gestor', TRAINING: 'Formação', FINANCE: 'Financeiro', EMPLOYEE: 'Colaborador',
  PENDING_ME: 'Aguarda a sua decisão', APPLIED: 'Aplicado', NOT_YET_EFFECTIVE: 'Ainda não efetivo',
  READ: 'Lida', UNREAD: 'Por ler', ERROR: 'Erro', WARNING: 'Aviso', INFO: 'Informação',
  ADDED: 'Adicionado', MODIFIED: 'Alterado', REMOVED: 'Removido', UNCHANGED: 'Sem alteração',
  NOT_RELEVANT: 'Não relevante', REPLACED: 'Substituída', IN_FORCE: 'Em vigor',
  LINKEDIN: 'LinkedIn', PLURALSIGHT: 'Pluralsight', IFCAM: 'IFCAM', SUPPLEMENTARY: 'Complementar',
}
export const labelOf = (value: string | null) => value === null ? '—' : labels[value] ?? value
export const localRate = (display: string) => display.replace(/(?<=\d)\.(?=\d+\s*%)/, ',')

export function relativeDays(value: string | null, reference: string) {
  if (!value) return null
  const days = Math.round((Date.parse(value.slice(0, 10)) - Date.parse(reference.slice(0, 10))) / 86400000)
  return Number.isFinite(days) ? days : null
}
export function dayHint(days: number | null) {
  if (days === null) return undefined
  if (days === 0) return 'Hoje'
  const total = Math.abs(days)
  return days < 0 ? `Há ${total} ${total === 1 ? 'dia' : 'dias'}` : `Faltam ${total} ${total === 1 ? 'dia' : 'dias'}`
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
