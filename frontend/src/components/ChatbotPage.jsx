import { useEffect, useRef, useState } from 'react'
import { PROVIDERS, SAMPLE_QUESTIONS } from '../constants/providers'
import { stopDebate, streamDebate } from '../utils/api'
import { BrandIcon, ChevronIcon, RefreshIcon, SendIcon, StopIcon } from './Icons'

function formatConfidence(score) {
  const num = Number(score)
  if (Number.isNaN(num)) return '0%'
  return `${Math.round(Math.max(0, Math.min(1, num)) * 100)}%`
}

function AgentCard({ agent }) {
  const pct = Math.round(Math.max(0, Math.min(1, Number(agent.confidenceScore) || 0)) * 100)

  return (
    <div className={`agent-card ${agent.agentName}`}>
      <div className="agent-card-head">
        <span className="agent-name">{agent.roleLabel || agent.agentName}</span>
        {agent.failed ? (
          <span className="badge danger">Unavailable</span>
        ) : (
          <span className="badge">{pct}% conf</span>
        )}
      </div>

      <div className="agent-model">{agent.model}</div>

      <div className="confidence-bar-wrap">
        <div className="confidence-track">
          <div className="confidence-fill" style={{ width: `${pct}%` }} />
        </div>
        <span>{(Number(agent.confidenceScore) || 0).toFixed(2)}</span>
      </div>

      <div className="agent-answer-pill">Answer: {agent.finalAnswer || 'N/A'}</div>
      <div className="agent-reasoning">{agent.reasoning}</div>
    </div>
  )
}

function DebateMessageCard({ item, isStreaming, isBusy, onStop, onReload }) {
  const [showTranscript, setShowTranscript] = useState(true)
  const rounds = item.rounds || []
  const consensus = item.finalConsensus

  return (
    <div className="message-pair">
      <div className="user-bubble-row">
        <div className="user-bubble">{item.question}</div>
      </div>

      <div className="debate-card">
        <div className="debate-card-header">
          <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
            <span className="badge accent">
              {rounds.length} / {item.maxRounds || '?'} Rounds
            </span>
            {item.earlyExit && (
              <span className="badge early">⚡ Dynamic Early Exit</span>
            )}
            {item.cancelled && (
              <span className="badge danger">Stopped</span>
            )}
            {item.durationMs != null && (
              <span className="badge">{(item.durationMs / 1000).toFixed(1)}s</span>
            )}
          </div>

          <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
            {item.earlyExitReason && (
              <span style={{ fontSize: 12, color: '#86efac' }}>{item.earlyExitReason}</span>
            )}
            {!isStreaming && (
              <button
                type="button"
                className="btn btn-sm"
                disabled={isBusy}
                onClick={() => onReload(item)}
                title="Re-run this debate with current settings"
              >
                <RefreshIcon />
                Reload
              </button>
            )}
          </div>
        </div>

        {isStreaming && item.statusText && (
          <div className="live-progress" style={{ justifyContent: 'space-between' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
              <div className="spinner" />
              <span>{item.statusText}</span>
            </div>
            <button type="button" className="btn btn-danger btn-sm" onClick={onStop}>
              <StopIcon />
              Stop
            </button>
          </div>
        )}

        {item.error && (
          <div className="test-result fail">
            <span>{item.error}</span>
          </div>
        )}

        {consensus && (
          <div className="consensus-box">
            <div className="consensus-top">
              <div>
                <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 6, flexWrap: 'wrap' }}>
                  <span className="badge judge">Impartial Consensus Judge</span>
                  <span className="badge">{consensus.judgeModel}</span>
                  {consensus.unanimous && <span className="badge early">Unanimous</span>}
                </div>
                <div className="consensus-answer">{consensus.finalAnswer}</div>
              </div>
              <div style={{ minWidth: 130, textAlign: 'right' }}>
                <div style={{ fontSize: 12, color: 'var(--text-muted)', marginBottom: 4 }}>
                  Judge Confidence
                </div>
                <div style={{ fontSize: 20, fontWeight: 700, color: '#e9d5ff' }}>
                  {formatConfidence(consensus.confidenceScore)}
                </div>
              </div>
            </div>

            <div className="consensus-reasoning">{consensus.reasoning}</div>

            {consensus.voteTally && Object.keys(consensus.voteTally).length > 0 && (
              <div className="tally-row">
                <span>Confidence-Weighted Vote Tally:</span>
                {Object.entries(consensus.voteTally).map(([ans, weight]) => (
                  <span key={ans} className="badge">
                    {ans}: {Number(weight).toFixed(2)}
                  </span>
                ))}
              </div>
            )}
          </div>
        )}

        {rounds.length > 0 && (
          <>
            <button
              type="button"
              className="rounds-toggle"
              onClick={() => setShowTranscript((prev) => !prev)}
            >
              <span>
                Debate Transcript ({rounds.length} {rounds.length === 1 ? 'round' : 'rounds'})
              </span>
              <ChevronIcon open={showTranscript} />
            </button>

            {showTranscript && (
              <div className="rounds-list">
                {rounds.map((round) => {
                  const agentList = Object.values(round.agents || {})
                  return (
                    <div key={round.roundNumber} className="round-block">
                      <div className="round-header">
                        <span className="round-title">
                          Round {round.roundNumber} ·{' '}
                          {round.roundType === 'INITIAL' ? 'Initial Arguments' : 'Critique & Refinement'}
                        </span>
                        {round.earlyExitTriggered && (
                          <span className="badge early">Early Exit Triggered</span>
                        )}
                      </div>
                      <div className="agents-grid">
                        {agentList.map((agent) => (
                          <AgentCard key={agent.agentName} agent={agent} />
                        ))}
                      </div>
                    </div>
                  )
                })}
              </div>
            )}
          </>
        )}
      </div>
    </div>
  )
}

