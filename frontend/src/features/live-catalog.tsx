import { useState } from 'react'
import { FilterChips } from '../components/data-table'
import { useFilters } from '../data/navigation'
import { ApiStatus } from './status'
import { Card, Empty, ExternalLink, Field, formData, Icon, money, Overlay, PageTitle, ProviderMark } from '../components/ui'
import type { ApiCourse, ProviderCode } from '../data/api-contracts'
import { learningHubApi } from '../data/gateway'
import { Feedback, Loading, Pagination, type SessionProps, useAction, useLoad } from './api-view'

export const providerNames = { IFCAM: 'IFCAM', LINKEDIN: 'LinkedIn', PLURALSIGHT: 'Pluralsight' } as const
const providers = Object.keys(providerNames) as ProviderCode[]
const categoryName = (value: string) => value === 'Strategic' ? 'Estratégica' : value === 'Compliance' ? 'Conformidade' : value

export function ProviderOptions() {
  return <>{providers.map(provider => <option key={provider} value={provider}>{providerNames[provider]}</option>)}</>
}

function EditCourse({ session, course, done, close }: SessionProps & { course: ApiCourse | null; done: () => void; close: () => void }) {
  const action = useAction()
  return <Overlay title={course ? 'Editar formação' : 'Nova formação'} onClose={close}>
    <form className="form" onSubmit={async event => {
      const field = formData(event)
      const saved = await action.run(async () => {
        await learningHubApi.saveCourse(session, {
          title: field('title'), provider: course?.provider ?? field('provider') as ProviderCode,
          providerContentId: course?.providerContentId ?? (field('providerContentId') || null),
          description: field('description'), category: field('category'),
          durationHours: field('durationHours') ? Number(field('durationHours')) : null,
          costEur: Number(field('costEur')), externalUrl: field('externalUrl'),
        }, course?.courseId)
      })
      if (saved) done()
    }}>
      <Field label="Título"><input required name="title" defaultValue={course?.title} /></Field>
      {!course && <div className="fields two">
        <Field label="Fornecedor"><select name="provider"><ProviderOptions /></select></Field>
        <Field label="Identificador no fornecedor"><input name="providerContentId" /></Field>
      </div>}
      <Field label="Descrição"><textarea name="description" rows={3} defaultValue={course?.description} /></Field>
      <div className="fields two">
        <Field label="Categoria"><input required name="category" defaultValue={course?.category} /></Field>
        <Field label="Duração (horas)"><input name="durationHours" type="number" step="any" min="0" defaultValue={course?.durationHours ?? undefined} /></Field>
        <Field label="Custo (EUR)"><input required name="costEur" type="number" step="0.01" min="0" defaultValue={course?.costEur ?? 0} /></Field>
        <Field label="URL externa"><input required name="externalUrl" type="url" pattern="https?://.+" defaultValue={course?.externalUrl} /></Field>
      </div>
      <Feedback value={action.feedback} />
      <div className="form-actions"><button className="btn primary" disabled={action.busy}>Guardar formação</button></div>
    </form>
  </Overlay>
}

function CourseRequest({ course, session, close }: SessionProps & { course: ApiCourse; close: () => void }) {
  const action = useAction()
  const [submitted, setSubmitted] = useState(false)
  return <Overlay title="Pedir aprovação" onClose={close}>
    <form className="form" onSubmit={async event => {
      const field = formData(event)
      const saved = await action.run(async () => {
        await learningHubApi.submitRequest(session, course.courseId, field('justification'), field('costCentre'),
          field('duration') ? Number(field('duration')) : null)
        return 'Pedido enviado para aprovação.'
      })
      if (saved) setSubmitted(true)
    }}>
      <p>{course.title} · {money(course.costEur)}</p>
      <Field label="Duração (horas)"><input type="number" name="duration" min="0" step="any" defaultValue={course.durationHours ?? undefined} /></Field>
      <Field label="Justificação"><textarea required name="justification" rows={3} /></Field>
      <Field label="Centro de custo"><input name="costCentre" /></Field>
      <Feedback value={action.feedback} />
      <div className="form-actions"><button className="btn primary" disabled={action.busy || submitted}>Enviar pedido</button></div>
    </form>
  </Overlay>
}

