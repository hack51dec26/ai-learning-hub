import { useId, useRef, useState, type ReactNode } from 'react'
import { Icon } from './ui'
import { readTheme, setTheme, type Theme } from '../data/theme'

interface WorkspaceShellProps {
  title: string
  navigation: (close: () => void) => ReactNode
  actions?: ReactNode
  footer?: ReactNode
  profile?: { name: string; caption: string }
  children: ReactNode
}

export function WorkspaceShell({ title, navigation, actions, footer, profile, children }: WorkspaceShellProps) {
  const [menu, setMenu] = useState(false)
  const [theme, setSelectedTheme] = useState(readTheme)
  const navigationId = useId()
  const mainRef = useRef<HTMLElement>(null)
  const initials = profile?.name.split(' ').slice(0, 2).map(word => word[0]).join('')

  return <>
    <a className="skip" href="#content" onClick={event => {
      event.preventDefault()
      mainRef.current?.focus()
    }}>Skip to main content</a>
    <div className="app-shell">
      <aside className={menu ? 'sidebar sidebar-open' : 'sidebar'} id={navigationId}>
        <div className="wordmark"><span>KLX</span><strong>Learning Hub</strong></div>
        <nav className="side-nav" aria-label="Main navigation">{navigation(() => setMenu(false))}</nav>
        <div className="side-footer">
          {footer}
          {profile && <div className="sidebar-profile">
            <span className="avatar">{initials}</span>
            <div><strong>{profile.name}</strong><small>{profile.caption}</small></div>
          </div>}
        </div>
      </aside>
      <div className="workspace">
        <header className="topbar">
          <div className="breadcrumb">
            <button type="button" aria-label={menu ? 'Close menu' : 'Open menu'} className="icon-btn menu-toggle"
              aria-expanded={menu} aria-controls={navigationId} onClick={() => setMenu(!menu)}><Icon name="menu" /></button>
            <span className="crumb-home">Learning Hub</span><Icon name="chevron" size={14} /><strong>{title}</strong>
          </div>
          <div className="topbar-actions">
            {actions}
            <label className="theme-picker">
              <span className="sr-only">Colour theme</span>
              <select value={theme} onChange={event => {
                const next = event.target.value as Theme
                setSelectedTheme(next)
                setTheme(next)
              }}>
                <option value="dark">Dark</option>
                <option value="light">Light</option>
              </select>
            </label>
          </div>
        </header>
        <main className="main" id="content" ref={mainRef} tabIndex={-1}>{children}</main>
      </div>
    </div>
  </>
}
