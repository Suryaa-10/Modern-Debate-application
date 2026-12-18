import { useEffect, useState } from 'react'
import ChatbotPage from './components/ChatbotPage'
import Navbar from './components/Navbar'
import SettingsPage from './components/SettingsPage'
import {
  loadChatHistory,
  loadSettings,
  saveChatHistory,
  saveSettings,
} from './utils/storage'

export default function App() {
  const [activePage, setActivePage] = useState('chat')
  const [settings, setSettings] = useState(() => loadSettings())
  const [messages, setMessages] = useState(() => loadChatHistory())

  useEffect(() => {
    saveSettings(settings)
  }, [settings])

  useEffect(() => {
    saveChatHistory(messages)
  }, [messages])

  return (
    <>
      <Navbar
        activePage={activePage}
        onNavigate={setActivePage}
        settings={settings}
      />
      <main className="page-shell">
        {activePage === 'chat' ? (
          <ChatbotPage
            settings={settings}
            messages={messages}
            setMessages={setMessages}
            onOpenSettings={() => setActivePage('settings')}
          />
        ) : (
          <SettingsPage
            settings={settings}
            onChangeSettings={setSettings}
            onBackToChat={() => setActivePage('chat')}
          />
        )}
      </main>
    </>
  )
}
