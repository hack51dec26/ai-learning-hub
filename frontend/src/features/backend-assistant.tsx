import { count, date } from '../components/ui'
import { learningHubApi, type ApiSession } from '../data/gateway'
import { AssistantChat } from './assistant'

interface Query {
  prompt: string
  answer: (session: ApiSession, signal: AbortSignal) => Promise<string>
}

const queries: Record<ApiSession['role'], Query[]> = {
  EMPLOYEE: [
    {
      prompt: 'Qual é a minha Business Unit?',
      async answer(session, signal) {
        const profile = await learningHubApi.profile(session, signal)
        return profile.businessUnit
          ? `A sua Business Unit é ${profile.businessUnit}.`
          : 'O seu perfil não tem uma Business Unit registada.'
      },
    },
    {
      prompt: 'Quais são os meus códigos PIFOR?',
      async answer(session, signal) {
        const profile = await learningHubApi.profile(session, signal)
        const { pifor } = await learningHubApi.employee(session, profile.employeeId, signal)
        return pifor.codes.length
          ? `Os seus códigos PIFOR são ${pifor.codes.join(', ')}.`
          : 'Não há códigos PIFOR aplicáveis ao seu perfil.'
      },
    },
  ],
  MANAGER: [
    {
      prompt: 'Quantos subordinados diretos ativos tenho?',
      async answer(session, signal) {
        const reports = await learningHubApi.reports(session, false, signal)
        return `A sua equipa tem ${count(reports.length)} subordinados diretos ativos.`
      },
    },
    {
      prompt: 'Quantos subordinados diretos tenho no total?',
      async answer(session, signal) {
        const reports = await learningHubApi.reports(session, true, signal)
        const active = reports.filter(report => report.activeOnReferenceDate).length
        return `A sua equipa tem ${count(reports.length)} subordinados diretos, dos quais ${count(active)} estão ativos.`
      },
    },
  ],
  TRAINING: [
    {
      prompt: 'Qual é a população ativa?',
      async answer(session, signal) {
        const population = await learningHubApi.population(session, signal)
        return `Em ${date(population.referenceDate)}, a população ativa é de ${count(population.total)} pessoas: ${count(population.internal)} internas e ${count(population.external)} externas.`
      },
    },
    {
      prompt: 'Quantos movimentos de RH estão pendentes?',
      async answer(session, signal) {
        const movements = await learningHubApi.movements(session, signal)
        const pending = movements.filter(movement => movement.state === 'PENDING').length
        return `Há ${count(pending)} movimentos de RH pendentes.`
      },
    },
  ],
  FINANCE: [],
}

const normalize = (text: string) => text.normalize('NFD')
  .replace(/\p{Diacritic}/gu, '')
  .toLocaleLowerCase('pt-PT')
  .replace(/[?!.]+$/u, '')
  .replace(/\s+/gu, ' ')
  .trim()

export function BackendAssistant({ session, onClose }: { session: ApiSession; onClose: () => void }) {
  const available = queries[session.role]
  return <AssistantChat
    onClose={onClose}
    description="Use as perguntas sugeridas para consultar dados do seu perfil. As respostas generativas aguardam o serviço de IA."
    suggestions={available.map(query => query.prompt)}
    onAsk={async (message, signal) => {
      const question = normalize(message)
      const query = available.find(item => normalize(item.prompt) === question)
      return query
        ? query.answer(session, signal)
        : 'Por agora, só consigo responder às perguntas sugeridas para este perfil.'
    }}
  />
}
