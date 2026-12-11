import { createRoot } from 'react-dom/client'
import { App } from './app'
import { createGateway } from './data/gateway'
import './styles.css'

const root = createRoot(document.getElementById('root')!)
createGateway().then(
  api => root.render(<App api={api} />),
  () => root.render(<p role="alert">Não foi possível iniciar o KLX Learning Hub. Atualize a página para tentar novamente.</p>),
)
