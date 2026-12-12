import { StatusBadge, type AttentionTone, type StatusVariant } from '../components/ui'
import { labelOf } from './api-view'

const variants: Record<string, StatusVariant> = {
  NON_COMPLIANT: 'overdue', AT_RISK: 'at-risk', WARNING: 'at-risk', ERROR: 'overdue',
  COMPLIANT: 'on-track', ACTIVE: 'on-track',
  COMPLETED: 'done', DONE: 'done', VALIDATED: 'done', APPROVED: 'done', APPLIED: 'done', READ: 'done', ADDED: 'done',
  PENDING_ME: 'pending-me', PENDING: 'pending', IN_PROGRESS: 'pending', NOT_STARTED: 'pending', NOT_COMPLETED: 'pending',
  UNREAD: 'pending', NOT_YET_EFFECTIVE: 'pending', MODIFIED: 'pending', REJECTED: 'rejected', REMOVED: 'rejected',
}
export function attentionOf(value?: string | null): AttentionTone | undefined {
  const variant = variants[value?.toUpperCase() ?? '']
  return variant === 'overdue' || variant === 'at-risk' ? variant : undefined
}
export function ApiStatus({ value, hint, label }: { value?: string | null; hint?: string; label?: string }) {
  const code = value?.toUpperCase() ?? ''
  return <StatusBadge variant={variants[code] ?? 'na'} label={label ?? labelOf(code || null)} hint={hint} />
}
export function urgency(value: string | null) {
  return value === 'NON_COMPLIANT' ? 0 : value === 'AT_RISK' ? 1 : 2
}
