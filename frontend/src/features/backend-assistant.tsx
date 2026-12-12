import { learningHubApi, type ApiSession } from '../data/gateway'
import { AssistantChat } from './assistant'

const suggestions: Record<ApiSession['role'], string[]> = {
  EMPLOYEE: ['What mandatory training do I still need to complete?', 'What is my next deadline?', 'What is my compliance status?'],
  MANAGER: ['Who is at risk in my team?', 'Which direct reports are non-compliant?', 'What is my team compliance status?'],
  TRAINING: ['What is compliance by business unit?', 'What are the training KPIs?', 'Were there any IFCAM synchronisation exceptions?'],
  FINANCE: [],
}

export function BackendAssistant({ session, onClose }: { session: ApiSession; onClose: () => void }) {
  return <AssistantChat onClose={onClose} suggestions={suggestions[session.role]}
    description="Ask about training, deadlines and metrics available to your role."
    onAsk={async (question, signal) => {
      const result = await learningHubApi.ask(session, question, signal)
      if (typeof result?.answer !== 'string') throw new Error('The assistant returned an unexpected response.')
      return result.explanation?.status === 'OK' && result.explanation.text
        ? result.answer + '\n\n' + result.explanation.text
        : result.answer
    }} />
}
