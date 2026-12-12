import { useSyncExternalStore } from 'react'

export const routePaths = {
  home: 'painel', team: 'equipa', population: 'populacao', profile: 'perfil',
  movements: 'movimentos', config: 'regras', audit: 'auditoria', catalog: 'catalogo',
  learning: 'minhas-formacoes', platforms: 'plataformas', paths: 'percursos',
  assignments: 'atribuir-formacao', requests: 'pedidos', certifications: 'certificacoes',
  imports: 'importacoes', ifcam: 'ifcam', executive: 'dashboard-executivo',
  notifications: 'notificacoes', work: 'fila-de-trabalho', finance: 'painel-financeiro',
} as const
export type Route = keyof typeof routePaths

export function routeHref(page: Route, filters: Record<string, string> = {}) {
  const params = new URLSearchParams(filters).toString()
  return '#/' + routePaths[page] + (params ? '?' + params : '')
}

const current = () => window.location.hash
const subscribe = (change: () => void) => {
  window.addEventListener('hashchange', change)
  return () => window.removeEventListener('hashchange', change)
}

export function useRoute() {
  const hash = useSyncExternalStore(subscribe, current)
  const [path = '', search = ''] = hash.replace(/^#\/?/, '').split('?')
  const page = (Object.keys(routePaths) as Route[]).find(route => routePaths[route] === path)
  return { page, params: new URLSearchParams(search), hash }
}

export function useFilters(prefix = '') {
  const { params, hash: scopeHash } = useRoute()
  const keyOf = (key: string) => prefix ? `${prefix}.${key}` : key
  return {
    get: (key: string) => params.get(keyOf(key)) ?? '',
    list: (key: string) => params.getAll(keyOf(key)),
    set(values: Record<string, string | string[] | null>, replace = false) {
      const [path = '', search = ''] = current().split('?')
      if (path !== scopeHash.split('?')[0]) return
      const next = new URLSearchParams(search)
      for (const [key, value] of Object.entries(values)) {
        next.delete(keyOf(key))
        const entries = Array.isArray(value) ? value : value ? [value] : []
        for (const item of entries) next.append(keyOf(key), item)
      }
      const query = next.toString()
      const hash = path + (query ? '?' + query : '')
      if (hash === current()) return
      if (replace) {
        window.history.replaceState(window.history.state, '', hash)
        window.dispatchEvent(new Event('hashchange'))
      } else window.location.hash = hash
    },
  }
}
