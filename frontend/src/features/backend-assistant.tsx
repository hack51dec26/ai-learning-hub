import { learningHubApi, type ApiSession } from '../data/gateway'
import { AssistantChat } from './assistant'

const suggestions: Record<ApiSession['role'], string[]> = {
  EMPLOYEE: ['What mandatory training do I still need to complete?', 'What is my next deadline?', 'What is my compliance status?'],
  MANAGER: ['Who is at risk in my team?', 'Which direct reports are non-compliant?', 'What is my team compliance status?'],
  TRAINING: ['What is compliance by business unit?', 'What are the training KPIs?', 'Were there any IFCAM synchronisation exceptions?'],
  FINANCE: [],
}

export function BackendAssistant({ session, open, onClose }: { session: ApiSession; open: boolean; onClose: () => void }) {
  return <AssistantChat open={open} onClose={onClose} suggestions={suggestions[session.role]} questionLimit={500}
    description="Ask about training, deadlines and metrics available to your role."
    onAsk={async (question, signal) => {
      const result = await learningHubApi.ask(session, question, signal)
      if (typeof result?.answer !== 'string' || !result.answer.trim()) {
        throw new Error('The assistant returned an unexpected response.')
      }
      return result
    }} />
}
