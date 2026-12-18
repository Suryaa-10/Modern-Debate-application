import { useMemo, useState } from 'react'
import { AGENT_SLOTS, DEFAULT_SETTINGS, PROVIDERS } from '../constants/providers'
import { fetchAvailableModels, testProviderConnection } from '../utils/api'
import { EyeIcon } from './Icons'

const PRIORITY_GROQ_MODELS = ['llama-3.1-8b-instant', 'llama-3.3-70b-versatile']

function prioritizeModels(models) {
  return [...models].sort((a, b) => {
    const idxA = PRIORITY_GROQ_MODELS.indexOf(a)
    const idxB = PRIORITY_GROQ_MODELS.indexOf(b)
    if (idxA !== -1 && idxB !== -1) return idxA - idxB
    if (idxA !== -1) return -1
    if (idxB !== -1) return 1
    return a.localeCompare(b)
  })
}

function formatModelOptionLabel(modelId) {
  if (modelId === 'llama-3.1-8b-instant') return 'llama-3.1-8b-instant ★ (Free · Fast)'
  if (modelId === 'llama-3.3-70b-versatile') return 'llama-3.3-70b-versatile ★ (Free · Versatile)'
  return modelId
}

function detectProviderFromKey(apiKey) {
  const trimmed = (apiKey || '').trim()
  if (!trimmed) return null
  if (trimmed.startsWith('gsk_')) return 'groq'
  if (trimmed.startsWith('sk-or-')) return 'openrouter'
  if (trimmed.startsWith('AIza')) return 'gemini'
  if (trimmed.startsWith('sk-')) return 'openai'
  return null
}

