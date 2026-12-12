import { learningHubApi, type ApiSession } from '../data/gateway'
import { AssistantChat } from './assistant'

const suggestions: Record<ApiSession['role'], string[]> = {
  EMPLOYEE: ['Que formações obrigatórias tenho pendentes?', 'Qual é o meu próximo prazo?', 'Qual é o meu estado de compliance?'],
  MANAGER: ['Quem está em risco na minha equipa?', 'Que prazos tem a minha equipa?', 'Qual é o compliance da minha equipa?'],
  TRAINING: ['Qual é o compliance por BU?', 'Quais são os KPIs de formação?', 'Houve exceções na sincronização IFCAM?'],
  FINANCE: [],
}

export function BackendAssistant({ session, onClose }: { session: ApiSession; onClose: () => void }) {
  return <AssistantChat onClose={onClose} suggestions={suggestions[session.role]}
    description="Pergunte sobre formações, prazos e indicadores disponíveis para o seu perfil."
    onAsk={async (question, signal) => {
      const result = await learningHubApi.ask(session, question, signal)
      if (typeof result?.answer !== 'string') throw new Error('A resposta do assistente veio num formato inesperado.')
      return result.explanation?.status === 'OK' && result.explanation.text
        ? result.answer + '\n\n' + result.explanation.text
        : result.answer
    }} />
}