export default function ChatbotPage({ settings, messages, setMessages, onOpenSettings }) {
  const [input, setInput] = useState('')
  const [isRunning, setIsRunning] = useState(false)
  const activeRunRef = useRef(null)
  const bottomRef = useRef(null)
  const textareaRef = useRef(null)

  const providerMeta = PROVIDERS.find((p) => p.id === settings.provider) || PROVIDERS[0]
  const missingKey = providerMeta.requiresApiKey && !settings.apiKey?.trim()

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth' })
  }, [messages.length, isRunning])

  const updateMessageById = (id, updater) => {
    setMessages((prev) =>
      prev.map((msg) => (msg.id === id ? updater(msg) : msg))
    )
  }

  const runDebateForMessage = async ({ msgId, query, conversationHistory, replaceExisting }) => {
    const requestId = `req-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
    const initialEntry = {
      id: msgId,
      question: query,
      maxRounds: settings.maxRounds,
      rounds: [],
      earlyExit: false,
      earlyExitReason: null,
      finalConsensus: null,
      durationMs: null,
      cancelled: false,
      statusText: 'Starting multi-agent debate...',
      error: null,
    }

    if (replaceExisting) {
      setMessages((prev) => prev.map((m) => (m.id === msgId ? initialEntry : m)))
    } else {
      setMessages((prev) => [...prev, initialEntry])
    }
    setIsRunning(true)

    const controller = new AbortController()
    activeRunRef.current = { requestId, msgId, controller }

    try {
      await streamDebate(
        {
          requestId,
          query,
          conversationHistory,
          settings,
        },
        (eventName, data) => {
          if (eventName === 'debate_started') {
            updateMessageById(msgId, (m) => ({
              ...m,
              maxRounds: data.maxRounds,
              statusText: `Running up to ${data.maxRounds} debate round(s)...`,
            }))
          } else if (eventName === 'round_started') {
            const label = data.roundType === 'INITIAL' ? 'Initial Arguments' : 'Critique & Refinement'
            updateMessageById(msgId, (m) => {
              const exists = m.rounds.some((r) => r.roundNumber === data.roundNumber)
              const nextRounds = exists
                ? m.rounds
                : [
                    ...m.rounds,
                    {
                      roundNumber: data.roundNumber,
                      roundType: data.roundType,
                      agents: {},
                      earlyExitTriggered: false,
                    },
                  ]
              return {
                ...m,
                rounds: nextRounds,
                statusText: `Round ${data.roundNumber}: ${label} — querying 3 agents...`,
              }
            })
          } else if (eventName === 'agent_completed') {
            updateMessageById(msgId, (m) => ({
              ...m,
              rounds: m.rounds.map((r) =>
                r.roundNumber === data.roundNumber
                  ? {
                      ...r,
                      agents: {
                        ...r.agents,
                        [data.agent.agentName]: data.agent,
                      },
                    }
                  : r
              ),
            }))
          } else if (eventName === 'round_completed') {
            updateMessageById(msgId, (m) => ({
              ...m,
              rounds: m.rounds.map((r) =>
                r.roundNumber === data.round.roundNumber ? data.round : r
              ),
            }))
          } else if (eventName === 'early_exit') {
            updateMessageById(msgId, (m) => ({
              ...m,
              earlyExit: true,
              earlyExitReason: data.reason,
              statusText: `⚡ Dynamic early exit triggered at Round ${data.roundNumber}...`,
            }))
          } else if (eventName === 'judge_started') {
            updateMessageById(msgId, (m) => ({
              ...m,
              statusText: `Consensus Judge (${data.judgeModel}) is synthesizing the final answer...`,
            }))
          } else if (eventName === 'debate_completed') {
            const res = data.result
            updateMessageById(msgId, (m) => ({
              ...m,
              rounds: res.rounds,
              earlyExit: res.earlyExit,
              earlyExitReason: res.earlyExitReason,
              finalConsensus: res.finalConsensus,
              durationMs: res.durationMs,
              cancelled: false,
              statusText: null,
            }))
          } else if (eventName === 'cancelled') {
            updateMessageById(msgId, (m) => ({
              ...m,
              cancelled: true,
              error: data.message || 'Debate stopped by user.',
              statusText: null,
            }))
          } else if (eventName === 'error') {
            updateMessageById(msgId, (m) => ({
              ...m,
              error: data.error || 'Debate failed.',
              statusText: null,
            }))
          }
        },
        controller.signal
      )
    } catch (err) {
      if (err.name === 'AbortError') {
        updateMessageById(msgId, (m) => ({
          ...m,
          cancelled: true,
          error: 'Debate stopped by user.',
          statusText: null,
        }))
      } else {
        updateMessageById(msgId, (m) => ({
          ...m,
          error: err.message || 'Failed to connect to Spring Boot backend.',
          statusText: null,
        }))
      }
    } finally {
      setIsRunning(false)
      activeRunRef.current = null
    }
  }

  const handleSend = async (overrideText) => {
    const query = (overrideText ?? input).trim()
    if (!query || isRunning) return

    if (missingKey) {
      onOpenSettings()
      return
    }

    const msgId = `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`
    const conversationHistory = messages
      .filter((m) => m.finalConsensus?.finalAnswer)
      .slice(-4)
      .map((m) => ({
        question: m.question,
        answer: m.finalConsensus.finalAnswer,
      }))

    if (overrideText === undefined) setInput('')
    await runDebateForMessage({
      msgId,
      query,
      conversationHistory,
      replaceExisting: false,
    })
  }

  const handleReloadMessage = async (item) => {
    if (isRunning) return
    if (missingKey) {
      onOpenSettings()
      return
    }

    const itemIndex = messages.findIndex((m) => m.id === item.id)
    const priorMessages = itemIndex > 0 ? messages.slice(0, itemIndex) : []
    const conversationHistory = priorMessages
      .filter((m) => m.finalConsensus?.finalAnswer)
      .slice(-4)
      .map((m) => ({
        question: m.question,
        answer: m.finalConsensus.finalAnswer,
      }))

    await runDebateForMessage({
      msgId: item.id,
      query: item.question,
      conversationHistory,
      replaceExisting: true,
    })
  }

  const handleStop = () => {
    const active = activeRunRef.current
    if (!active) return
    active.controller.abort()
    stopDebate(active.requestId).catch(() => {
      // Best-effort backend process cancellation
    })
  }

  const handleReloadChat = () => {
    if (isRunning) {
      handleStop()
    }
    setMessages([])
    setInput('')
    textareaRef.current?.focus()
  }

  const handleKeyDown = (e) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault()
      handleSend()
    }
  }

  return (
    <div className="chat-layout">
      <div className="chat-topbar">
        <div className="chat-config-summary">
          <span>Active Debate Panel:</span>
          <span className="badge">A1: {settings.agent1Model}</span>
          <span className="badge">A2: {settings.agent2Model}</span>
          <span className="badge">A3: {settings.agent3Model}</span>
          <span className="badge judge">Judge: {settings.judgeModel}</span>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
          <button type="button" className="btn btn-sm" onClick={onOpenSettings}>
            Configure Debate
          </button>
          <button
            type="button"
            className="btn btn-sm"
            disabled={messages.length === 0 && !isRunning && !input.trim()}
            onClick={handleReloadChat}
            title="Stop active debate and start a fresh chat"
          >
            <RefreshIcon />
            Reload Chat
          </button>
        </div>
      </div>

      {missingKey && (
        <div className="alert-banner">
          <span>
            No API key is configured for <strong>{providerMeta.name}</strong>. Add your own API key in Settings before starting a debate.
          </span>
          <button type="button" className="btn btn-primary btn-sm" onClick={onOpenSettings}>
            Open Settings
          </button>
        </div>
      )}

      <div className="chat-feed">
        {messages.length === 0 ? (
          <div className="empty-state">
            <div className="brand-icon" style={{ width: 52, height: 52 }}>
              <BrandIcon />
            </div>
            <h2>Ask the Multi-Agent Debate Panel</h2>
            <p>
              Every question is analyzed independently by three specialized AI debaters
              (Analytical, Adversarial, and Methodical), cross-examined across up to{' '}
              <strong>{settings.maxRounds} rounds</strong>, and synthesized by an impartial{' '}
              <strong>Consensus Judge</strong>.
            </p>
            <div className="sample-grid">
              {SAMPLE_QUESTIONS.map((sample) => (
                <button
                  key={sample.tag}
                  type="button"
                  className="sample-card"
                  onClick={() => handleSend(sample.text)}
                >
                  <div className="sample-card-tag">{sample.tag}</div>
                  <div className="sample-card-text">{sample.text}</div>
                </button>
              ))}
            </div>
          </div>
        ) : (
          messages.map((item, idx) => (
            <DebateMessageCard
              key={item.id}
              item={item}
              isStreaming={isRunning && idx === messages.length - 1}
              isBusy={isRunning}
              onStop={handleStop}
              onReload={handleReloadMessage}
            />
          ))
        )}
        <div ref={bottomRef} />
      </div>

      <div className="composer-wrap">
        <div className="composer">
          <textarea
            ref={textareaRef}
            rows={2}
            value={input}
            onChange={(e) => setInput(e.target.value)}
            onKeyDown={handleKeyDown}
            placeholder={
              missingKey
                ? 'Configure your API key in Settings to start a multi-agent debate...'
                : 'Ask a question for the 3-agent debate panel... (Enter to send, Shift+Enter for new line)'
            }
            disabled={isRunning}
          />
          {isRunning ? (
            <button type="button" className="btn btn-danger" onClick={handleStop}>
              <StopIcon />
              Stop
            </button>
          ) : (
            <button
              type="button"
              className="btn btn-primary"
              disabled={!input.trim()}
              onClick={() => handleSend()}
            >
              <SendIcon />
              Send
            </button>
          )}
        </div>
      </div>
    </div>
  )
}
