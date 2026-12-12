import { ActionInbox, Card, count, date, ExternalLink, Icon, InboxItem, PageTitle, Truncate } from '../components/ui'
import { learningHubApi } from '../data/gateway'
import { routeHref } from '../data/navigation'
import { dayHint, Loading, relativeDays, type SessionProps, useLoad } from './api-view'
import { ApiStatus, attentionOf, urgency } from './status'

export function EmployeeInbox({ session }: SessionProps) {
  const overview = useLoad(signal => learningHubApi.dashboard(session, signal))
  if (!overview.value) return <Card><Loading {...overview} /></Card>
  const { compliance, courseUrls } = overview.value
  const trainings = compliance.obligations.filter(row => row.courseId && row.trainingStatus !== 'COMPLETED')
  const urgent = trainings.filter(row => ['NON_COMPLIANT', 'AT_RISK'].includes(row.compliance))
    .sort((a, b) => urgency(a.compliance) - urgency(b.compliance) || (a.targetDate ?? '').localeCompare(b.targetDate ?? ''))
  const overdue = urgent.filter(row => row.compliance === 'NON_COMPLIANT').length
  const total = compliance.obligations.filter(row => row.courseId).length
  const urgentCount = overdue || urgent.length
  const target = routeHref('learning', { estado: overdue ? 'atraso' : urgent.length ? 'vencer' : 'todas' })
  return <>
    <a className="hero compliance-link" href={target}>
      <div className="hero-content">
        <div className="hero-label"><span><Icon name="award" size={19} /></span> O meu estado de compliance</div>
        <ApiStatus value={compliance.status} />
        <p>{urgentCount ? `${count(urgentCount)} de ${count(total)} formações ${overdue ? 'em atraso' : 'em risco'}`
          : `${count(total)} ${total === 1 ? 'formação obrigatória' : 'formações obrigatórias'}`}</p>
      </div>
      <span className="hero-deadline"><Icon name="arrow" size={22} /> Ver formações</span>
    </a>
    <ActionInbox attention={attentionOf(urgent[0]?.compliance)} empty={!urgent.length ? 'Está tudo em dia.' : undefined}
      action={<a className="btn small-btn" href={routeHref('catalog')}>Explorar o catálogo</a>}>
      {urgent.slice(0, 5).map(row => {
        const url = row.courseId ? courseUrls?.[row.courseId] : undefined
        return <InboxItem key={row.courseId} title={<Truncate>{row.title}</Truncate>} icon={row.compliance === 'NON_COMPLIANT' ? 'alert' : 'clock'}
          attention={attentionOf(row.compliance)}
          status={<ApiStatus value={row.compliance} hint={dayHint(relativeDays(row.targetDate, compliance.referenceDate))} />}
          action={url ? <ExternalLink url={url}>Começar</ExternalLink> : <a className="btn small-btn" href={target}>Ver formação</a>}>
          Prazo {date(row.targetDate)}
        </InboxItem>
      })}
      {urgent.length > 5 && <a className="text-btn" href={target}>Consultar as {count(urgent.length)} formações prioritárias <Icon name="arrow" size={15} /></a>}
    </ActionInbox>
  </>
}

export function TrainingInbox({ session }: SessionProps) {
  const result = useLoad(async signal => {
    const [requests, certifications, movements, imports] = await Promise.all([
      learningHubApi.pendingRequests(session, signal), learningHubApi.certifications(session, signal, 'PENDING'),
      learningHubApi.movements(session, signal), learningHubApi.imports(session, signal),
    ])
    return [
      { title: 'Pedidos por aprovar', count: requests.length, icon: 'file', href: routeHref('requests', { estado: 'aguardam-me' }), description: 'Reveja os pedidos que aguardam a sua decisão.' },
      { title: 'Certificações por validar', count: certifications.length, icon: 'award', href: routeHref('certifications', { estado: 'por-validar' }), description: 'Confirme as evidências enviadas pelos colaboradores.' },
      { title: 'Movimentos de RH pendentes', count: movements.filter(row => row.state === 'PENDING').length, icon: 'users', href: routeHref('movements', { estado: 'pendentes' }), description: 'Consulte as alterações elegíveis na data de referência.' },
      { title: 'Importações com erros', count: imports.filter(row => (row.diagnosticsBySeverity?.ERROR ?? 0) > 0).length, icon: 'alert', href: routeHref('imports', { estado: 'erros' }), description: 'Abra os diagnósticos dos lotes com erros.' },
    ] as const
  })
  return <>
    <PageTitle title="Fila de trabalho" />
    {!result.value ? <Card><Loading {...result} /></Card> : <ActionInbox
      attention={result.value.some(item => item.icon === 'alert' && item.count > 0) ? 'overdue' : undefined}
      empty={!result.value.some(item => item.count) ? 'Está tudo em dia.' : undefined}
      action={<a className="btn small-btn" href={routeHref('executive')}>Abrir dashboard executivo</a>}>
      {result.value.map(item => <InboxItem key={item.title} icon={item.icon} title={`${count(item.count)} · ${item.title}`}
        attention={item.icon === 'alert' && item.count > 0 ? 'overdue' : undefined}
        action={<a className={item.count ? 'btn small-btn primary' : 'btn small-btn'} href={item.href}>Abrir lista</a>}>{item.description}</InboxItem>)}
    </ActionInbox>}
  </>
}
