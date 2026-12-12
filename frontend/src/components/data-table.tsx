import { useId, useState, type ReactNode } from 'react'
import { useFilters } from '../data/navigation'
import { count, Icon, type AttentionTone } from './ui'

type SortValue = string | number | null | undefined
const collator = new Intl.Collator('pt-PT', { numeric: true, sensitivity: 'base' })
const searchable = (value: string) => value.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLocaleLowerCase('pt-PT')
const compare = (a: SortValue, b: SortValue) => {
  if (a == null || b == null) return a == null ? b == null ? 0 : 1 : -1
  return typeof a === 'number' && typeof b === 'number' ? a - b : collator.compare(String(a), String(b))
}

export type DataColumn<T> = {
  key: string
  label: string
  cell: (row: T) => ReactNode
  sort?: (row: T) => SortValue
  align?: 'right'
}

export function StatusTabs({ label, value, options, onChange }: {
  label: string; value: string; options: { value: string; label: string; count?: number; attention?: AttentionTone }[]; onChange: (value: string) => void
}) {
  return <div className="status-tabs" role="group" aria-label={label}>{options.map(option =>
    <button type="button" className="status-tab" key={option.value} aria-pressed={option.value === value}
      data-attention={option.count === 0 ? undefined : option.attention} onClick={() => onChange(option.value)}>
      {option.label}{option.count !== undefined && <span>{count(option.count)}</span>}
    </button>)}</div>
}

export type FilterOption = { value: string; label: string }
export type FilterField<T> = {
  key: string; label: string; value: (row: T) => string | string[]; options: FilterOption[]
}

export function FilterChips({ fields, active, onChange, onClear, children }: {
  fields: { key: string; label: string; options: FilterOption[] }[]
  active: (key: string) => string[]
  onChange: (key: string, value: string[]) => void
  onClear: () => void
  children?: ReactNode
}) {
  const chips = fields.flatMap(field => active(field.key).map(value => ({ field, value })))
  return <div className="filter-chips">
    <details className="filter-menu">
      <summary className="btn small-btn"><Icon name="settings" size={15} /> Filtrar</summary>
      <div className="filter-popover">
        {fields.map(field => <fieldset key={field.key}><legend>{field.label}</legend>{field.options.map(option => <label key={option.value} className="check">
          <input type="checkbox" checked={active(field.key).includes(option.value)} onChange={event => {
            const values = active(field.key)
            onChange(field.key, event.target.checked ? [...values, option.value] : values.filter(value => value !== option.value))
          }} />{option.label}
        </label>)}</fieldset>)}
        {children}
      </div>
    </details>
    {chips.map(({ field, value }) => <button type="button" className="chip" key={field.key + ':' + value}
      onClick={() => onChange(field.key, active(field.key).filter(item => item !== value))}>
      {field.label} · {field.options.find(item => item.value === value)?.label ?? value}<Icon name="x" size={13} />
    </button>)}
    {chips.length > 0 && <button type="button" className="text-btn" onClick={onClear}>Limpar filtros</button>}
  </div>
}

interface DataTableProps<T> {
  scope: string; label: string; rows: T[]; columns: DataColumn<T>[]; rowId: (row: T) => string
  search?: (row: T) => string
  rowAttention?: (row: T) => AttentionTone | undefined
  filters?: FilterField<T>[]
  dateValue?: (row: T) => string | null
  defaultSort?: (a: T, b: T) => number
  actions?: ReactNode
  emptyState?: { message: string; action?: ReactNode }
  bulk?: { eligible: (row: T) => boolean; actions: (rows: T[], clear: () => void) => ReactNode }
  summary?: (filtered: T[], selected: T[]) => ReactNode
}

