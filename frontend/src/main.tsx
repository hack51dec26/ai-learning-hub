import { createRoot } from 'react-dom/client'
import { BackendApp } from './features/backend'
import './styles.css'

createRoot(document.getElementById('root')!).render(<BackendApp />)
