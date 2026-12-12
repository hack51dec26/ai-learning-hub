import { useEffect, useRef, useState } from 'react'
import { date, ErrorMessage, Icon, Overlay } from '../components/ui'
import type { AssistantAnswer } from '../data/api-contracts'
import { useApp } from '../data/context'
import type { ScopeFilter } from '../data/model'
import { prompts } from '../data/prompts'

export function Assistant({ initial, scope, onClose }: { initial?: string; scope?: ScopeFilter; onClose: () => void }) {
  const { api, session } = useApp()
  return <AssistantChat initial={initial} onClose={onClose} suggestions={prompts[session.role]}
    description={api.demo ? 'Try the suggested questions with the demo data.' : 'Explore the data available to your session.'}
    onAsk={async (question, signal) => ({ answer: await api.ask(session, question, scope, signal) })} />
}

type Reply = Pick<AssistantAnswer, 'answer'> & Partial<Omit<AssistantAnswer, 'answer'>>
type Turn = { id: number; question: string } & (
  { status: 'pending' | 'cancelled' } | { status: 'answered'; reply: Reply } | { status: 'error'; message: string }
)

interface AssistantChatProps {
  initial?: string
  open?: boolean
  description: string
  suggestions: string[]
  questionLimit?: number
  onAsk: (question: string, signal: AbortSignal) => Promise<Reply>
  onClose: () => void
}

function AnswerDetails({ reply }: { reply: Reply }) {
  const explanation = reply.explanation?.status === 'OK' ? reply.explanation.text : null
  return <>
    {reply.refused && <p className="small muted">Request declined</p>}
    <p className="chat-answer">{reply.answer}</p>
    {explanation && <p className="chat-answer">{explanation}</p>}
    {!reply.refused && !!reply.prioritizedActions?.length && <details className="chat-details">
      <summary>Priority actions</summary>
      <ol>{reply.prioritizedActions.map(action => <li key={action.code} value={action.priority}>
        <strong>{action.title}</strong>
        <p>{action.reason}</p>
        <p>{action.suggestedStep}</p>
      </li>)}</ol>
    </details>}
    {!!reply.warnings?.length && <ul className="chat-warnings">
      {[...new Set(reply.warnings)].map(warning => <li key={warning}>{warning}</li>)}
    </ul>}
    {(reply.referenceDate || !!reply.sources?.length) && <details className="chat-details">
      <summary>Reference date and sources</summary>
      {reply.referenceDate && <p>Reference date <time dateTime={reply.referenceDate}>{date(reply.referenceDate)}</time></p>}
      {!!reply.sources?.length && <ul>{[...new Set(reply.sources)].map(source => <li key={source}>{source}</li>)}</ul>}
    </details>}
  </>
}

export function AssistantChat({ initial, open = true, description, suggestions, questionLimit, onAsk, onClose }: AssistantChatProps) {
  const [input, setInput] = useState('')
  const [turns, setTurns] = useState<Turn[]>([])
  const nextId = useRef(0)
  const end = useRef<HTMLDivElement>(null)
  const request = useRef<{ turn: Turn; controller: AbortController } | null>(null)
  const pending = turns.some(turn => turn.status === 'pending')

  function updateTurn(updated: Turn) {
    setTurns(previous => previous.map(turn => turn.id === updated.id ? updated : turn))
  }

  async function ask(raw: string, retryId?: number) {
    const question = raw.trim()
    if (!question || request.current || (questionLimit !== undefined && question.length > questionLimit)) return
    const turn: Turn = { id: retryId ?? nextId.current++, question, status: 'pending' }
    const controller = new AbortController()
    request.current = { turn, controller }
    if (retryId === undefined) {
      setInput('')
      setTurns(previous => [...previous, turn])
    } else updateTurn(turn)

    try {
      const reply = await onAsk(question, controller.signal)
      if (!controller.signal.aborted) updateTurn({ ...turn, status: 'answered', reply })
    } catch (error) {
      if (!controller.signal.aborted) {
        const message = error instanceof Error ? error.message : 'The assistant could not complete the request.'
        updateTurn({ ...turn, status: 'error', message })
      }
    } finally {
      if (request.current?.controller === controller) request.current = null
    }
  }

  function cancel() {
    const active = request.current
    if (!active) return
    request.current = null
    active.controller.abort()
    updateTurn({ ...active.turn, status: 'cancelled' })
  }

  useEffect(() => {
    if (initial) void ask(initial)
    return () => {
      request.current?.controller.abort()
      request.current = null
    }
  }, [initial])

  useEffect(() => {
    if (open) end.current?.scrollIntoView({ block: 'nearest' })
  }, [open, turns])

  if (!open) return null
  const latest = turns.at(-1)
  const suggested = latest?.status === 'answered' ? latest.reply.suggestedFollowUps : turns.length === 0 ? suggestions : []
  const promptsToShow = [...new Set(suggested)].filter(prompt =>
    prompt.trim() && (questionLimit === undefined || prompt.trim().length <= questionLimit))

  return <Overlay title="KLx Assistant" onClose={() => { cancel(); onClose() }} drawer className="assistant-panel">
    <div className="chat-thread">
      {turns.length === 0 && <p className="muted">{description}</p>}
      <div className="chat" role="log" aria-label="Conversation">
        {turns.map(turn => <div className="chat-turn" key={turn.id}>
          <p className="chat-question">{turn.question}</p>
          {turn.status === 'answered' && <AnswerDetails reply={turn.reply} />}
          {turn.status === 'pending' && <p className="chat-answer muted">Waiting for the assistant…</p>}
          {turn.status === 'error' && <ErrorMessage>{turn.message}</ErrorMessage>}
          {turn.status === 'cancelled' && <p className="small muted">Request cancelled.</p>}
          {(turn.status === 'error' || turn.status === 'cancelled') && <div>
            <button type="button" className="btn small-btn" disabled={pending}
              onClick={() => void ask(turn.question, turn.id)}>Retry question</button>
          </div>}
        </div>)}
      </div>
      {!!promptsToShow.length && <div className="assistant-suggestions" role="group" aria-label={turns.length ? 'Follow-up questions' : 'Suggested questions'}>
        {promptsToShow.map(prompt => <button key={prompt} type="button" className="btn" disabled={pending}
          onClick={() => void ask(prompt)}>{prompt}<Icon name="arrow" size={15} /></button>)}
      </div>}
      <div ref={end} />
    </div>
    <form className="chat-form" onSubmit={event => { event.preventDefault(); void ask(input) }}>
      <input aria-label="Question for the assistant" placeholder="Ask a question" maxLength={questionLimit}
        value={input} onChange={event => setInput(event.target.value)} />
      {pending
        ? <button type="button" className="btn" onClick={cancel}>Cancel</button>
        : <button type="submit" className="btn primary" disabled={!input.trim()}>Send</button>}
    </form>
  </Overlay>
}