export function DataTable<T>({
  scope, label, rows, columns, rowId, search, rowAttention, filters = [], dateValue, defaultSort, actions, emptyState, bulk, summary,
}: DataTableProps<T>) {
  const url = useFilters(scope)
  const tableId = useId()
  const [selection, select] = useState<string[]>([])
  const q = url.get('q')
  const sort = url.get('ordem')
  const direction = url.get('direcao') === 'desc' ? -1 : 1
  const sizeParam = Number(url.get('tamanho'))
  const size = sizeParam === 50 || sizeParam === 100 ? sizeParam : 25
  const filtered = rows.filter(row => {
    const rowDate = dateValue?.(row)
    const from = url.get('inicio')
    const to = url.get('fim')
    return (!q || !search || searchable(search(row)).includes(searchable(q.trim()))) &&
      (!from || !!rowDate && rowDate >= from) && (!to || !!rowDate && rowDate <= to) &&
      filters.every(field => {
        const active = url.list(field.key)
        if (!active.length) return true
        const value = field.value(row)
        return Array.isArray(value) ? value.some(item => active.includes(item)) : active.includes(value)
      })
  })
  const sortFn = columns.find(column => column.key === sort)?.sort
  const ordered = sortFn ? [...filtered].sort((a, b) => direction * compare(sortFn(a), sortFn(b)))
    : defaultSort ? [...filtered].sort(defaultSort) : filtered
  const requested = Number(url.get('pagina'))
  const page = Math.max(1, Math.min(Number.isSafeInteger(requested) ? requested : 1, Math.ceil(ordered.length / size)))
  const start = (page - 1) * size
  const visible = ordered.slice(start, start + size)
  const eligible = bulk ? visible.filter(bulk.eligible).map(rowId) : []
  const selected = bulk ? filtered.filter(row => bulk.eligible(row) && selection.includes(rowId(row))) : []
  const allVisibleSelected = eligible.length > 0 && eligible.every(id => selection.includes(id))
  const set = (values: Record<string, string | string[] | null>, replace = false) => url.set({ pagina: null, ...values }, replace)

  return <div className="data-table">
    <div className="table-tools">
      {search && <label className="table-search">
        <Icon name="search" size={17} /><input type="search" aria-label={`Pesquisar em ${label}`} placeholder="Pesquisar" value={q}
          onChange={event => set({ q: event.target.value }, true)} />
      </label>}
      {(filters.length > 0 || dateValue) && <FilterChips fields={filters} active={url.list}
        onChange={(key, values) => set({ [key]: values })} onClear={() => set(Object.fromEntries(filters.map(field => [field.key, null])))}>
        {dateValue && <fieldset><legend>Período</legend>
          <label className="field">Desde<input type="date" value={url.get('inicio')} onChange={event => set({ inicio: event.target.value })} /></label>
          <label className="field">Até<input type="date" value={url.get('fim')} onChange={event => set({ fim: event.target.value })} /></label>
        </fieldset>}
      </FilterChips>}
      {(url.get('inicio') || url.get('fim')) && <button className="chip" type="button" onClick={() => set({ inicio: null, fim: null })}>
        Remover período <Icon name="x" size={13} />
      </button>}
      <span className="table-result" role="status">{count(ordered.length)} {ordered.length === 1 ? 'resultado' : 'resultados'}</span>
      {actions}
    </div>
    {bulk && selected.length > 0 && <div className="table-selection" aria-label="Ações em massa">
      <strong>{count(selected.length)} {selected.length === 1 ? 'selecionado' : 'selecionados'}</strong>
      {bulk.actions(selected, () => select([]))}
      <button className="text-btn" onClick={() => select([])}>Limpar seleção</button>
    </div>}
    {!visible.length ? <div className="table-empty">
      <Icon name={q || filters.some(field => url.list(field.key).length) ? 'search' : 'check'} size={22} />
      <p>{q ? 'Sem resultados para esta pesquisa.' : emptyState?.message ?? 'Sem resultados com os filtros atuais.'}</p>
      {emptyState?.action}
    </div> : <div className="table-scroll" tabIndex={0} role="region" aria-label={label}>
      <table id={tableId}>
        <caption className="sr-only">{label}</caption>
        <thead><tr>{bulk && <th className="selection-cell" scope="col">
          <input type="checkbox" aria-label="Selecionar linhas desta página" checked={allVisibleSelected} disabled={!eligible.length}
            onChange={event => select(values => event.target.checked ? [...new Set([...values, ...eligible])] : values.filter(id => !eligible.includes(id)))} />
        </th>}{columns.map(column => <th key={column.key} scope="col" className={column.align === 'right' ? 'align-right' : undefined}
          aria-sort={sort === column.key ? direction === 1 ? 'ascending' : 'descending' : undefined}>
          {column.sort ? <button className="sort-button" onClick={() => set({ ordem: column.key, direcao: sort === column.key && direction === 1 ? 'desc' : 'asc' })}>
            {column.label}<span aria-hidden="true">{sort === column.key ? direction === 1 ? '↑' : '↓' : '↕'}</span>
          </button> : column.label}
        </th>)}</tr></thead>
        <tbody>{visible.map(row => {
          const id = rowId(row)
          return <tr key={id} data-attention={rowAttention?.(row)}>{bulk && <td className="selection-cell">
            {bulk.eligible(row) && <input type="checkbox" aria-label={`Selecionar ${search?.(row) ?? id}`} checked={selection.includes(id)}
              onChange={event => select(values => event.target.checked ? [...values, id] : values.filter(value => value !== id))} />}
          </td>}{columns.map(column => <td key={column.key} className={column.align === 'right' ? 'align-right' : undefined}>
            {column.cell(row) ?? '—'}
          </td>)}</tr>
        })}</tbody>
      </table>
    </div>}
    {summary?.(ordered, selected)}
    {ordered.length > 0 && <div className="table-pagination">
      <span>{count(start + 1)}–{count(start + visible.length)} de {count(ordered.length)}</span>
      <label>Por página <select aria-label={`Resultados por página em ${label}`} value={size} onChange={event => set({ tamanho: event.target.value })}>
        {[25, 50, 100].map(value => <option key={value}>{value}</option>)}
      </select></label>
      <div className="actions">
        <button type="button" className="btn small-btn" aria-controls={tableId} disabled={page === 1} onClick={() => url.set({ pagina: String(page - 1) })}>Anterior</button>
        <button type="button" className="btn small-btn" aria-controls={tableId} disabled={start + size >= ordered.length} onClick={() => url.set({ pagina: String(page + 1) })}>Seguinte</button>
      </div>
    </div>}
  </div>
}

export function tableOptions(values: (string | null | undefined)[]): FilterOption[] {
  return [...new Set(values.filter((value): value is string => !!value))].sort(collator.compare)
    .map(value => ({ value, label: value }))
}