export default function SettingsPage({ settings, onChangeSettings, onBackToChat }) {
  const [showKey, setShowKey] = useState(false)
  const [showAdvanced, setShowAdvanced] = useState(false)
  const [testing, setTesting] = useState(false)
  const [testResult, setTestResult] = useState(null)
  const [fetchingModels, setFetchingModels] = useState(false)
  const [liveModels, setLiveModels] = useState([])
  const [modelsNotice, setModelsNotice] = useState(null)
  const [savedNotice, setSavedNotice] = useState(false)

  const currentProvider = PROVIDERS.find((p) => p.id === settings.provider) || PROVIDERS[0]
  const detectedProviderId = useMemo(() => detectProviderFromKey(settings.apiKey), [settings.apiKey])
  const detectedProvider = detectedProviderId
    ? PROVIDERS.find((p) => p.id === detectedProviderId)
    : null
  const showProviderMismatch =
    detectedProvider &&
    detectedProvider.id !== settings.provider &&
    !settings.customBaseUrl?.trim()

  const availableModels = useMemo(() => {
    const baseList = liveModels.length > 0 ? liveModels : currentProvider.suggestedModels
    return settings.provider === 'groq' ? prioritizeModels(baseList) : baseList
  }, [liveModels, currentProvider.suggestedModels, settings.provider])

  const updateField = (patch) => {
    setTestResult(null)
    onChangeSettings({ ...settings, ...patch })
  }

  const handleSelectProvider = (providerId) => {
    const meta = PROVIDERS.find((p) => p.id === providerId) || PROVIDERS[0]
    const defaultModel = meta.suggestedModels[0] || ''
    const altModel = meta.suggestedModels[1] || defaultModel
    setLiveModels([])
    setModelsNotice(null)
    updateField({
      provider: providerId,
      customBaseUrl: providerId === 'custom' ? (settings.customBaseUrl || meta.defaultBaseUrl) : '',
      agent1Model: defaultModel,
      agent2Model: altModel,
      agent3Model: defaultModel,
      judgeModel: defaultModel,
    })
  }

  const applyModelToAll = (modelName) => {
    if (!modelName) return
    updateField({
      agent1Model: modelName,
      agent2Model: modelName,
      agent3Model: modelName,
      judgeModel: modelName,
    })
  }

  const handleFetchModels = async (autoSelectIfInvalid = false) => {
    setFetchingModels(true)
    setModelsNotice(null)
    try {
      const res = await fetchAvailableModels({
        provider: settings.provider,
        apiKey: settings.apiKey,
        baseUrl: settings.customBaseUrl || currentProvider.defaultBaseUrl,
      })
      if (res.success && Array.isArray(res.models) && res.models.length > 0) {
        setLiveModels(res.models)
        setModelsNotice({
          success: true,
          message: `Loaded ${res.models.length} live model(s) from ${currentProvider.name}.`,
        })
        if (autoSelectIfInvalid && !res.models.includes(settings.agent1Model)) {
          const preferred =
            res.models.find((m) => /llama|gpt-4o-mini|gemini-2|qwen/i.test(m)) || res.models[0]
          return preferred
        }
      } else {
        setModelsNotice({
          success: false,
          message: res.message || 'No models returned by provider.',
        })
      }
    } catch (err) {
      setModelsNotice({
        success: false,
        message: err.message || 'Could not fetch models from backend.',
      })
    } finally {
      setFetchingModels(false)
    }
    return null
  }

  const handleTestConnection = async () => {
    setTesting(true)
    setTestResult(null)
    try {
      const configuredModels = [
        settings.agent1Model,
        settings.agent2Model,
        settings.agent3Model,
        settings.judgeModel,
      ].filter((m) => Boolean(m && m.trim()))
      const res = await testProviderConnection({
        provider: settings.provider,
        apiKey: settings.apiKey,
        baseUrl: settings.customBaseUrl || currentProvider.defaultBaseUrl,
        model: settings.agent1Model,
        models: configuredModels,
      })
      setTestResult(res)

      if (!res.success && /model_not_found|does not exist|404/i.test(res.message || '')) {
        await handleFetchModels(false)
      }
    } catch (err) {
      setTestResult({
        success: false,
        message: err.message || 'Could not reach Spring Boot backend.',
      })
    } finally {
      setTesting(false)
    }
  }

  const handleSaveAndReturn = () => {
    setSavedNotice(true)
    setTimeout(() => setSavedNotice(false), 1800)
  }

  const handleReset = () => {
    setTestResult(null)
    setLiveModels([])
    setModelsNotice(null)
    onChangeSettings({ ...DEFAULT_SETTINGS })
  }

  const firstSuggestedLiveModel =
    PRIORITY_GROQ_MODELS.find((m) => liveModels.includes(m)) ||
    liveModels.find((m) => /llama|gpt-4o-mini|gemini-2|qwen|mistral|deepseek/i.test(m)) ||
    liveModels[0]

  const invalidSlots = useMemo(() => {
    if (liveModels.length === 0) return []
    return AGENT_SLOTS.filter((slot) => !liveModels.includes((settings[slot.key] || '').trim()))
  }, [liveModels, settings])

  const replaceInvalidModels = (replacementModel) => {
    if (!replacementModel) return
    const patch = {}
    for (const slot of invalidSlots) {
      patch[slot.key] = replacementModel
    }
    updateField(patch)
  }

  return (
    <div className="settings-layout">
      <div className="settings-header">
        <div>
          <h1>Debate & Model Settings</h1>
          <p>
            Configure your own API key, choose models for each debate agent & judge, control debate rounds, and tune the dynamic early-exit confidence threshold.
          </p>
        </div>
        <div style={{ display: 'flex', gap: 10, flexWrap: 'wrap' }}>
          <button type="button" className="btn" onClick={handleReset}>
            Reset Defaults
          </button>
          <button type="button" className="btn btn-primary" onClick={onBackToChat}>
            Go to Chatbot
          </button>
        </div>
      </div>

      {/* 1. Provider & API Key */}
      <section className="settings-section">
        <div className="section-title">
          <div>
            <h2>1. API Provider & Your API Key</h2>
            <p className="section-desc">
              Your API key is stored locally in your browser and sent directly to the Spring Boot debate backend when you ask a question.
            </p>
          </div>
        </div>

        <div className="provider-grid">
          {PROVIDERS.map((p) => (
            <button
              key={p.id}
              type="button"
              className={`provider-card ${settings.provider === p.id ? 'selected' : ''}`}
              onClick={() => handleSelectProvider(p.id)}
            >
              <div className="provider-card-name">{p.name}</div>
              <div className="provider-card-url">{p.defaultBaseUrl}</div>
            </button>
          ))}
        </div>

        {showProviderMismatch && (
          <div className="alert-banner">
            <span>
              Your API key prefix looks like a <strong>{detectedProvider.name}</strong> key, but{' '}
              <strong>{currentProvider.name}</strong> is currently selected.
            </span>
            <button
              type="button"
              className="btn btn-primary btn-sm"
              onClick={() => handleSelectProvider(detectedProvider.id)}
            >
              Switch to {detectedProvider.name}
            </button>
          </div>
        )}

        <div className="field-grid">
          <div className="field">
            <label htmlFor="api-key-input">
              <span>
                {currentProvider.name} API Key{' '}
                {currentProvider.requiresApiKey ? '(Required)' : '(Optional for local)'}
              </span>
            </label>
            <div className="input-row">
              <input
                id="api-key-input"
                type={showKey ? 'text' : 'password'}
                className="input"
                value={settings.apiKey}
                onChange={(e) => updateField({ apiKey: e.target.value })}
                placeholder={
                  currentProvider.requiresApiKey
                    ? `Paste your ${currentProvider.name} API key...`
                    : 'Optional bearer token for local/custom endpoint'
                }
                autoComplete="off"
              />
              <button
                type="button"
                className="btn"
                onClick={() => setShowKey((prev) => !prev)}
                aria-label={showKey ? 'Hide API key' : 'Show API key'}
              >
                <EyeIcon visible={showKey} />
              </button>
            </div>
          </div>

          <div className="field">
            <label htmlFor="base-url-input">
              <span>API Base URL</span>
              <span className="field-hint">OpenAI-compatible</span>
            </label>
            <input
              id="base-url-input"
              type="text"
              className="input"
              value={settings.customBaseUrl}
              onChange={(e) => updateField({ customBaseUrl: e.target.value })}
              placeholder={currentProvider.defaultBaseUrl}
            />
          </div>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
          <button
            type="button"
            className="btn"
            disabled={testing}
            onClick={handleTestConnection}
          >
            {testing ? 'Testing All Agent Models...' : 'Test Connection (All Models)'}
          </button>
          <button
            type="button"
            className="btn"
            disabled={fetchingModels}
            onClick={() => handleFetchModels(false)}
          >
            {fetchingModels ? 'Loading Models...' : 'Fetch Live Models'}
          </button>
          <span className="field-hint">
            Verifies every configured agent & judge model and fetches models accessible with your API key.
          </span>
        </div>

        {testResult && (
          <div className={`test-result ${testResult.success ? 'ok' : 'fail'}`}>
            <span>{testResult.message}</span>
            {testResult.latencyMs > 0 && <span>{testResult.latencyMs} ms</span>}
          </div>
        )}

        {modelsNotice && (
          <div className={`test-result ${modelsNotice.success ? 'ok' : 'fail'}`}>
            <span>
              {modelsNotice.message}
              {invalidSlots.length > 0 && (
                <> — Unavailable in: {invalidSlots.map((s) => s.title).join(', ')}</>
              )}
            </span>
            {modelsNotice.success && firstSuggestedLiveModel && invalidSlots.length > 0 && (
              <button
                type="button"
                className="btn btn-primary btn-sm"
                onClick={() => replaceInvalidModels(firstSuggestedLiveModel)}
              >
                Fix unavailable slots ({firstSuggestedLiveModel})
              </button>
            )}
          </div>
        )}
      </section>

      {/* 2. Model Selection */}
      <section className="settings-section">
        <div className="section-title">
          <div>
            <h2>2. Select Models for Debate Agents & Judge</h2>
            <p className="section-desc">
              {liveModels.length > 0
                ? `Showing ${liveModels.length} live model(s) loaded from your provider, or type any custom model ID.`
                : 'Pick a preset model, click "Fetch Live Models" above to load your key\'s exact models, or type any custom model ID.'}
            </p>
          </div>
          <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
            <button
              type="button"
              className="btn btn-sm"
              disabled={fetchingModels}
              onClick={() => handleFetchModels(false)}
            >
              {fetchingModels ? 'Loading...' : `List ${currentProvider.name} Models`}
            </button>
            <button
              type="button"
              className="btn btn-sm"
              onClick={() => applyModelToAll(settings.agent1Model)}
            >
              Apply Agent 1 Model to All
            </button>
          </div>
        </div>

        <div className="field-grid">
          {AGENT_SLOTS.map((slot) => {
            const val = settings[slot.key] || ''
            const isListed = availableModels.includes(val)
            const isInvalidOnLive = liveModels.length > 0 && !liveModels.includes(val.trim())
            return (
              <div
                key={slot.id}
                className="slider-card"
                style={{ borderTop: `3px solid ${slot.accent}` }}
              >
                <div style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 8 }}>
                  <div>
                    <div style={{ fontSize: 14, fontWeight: 700 }}>{slot.title}</div>
                    <div className="field-hint">{slot.description}</div>
                  </div>
                  {isInvalidOnLive && (
                    <span className="badge danger">Not Available</span>
                  )}
                </div>

                <div className="field">
                  <label>{liveModels.length > 0 ? 'Available Provider Models' : 'Preset Model'}</label>
                  <select
                    className="select"
                    value={isListed ? val : '__custom__'}
                    onChange={(e) => {
                      if (e.target.value !== '__custom__') {
                        updateField({ [slot.key]: e.target.value })
                      }
                    }}
                  >
                    {availableModels.map((m) => (
                      <option key={m} value={m}>
                        {formatModelOptionLabel(m)}
                      </option>
                    ))}
                    {!isListed && <option value="__custom__">Custom ({val || 'enter below'})</option>}
                  </select>
                </div>

                <div className="field">
                  <label>Custom / Active Model ID</label>
                  <input
                    type="text"
                    className="input"
                    value={val}
                    onChange={(e) => updateField({ [slot.key]: e.target.value })}
                    placeholder="e.g. llama-3.1-8b-instant"
                  />
                </div>
              </div>
            )
          })}
        </div>

        <div>
          <button
            type="button"
            className="btn btn-sm"
            onClick={() => setShowAdvanced((prev) => !prev)}
          >
            {showAdvanced ? 'Hide' : 'Show'} Per-Agent API Key / Base URL Overrides
          </button>

          {showAdvanced && (
            <div className="field-grid" style={{ marginTop: 12 }}>
              {AGENT_SLOTS.map((slot) => (
                <div key={slot.id} className="slider-card">
                  <div style={{ fontSize: 13, fontWeight: 700 }}>{slot.title} Override</div>
                  <input
                    type="password"
                    className="input"
                    value={settings.agentApiKeys?.[slot.id] || ''}
                    onChange={(e) =>
                      updateField({
                        agentApiKeys: {
                          ...settings.agentApiKeys,
                          [slot.id]: e.target.value,
                        },
                      })
                    }
                    placeholder="Optional agent-specific API key"
                  />
                  <input
                    type="text"
                    className="input"
                    value={settings.agentBaseUrls?.[slot.id] || ''}
                    onChange={(e) =>
                      updateField({
                        agentBaseUrls: {
                          ...settings.agentBaseUrls,
                          [slot.id]: e.target.value,
                        },
                      })
                    }
                    placeholder="Optional agent-specific Base URL"
                  />
                </div>
              ))}
            </div>
          )}
        </div>
      </section>

      {/* 3. Debate Rounds & Dynamic Early Exit */}
      <section className="settings-section">
        <div className="section-title">
          <div>
            <h2>3. Debate Rounds & Dynamic Early Exit Confidence</h2>
            <p className="section-desc">
              Control how many critique rounds agents debate and the confidence threshold that stops debate early upon unanimous agreement.
            </p>
          </div>
        </div>

        <div className="field-grid">
          <div className="slider-card">
            <div className="slider-head">
              <div>
                <div style={{ fontSize: 14, fontWeight: 700 }}>Max Debate Rounds</div>
                <div className="field-hint">
                  Round 1 = Initial Arguments; Rounds 2+ = Cross-Examination & Critique.
                </div>
              </div>
              <span className="slider-value">{settings.maxRounds}</span>
            </div>

            <input
              type="range"
              min={1}
              max={10}
              step={1}
              className="range-input"
              value={settings.maxRounds}
              onChange={(e) => updateField({ maxRounds: Number(e.target.value) })}
            />

            <div className="input-row" style={{ justifyContent: 'space-between' }}>
              <span className="field-hint">Range: 1 to 10 rounds</span>
              <input
                type="number"
                min={1}
                max={10}
                className="input"
                style={{ width: 90 }}
                value={settings.maxRounds}
                onChange={(e) => {
                  const n = Math.max(1, Math.min(10, Number(e.target.value) || 1))
                  updateField({ maxRounds: n })
                }}
              />
            </div>
          </div>

          <div className="slider-card">
            <div className="slider-head">
              <div>
                <div style={{ fontSize: 14, fontWeight: 700 }}>
                  Dynamic Early Exit Max Confidence Score
                </div>
                <div className="field-hint">
                  Triggers early exit when active agents unanimously agree AND avg confidence ≥ threshold.
                </div>
              </div>
              <span className="slider-value">
                {Number(settings.earlyExitConfidenceThreshold).toFixed(2)}
              </span>
            </div>

            <input
              type="range"
              min={0.5}
              max={1.0}
              step={0.01}
              className="range-input"
              disabled={!settings.earlyExitEnabled}
              value={settings.earlyExitConfidenceThreshold}
              onChange={(e) =>
                updateField({ earlyExitConfidenceThreshold: Number(e.target.value) })
              }
            />

            <div className="input-row" style={{ justifyContent: 'space-between' }}>
              <span className="field-hint">Threshold: 0.50 (fast) to 1.00 (strict)</span>
              <input
                type="number"
                min={0.5}
                max={1.0}
                step={0.01}
                disabled={!settings.earlyExitEnabled}
                className="input"
                style={{ width: 90 }}
                value={settings.earlyExitConfidenceThreshold}
                onChange={(e) => {
                  const val = Math.max(0.5, Math.min(1.0, Number(e.target.value) || 0.6))
                  updateField({ earlyExitConfidenceThreshold: Number(val.toFixed(2)) })
                }}
              />
            </div>
          </div>
        </div>

        <div className="switch-row">
          <div>
            <div style={{ fontSize: 14, fontWeight: 700 }}>Enable Dynamic Early Exit</div>
            <div className="field-hint">
              When disabled, the panel always completes all {settings.maxRounds} configured debate round(s) before consensus judgment.
            </div>
          </div>
          <label className="switch">
            <input
              type="checkbox"
              checked={settings.earlyExitEnabled}
              onChange={(e) => updateField({ earlyExitEnabled: e.target.checked })}
            />
            <span className="switch-slider" />
          </label>
        </div>

        <div className="slider-card">
          <div className="slider-head">
            <div>
              <div style={{ fontSize: 14, fontWeight: 700 }}>Max Output Tokens per Agent</div>
              <div className="field-hint">
                Limits each response length to prevent rate-limit (OTPM 429) errors and truncated JSON on free-tier providers.
              </div>
            </div>
            <span className="slider-value">{settings.maxTokens || 600}</span>
          </div>
          <input
            type="range"
            min={256}
            max={2048}
            step={64}
            className="range-input"
            value={settings.maxTokens || 600}
            onChange={(e) => updateField({ maxTokens: Number(e.target.value) })}
          />
          <div className="input-row" style={{ justifyContent: 'space-between' }}>
            <span className="field-hint">Range: 256 to 2048 tokens (600 recommended for Groq)</span>
            <input
              type="number"
              min={256}
              max={4096}
              step={64}
              className="input"
              style={{ width: 90 }}
              value={settings.maxTokens || 600}
              onChange={(e) => {
                const n = Math.max(256, Math.min(4096, Number(e.target.value) || 600))
                updateField({ maxTokens: n })
              }}
            />
          </div>
        </div>

        <div style={{ display: 'flex', justifyContent: 'flex-end', alignItems: 'center', gap: 12 }}>
          {savedNotice && (
            <span style={{ fontSize: 13, color: '#86efac' }}>Settings saved!</span>
          )}
          <button type="button" className="btn" onClick={handleSaveAndReturn}>
            Save Settings
          </button>
          <button type="button" className="btn btn-primary" onClick={onBackToChat}>
            Start Debating →
          </button>
        </div>
      </section>
    </div>
  )
}
