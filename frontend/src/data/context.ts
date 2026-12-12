import { createContext, useContext } from 'react'
import type { Command, Gateway, Provider, ScopeFilter, Session, Snapshot } from './model'

export interface Application {
  session: Session;
  data: Snapshot;
  api: Gateway;
  busy: boolean;
  error?: string;
  run(command: Command, message?: string): Promise<boolean>;
  upload(provider: Provider, file: File): Promise<boolean>;
  download(kind: Parameters<Gateway['download']>[1], filename: string, runId?: string): Promise<void>;
  go(page: string, params?: Record<string, string>): void;
  params: URLSearchParams;
  openAssistant(question?: string, scope?: ScopeFilter): void;
}
export const AppContext = createContext<Application | null>(null)
export function useApp() {
  const context = useContext(AppContext)
  if (!context) throw new Error('Session unavailable.')
  return context
}