export function LiveCatalog({ session }: SessionProps) {
  const training = session.role === 'TRAINING'
  const url = useFilters()
  const filters = { q: url.get('pesquisa'), provider: url.get('fornecedor'), category: url.get('categoria'),
    state: url.get('estado'), duration: url.get('duracao'), mandatory: url.get('obrigatoria') === 'sim', page: Math.max(0, Number(url.get('pagina')) || 0) }
  const filtersForMenu = [
    { key: 'fornecedor', label: 'Fornecedor', options: providers.map(value => ({ value, label: providerNames[value] })) },
    { key: 'duracao', label: 'Duração', options: [{ value: 'curta', label: 'Curta' }, { value: 'longa', label: 'Longa' }] },
  ]
  const [edit, setEdit] = useState<ApiCourse | null>()
  const [request, setRequest] = useState<ApiCourse>()
  const [enrolled, setEnrolled] = useState<string[]>([])
  const categories = useLoad(signal => learningHubApi.categories(session, signal))
  const result = useLoad(async signal => {
    const courseIds = filters.mandatory ? (await learningHubApi.dashboard(session, signal)).compliance.obligations
      .flatMap(row => row.courseId ? [row.courseId] : []) : undefined
    if (courseIds?.length === 0) return { items: [], totalElements: 0, page: 0, size: 12 }
    return learningHubApi.courses(session, {
      q: filters.q, provider: filters.provider, category: filters.category, page: filters.page,
      active: filters.state ? filters.state === 'active' : undefined,
      shortCourse: filters.duration ? filters.duration === 'curta' : undefined,
      courseIds,
    }, signal)
  }, JSON.stringify(filters))
  const action = useAction()
  return <>
    <PageTitle title="Catálogo" description="Pesquise as formações disponíveis por título, fornecedor ou categoria."
      actions={training && <button className="btn primary" onClick={() => setEdit(null)}><Icon name="plus" size={16} /> Nova formação</button>} />
    <Card className="filter-card">
      <form className="form" onSubmit={event => {
        const field = formData(event)
        url.set({ pesquisa: field('q'), categoria: field('category'), estado: field('state'), pagina: null })
      }}>
        <div className="fields filters">
          <Field label="Pesquisar"><input name="q" type="search" key={filters.q} defaultValue={filters.q} /></Field>
          <Field label="Categoria"><select name="category" key={filters.category} defaultValue={filters.category}><option value="">Todas</option>{categories.value?.map(category => <option key={category} value={category}>{categoryName(category)}</option>)}</select></Field>
          {training && <Field label="Estado"><select name="state" key={filters.state} defaultValue={filters.state}><option value="">Todos</option><option value="active">Ativas</option><option value="inactive">Desativadas</option></select></Field>}
        </div>
        <FilterChips fields={filtersForMenu} active={key => url.get(key) ? [url.get(key)] : []}
          onChange={(key, values) => url.set({ [key]: values.at(-1) ?? null, pagina: null })}
          onClear={() => url.set({ fornecedor: null, duracao: null, obrigatoria: null, pagina: null })} />
        {session.role === 'EMPLOYEE' && <label className="check"><input type="checkbox" checked={filters.mandatory}
          onChange={event => url.set({ obrigatoria: event.target.checked ? 'sim' : null, pagina: null })} /> Obrigatória para mim</label>}
        {categories.error && <Loading {...categories} />}
        <div className="form-actions"><button className="btn primary">Pesquisar</button></div>
      </form>
    </Card>
    <Feedback value={action.feedback} />
    {!result.value ? <Card><Loading {...result} /></Card> : <>
      {!result.value.items.length && <Card><Empty>A pesquisa não devolveu formações.</Empty></Card>}
      <div className="catalog-grid">{result.value.items.map(course => <Card className="course-card" key={course.courseId}>
        <div className="card-heading"><ProviderMark provider={providerNames[course.provider]} /><ApiStatus value={course.active ? 'ACTIVE' : 'INACTIVE'} label={course.active ? 'Ativa' : 'Desativada'} /></div>
        <h2>{course.title}</h2><p className="muted small">{course.description}</p>
        <div className="course-meta"><span>{providerNames[course.provider]}{course.category && ` · ${categoryName(course.category)}`}{course.durationHours !== null && ` · ${course.durationHours} h`}</span><strong>{course.costEur ? money(course.costEur) : 'Gratuita'}</strong></div>
        <div className="actions">
          <ExternalLink url={course.externalUrl} />
          {session.role === 'EMPLOYEE' && course.active && (course.costEur ? <button className="btn small-btn primary" onClick={() => setRequest(course)}>Pedir aprovação</button>
            : <button className="btn small-btn primary" disabled={action.busy || enrolled.includes(course.courseId)} onClick={() => void action.run(async () => {
              await learningHubApi.enrol(session, course.courseId)
              setEnrolled(previous => [...previous, course.courseId])
              return 'Inscrição registada.'
            })}>{enrolled.includes(course.courseId) ? 'Inscrição registada' : 'Inscrever-me'}</button>)}
          {training && <>
            <button className="btn small-btn" onClick={() => setEdit(course)}>Editar</button>
            <button className="btn small-btn" disabled={action.busy} onClick={() => void action.run(async () => {
              await learningHubApi.setCourseActive(session, course.courseId, !course.active)
              result.retry()
              return course.active ? 'Formação desativada.' : 'Formação reativada.'
            })}>{course.active ? 'Desativar' : 'Reativar'}</button>
          </>}
        </div>
      </Card>)}</div>
      <Pagination result={result.value} change={page => url.set({ pagina: String(page) })} />
    </>}
    {edit !== undefined && <EditCourse session={session} course={edit} close={() => setEdit(undefined)} done={() => { setEdit(undefined); result.retry() }} />}
    {request && <CourseRequest session={session} course={request} close={() => setRequest(undefined)} />}
  </>
}
