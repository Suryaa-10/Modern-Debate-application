export const PROVIDERS = [
  {
    id: 'groq',
    name: 'Groq',
    defaultBaseUrl: 'https://api.groq.com/openai/v1',
    requiresApiKey: true,
    suggestedModels: [
      'llama-3.1-8b-instant',
      'llama-3.3-70b-versatile',
      'mixtral-8x7b-32768',
      'gemma2-9b-it',
      'qwen/qwen3-32b',
    ],
  },
  {
    id: 'openrouter',
    name: 'OpenRouter',
    defaultBaseUrl: 'https://openrouter.ai/api/v1',
    requiresApiKey: true,
    suggestedModels: [
      'qwen/qwen-2.5-72b-instruct',
      'meta-llama/llama-3.3-70b-instruct',
      'anthropic/claude-3.5-sonnet',
      'openai/gpt-4o-mini',
      'google/gemini-2.0-flash-001',
      'deepseek/deepseek-chat',
    ],
  },
  {
    id: 'openai',
    name: 'OpenAI',
    defaultBaseUrl: 'https://api.openai.com/v1',
    requiresApiKey: true,
    suggestedModels: ['gpt-4o-mini', 'gpt-4o', 'gpt-4.1-mini', 'o3-mini'],
  },
  {
    id: 'gemini',
    name: 'Google Gemini',
    defaultBaseUrl: 'https://generativelanguage.googleapis.com/v1beta/openai',
    requiresApiKey: true,
    suggestedModels: ['gemini-2.5-flash', 'gemini-2.5-pro', 'gemini-2.0-flash'],
  },
  {
    id: 'custom',
    name: 'Custom (Ollama / Local / Proxy)',
    defaultBaseUrl: 'http://localhost:11434/v1',
    requiresApiKey: false,
    suggestedModels: ['llama3.1', 'qwen2.5', 'mistral'],
  },
]

export const DEFAULT_SETTINGS = {
  provider: 'groq',
  apiKey: '',
  customBaseUrl: '',
  agent1Model: 'llama-3.1-8b-instant',
  agent2Model: 'llama-3.3-70b-versatile',
  agent3Model: 'llama-3.1-8b-instant',
  judgeModel: 'llama-3.3-70b-versatile',
  agentApiKeys: {},
  agentBaseUrls: {},
  maxRounds: 3,
  earlyExitEnabled: true,
  earlyExitConfidenceThreshold: 0.6,
  maxTokens: 600,
}

export const AGENT_SLOTS = [
  {
    key: 'agent1Model',
    id: 'agent_1',
    title: 'Agent 1 · Analytical',
    description: 'First-principles, fact-focused reasoning',
    accent: 'var(--agent1)',
  },
  {
    key: 'agent2Model',
    id: 'agent_2',
    title: 'Agent 2 · Adversarial',
    description: 'Skeptical reviewer probing edge cases and flaws',
    accent: 'var(--agent2)',
  },
  {
    key: 'agent3Model',
    id: 'agent_3',
    title: 'Agent 3 · Methodical',
    description: 'Formal verification, math and logic checking',
    accent: 'var(--agent3)',
  },
  {
    key: 'judgeModel',
    id: 'agent_judge',
    title: 'Consensus Judge',
    description: 'Impartial synthesizer evaluating the full transcript',
    accent: 'var(--judge)',
  },
]

export const SAMPLE_QUESTIONS = [
  {
    tag: 'Math & Logic',
    text: 'A bat and a ball cost $1.10 in total. The bat costs $1.00 more than the ball. How much does the ball cost, and why do people often get it wrong?',
  },
  {
    tag: 'Architecture Trade-off',
    text: 'For a startup building a real-time collaborative app with 50k users, should we start with a modular monolith or microservices?',
  },
  {
    tag: 'Factual & Reasoning',
    text: 'If you have 3 boxes labeled Apples, Oranges, and Mixed, and ALL labels are wrong, how many fruits must you pick from one box to label all boxes accurately?',
  },
]
