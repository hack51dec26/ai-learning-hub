import type { Dashboard, Evidence, Gateway, ScopeFilter, Session, Snapshot } from './model.ts'

function httpGateway(base: string): Gateway {
  async function response(path: string, init?: RequestInit) {
    const result = await fetch(base + path, { ...init, credentials: 'include' })
    if (!result.ok) {
      const messages: Record<number, string> = {
        401: 'A sessão expirou ou não está autenticada.', 403: 'Não tem acesso a este recurso.',
        404: 'O recurso pedido não está disponível.', 409: 'Os dados foram alterados. Atualize e tente novamente.',
        422: 'Verifique os dados introduzidos e tente novamente.',
      }
      throw new Error(messages[result.status] ?? `O serviço devolveu um erro (${result.status}).`)
    }
    return result
  }
  async function json<T>(path: string, init?: RequestInit): Promise<T> {
    return (await response(path, init)).json() as Promise<T>
  }
  function post(body: unknown, signal?: AbortSignal): RequestInit {
    return { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body), signal }
  }
  function query(scope: ScopeFilter) {
    return new URLSearchParams(Object.entries(scope).filter(([, value]) => value)).toString()
  }
  return {
    demo: false,
    session: signal => json<Session>('/session', { signal }),
    snapshot: (_session, signal) => json<Snapshot>('/snapshot', { signal }),
    command: (_session, command) => json<Snapshot>('/commands', post(command)),
    dashboard: (_session, scope, signal) => json<Dashboard>('/dashboard?' + query(scope), { signal }),
    evidence: (_session, scope, id) => json<Evidence>('/dashboard/evidence/' + encodeURIComponent(id) + '?' + query(scope)),
    async ask(_session, question, scope, signal) {
      return (await json<{ answer: string }>('/assistant', post({ question, scope }, signal))).answer
    },
    importFile(_session, provider, file) {
      const body = new FormData()
      body.append('provider', provider)
      body.append('file', file)
      return json<Snapshot>('/imports', { method: 'POST', body })
    },
    async download(_session, kind, runId) {
      const suffix = runId ? '?runId=' + encodeURIComponent(runId) : ''
      return (await response('/exports/' + kind + suffix)).blob()
    },
  }
}

export const apiBase = import.meta.env.VITE_API_BASE_URL?.trim().replace(/\/+$/, '')
export async function createGateway() {
  return apiBase ? httpGateway(apiBase) : (await import('./demo.ts')).demoGateway
}
