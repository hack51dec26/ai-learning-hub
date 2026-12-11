import { useState } from 'react'
import { Badge, Card, Empty, ExternalLink, Field, formData, Icon, money, Overlay, PageTitle, ProviderMark } from '../components/ui'
import { useApp } from '../data/context'
import { providers, type Course, type Provider } from '../data/model'
import { prompts } from '../data/prompts'
import { RequestForm } from './requests'

function CourseEditor({ course, onClose }: { course: Course | null; onClose: () => void }) {
  const { run, busy } = useApp()
  return <Overlay title={course ? 'Editar formação' : 'Nova formação'} onClose={onClose}>
    <form className="form" onSubmit={async event => {
      const field = formData(event)
      const done = await run({ type: 'course', input: {
        id: course?.id, title: field('title'), description: field('description'), category: field('category'),
        provider: field('provider') as Provider, hours: Number(field('hours')), cost: Number(field('cost')),
        url: field('url'), active: course?.active ?? true,
      } }, 'Formação guardada.')
      if (done) onClose()
    }}>
      <Field label="Título"><input required name="title" defaultValue={course?.title} /></Field>
      <Field label="Descrição"><textarea required name="description" rows={3} defaultValue={course?.description} /></Field>
      <div className="fields two">
        <Field label="Categoria"><input required name="category" defaultValue={course?.category} /></Field>
        <Field label="Fornecedor"><select name="provider" defaultValue={course?.provider}>{providers.map(provider => <option key={provider}>{provider}</option>)}</select></Field>
        <Field label="Duração (horas)"><input required type="number" min="0" step="any" name="hours" defaultValue={course?.hours ?? ''} /></Field>
        <Field label="Custo (EUR)"><input required type="number" min="0" step="0.01" name="cost" defaultValue={course?.cost ?? 0} /></Field>
      </div>
      <Field label="URL externa"><input required type="url" pattern="https?://.+" name="url" defaultValue={course?.url} /></Field>
      <div className="form-actions"><button className="btn" type="button" onClick={onClose}>Cancelar</button><button className="btn primary" disabled={busy}>Guardar formação</button></div>
    </form>
  </Overlay>
}

export function Catalog() {
  const { data, session, go, run, busy, openAssistant } = useApp()
  const [search, setSearch] = useState('')
  const [provider, setProvider] = useState('')
  const [category, setCategory] = useState('')
  const [cost, setCost] = useState('')
  const [active, setActive] = useState('active')
  const [editor, setEditor] = useState<Course | null | undefined>(undefined)
  const [request, setRequest] = useState<Course | null>(null)
  const [retire, setRetire] = useState<Course | null>(null)
  const training = session.role === 'Training'
  const categories = [...new Set(data.courses.map(course => course.category))].sort()
  const rows = data.courses.filter(course =>
    (!search || (course.title + ' ' + course.description).toLocaleLowerCase('pt-PT').includes(search.trim().toLocaleLowerCase('pt-PT'))) &&
    (!provider || provider === course.provider) && (!category || category === course.category) &&
    (!cost || (cost === 'free' ? course.cost === 0 : course.cost > 0)) &&
    (active === 'all' || course.active === (active === 'active')))
  return <>
    <PageTitle title="Catálogo" description="Encontre formações de IFCAM, LinkedIn Learning e Pluralsight." actions={training && <>
      <button className="btn" onClick={() => openAssistant(prompts.Training[4])}><Icon name="spark" size={17} /> Sugerir cursos</button>
      <button className="btn primary" onClick={() => setEditor(null)}><Icon name="plus" size={17} /> Nova formação</button>
    </>} />
    <Card className="filter-card">
      <div className="fields filters">
        <Field label="Pesquisar"><input type="search" value={search} onChange={event => setSearch(event.target.value)} placeholder="Ex.: SQL, Docker, RGPD" /></Field>
        <Field label="Fornecedor"><select value={provider} onChange={event => setProvider(event.target.value)}><option value="">Todos</option>{providers.map(item => <option key={item}>{item}</option>)}</select></Field>
        <Field label="Categoria"><select value={category} onChange={event => setCategory(event.target.value)}><option value="">Todas</option>{categories.map(item => <option key={item}>{item}</option>)}</select></Field>
        <Field label="Custo"><select value={cost} onChange={event => setCost(event.target.value)}><option value="">Todos</option><option value="free">Gratuitos</option><option value="paid">Pagos</option></select></Field>
        {training && <Field label="Estado"><select value={active} onChange={event => setActive(event.target.value)}><option value="all">Todos</option><option value="active">Ativas</option><option value="inactive">Inativas</option></select></Field>}
      </div>
    </Card>
    <p className="muted small" role="status">{rows.length} {rows.length === 1 ? 'resultado' : 'resultados'}</p>
    {!rows.length && <Card><Empty>A pesquisa não devolveu formações.</Empty></Card>}
    <div className="catalog-grid">{rows.map(course => {
      const enrolled = data.learning.some(row => row.courseId === course.id && row.type === 'Voluntary' && row.personId === session.personId)
      return <Card className="course-card" key={course.id}>
        <div className="card-heading"><ProviderMark provider={course.provider} /><Badge>{course.active ? course.category : 'Inativa'}</Badge></div>
        <h2>{course.title}</h2><p className="muted small">{course.description}</p>
        <div className="course-meta"><span>{course.provider} · {course.hours === null ? 'Duração indisponível' : `${course.hours} h`}</span><strong>{course.cost ? money(course.cost) : 'Gratuita'}</strong></div>
        <div className="actions">
          <ExternalLink url={course.url} />
          {session.role === 'Employee' && course.active && (course.cost
            ? <button className="btn small-btn primary" onClick={() => setRequest(course)}>Pedir aprovação</button>
            : <button className="btn small-btn primary" disabled={busy || enrolled} onClick={() => void run({ type: 'enrol', courseId: course.id }, 'Inscrição registada.')}>{enrolled ? 'Já inscrito' : 'Inscrever-me'}</button>)}
          {training && <>
            <button className="btn small-btn" onClick={() => setEditor(course)}>Editar</button>
            {course.active && <><button className="btn small-btn" onClick={() => go('assignments', { course: course.id })}>Atribuir</button>
              <button className="btn small-btn danger" onClick={() => setRetire(course)}>Desativar</button></>}
          </>}
        </div>
      </Card>
    })}</div>
    {editor !== undefined && <CourseEditor course={editor} onClose={() => setEditor(undefined)} />}
    {request && <RequestForm course={request} onClose={() => setRequest(null)} />}
    {retire && <Overlay title="Desativar formação" onClose={() => setRetire(null)}>
      <p>{retire.title}</p><p className="muted">A desativação bloqueia novas atribuições e inscrições. O histórico e as obrigações existentes continuam disponíveis.</p>
      <div className="form-actions"><button className="btn" onClick={() => setRetire(null)}>Cancelar</button>
        <button className="btn danger" disabled={busy} onClick={async () => { if (await run({ type: 'deactivate', id: retire.id }, 'Formação desativada.')) setRetire(null) }}>Desativar</button></div>
    </Overlay>}
  </>
}
