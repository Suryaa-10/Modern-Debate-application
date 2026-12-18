import { DEFAULT_SETTINGS } from '../constants/providers'

const SETTINGS_KEY = 'multi_agent_debate_settings_v1'
const CHAT_KEY = 'multi_agent_debate_chat_v1'

export function loadSettings() {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY)
    if (!raw) return { ...DEFAULT_SETTINGS }
    const parsed = JSON.parse(raw)
    return {
      ...DEFAULT_SETTINGS,
      ...parsed,
      agentApiKeys: parsed.agentApiKeys || {},
      agentBaseUrls: parsed.agentBaseUrls || {},
    }
  } catch {
    return { ...DEFAULT_SETTINGS }
  }
}

export function saveSettings(settings) {
  try {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings))
  } catch {
    // Ignore storage quota errors
  }
}

export function loadChatHistory() {
  try {
    const raw = localStorage.getItem(CHAT_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}

export function saveChatHistory(messages) {
  try {
    localStorage.setItem(CHAT_KEY, JSON.stringify(messages))
  } catch {
    // Ignore storage quota errors
  }
}
