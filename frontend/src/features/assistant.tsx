import { useEffect, useRef, useState } from 'react'
import { Icon, Overlay } from '../components/ui'
import { useApp } from '../data/context'
import type { ScopeFilter } from '../data/model'
import { prompts } from '../data/prompts'

export function Assistant({ initial, scope, onClose }: { initial?: string; scope?: ScopeFilter; onClose: () => void }) {
  const { api, session } = useApp()
  const [input, setInput] = useState('')
  const [messages, setMessages] = useState<{ question: string; answer?: string }[]>([])
  const [pending, setPending] = useState(false)
  const end = useRef<HTMLDivElement>(null)
  const request = useRef<AbortController | null>(null)

  async function ask(question: string) {
    if (!question.trim() || request.current) return
    const controller = new AbortController()
    request.current = controller
    setInput('')
    setPending(true)
    setMessages(previous => [...previous, { question }])
    let answer: string
    try { answer = await api.ask(session, question, scope, controller.signal) }
    catch (error) { answer = error instanceof Error ? error.message : 'Ocorreu um erro ao consultar o assistente.' }
    if (!controller.signal.aborted) {
      setMessages(previous => previous.map((entry, index) => index === previous.length - 1 ? { ...entry, answer } : entry))
      setPending(false)
    }
    if (request.current === controller) request.current = null
  }

  useEffect(() => {
    if (initial) void ask(initial)
    return () => { request.current?.abort(); request.current = null }
  }, [initial])

  useEffect(() => { end.current?.scrollIntoView({ block: 'nearest' }) }, [messages])

  return <Overlay title="Assistente KLX" onClose={onClose} drawer>
    <p className="muted">{api.demo ? 'Experimente as perguntas sugeridas com os dados de demonstração.' : 'Consulte formações, prazos e indicadores disponíveis para a sua sessão.'}</p>
    <div className="assistant-suggestions">{prompts[session.role].map(prompt =>
      <button key={prompt} className="btn" disabled={pending} onClick={() => void ask(prompt)}>{prompt}<Icon name="arrow" size={15} /></button>)}</div>
    <div className="chat" aria-live="polite">{messages.map((entry, index) =>
      <div className="chat-turn" key={index}><p className="chat-question">{entry.question}</p><p className="chat-answer">{entry.answer ?? 'A consultar…'}</p></div>)}
      <div ref={end} />
    </div>
    <form className="chat-form" onSubmit={event => { event.preventDefault(); void ask(input.trim()) }}>
      <input aria-label="Pergunta para o assistente" placeholder="Escreva a sua pergunta" value={input} onChange={event => setInput(event.target.value)} />
      <button className="btn primary" disabled={!input.trim() || pending}>Enviar</button>
    </form>
  </Overlay>
}
