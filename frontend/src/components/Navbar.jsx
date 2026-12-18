import { PROVIDERS } from '../constants/providers'
import { BrandIcon, ChatIcon, SettingsIcon } from './Icons'

export default function Navbar({ activePage, onNavigate, settings }) {
  const providerMeta = PROVIDERS.find((p) => p.id === settings.provider) || PROVIDERS[0]
  const hasApiKey = !providerMeta.requiresApiKey || Boolean(settings.apiKey?.trim())

  return (
    <header className="navbar">
      <div className="navbar-inner">
        <div className="brand">
          <div className="brand-icon">
            <BrandIcon />
          </div>
          <div>
            <div className="brand-title">Multi-Agent Debate Studio</div>
            <div className="brand-subtitle">3-Agent Cross-Examination & Consensus Judge</div>
          </div>
        </div>

        <nav className="nav-center" aria-label="Primary navigation">
          <button
            type="button"
            className={`nav-tab ${activePage === 'chat' ? 'active' : ''}`}
            onClick={() => onNavigate('chat')}
          >
            <ChatIcon />
            Chatbot
          </button>
          <button
            type="button"
            className={`nav-tab ${activePage === 'settings' ? 'active' : ''}`}
            onClick={() => onNavigate('settings')}
          >
            <SettingsIcon />
            Settings
          </button>
        </nav>

        <div className="nav-status">
          <span className="status-pill">
            {providerMeta.name} · {settings.maxRounds}R
          </span>
          <span className="status-pill">
            {settings.earlyExitEnabled
              ? `Early Exit ≥ ${Number(settings.earlyExitConfidenceThreshold).toFixed(2)}`
              : 'Early Exit Off'}
          </span>
          {hasApiKey ? (
            <span className="status-pill ok">
              <span className="dot" />
              API Key Ready
            </span>
          ) : (
            <button
              type="button"
              className="status-pill warn"
              onClick={() => onNavigate('settings')}
            >
              <span className="dot" />
              Set API Key
            </button>
          )}
        </div>
      </div>
    </header>
  )
}
