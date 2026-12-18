export async function streamDebate(payload, onEvent, signal) {
  const response = await fetch('/api/debate/stream', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
    },
    body: JSON.stringify(payload),
    signal,
  })

  if (!response.ok) {
    let errText = `Server error (${response.status})`
    try {
      const json = await response.json()
      if (json.error) errText = json.error
    } catch {
      // ignore parse failure
    }
    throw new Error(errText)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''

  while (true) {
    const { done, value } = await reader.read()
    if (done) break

    buffer += decoder.decode(value, { stream: true })
    const blocks = buffer.split(/\r?\n\r?\n/)
    buffer = blocks.pop() || ''

    for (const block of blocks) {
      if (!block.trim()) continue
      let eventName = 'message'
      const dataLines = []
      for (const line of block.split(/\r?\n/)) {
        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim()
        } else if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).trim())
        }
      }
      if (dataLines.length > 0) {
        const rawData = dataLines.join('\n')
        try {
          onEvent(eventName, JSON.parse(rawData))
        } catch {
          onEvent(eventName, { raw: rawData })
        }
      }
    }
  }
}

export async function testProviderConnection(payload) {
  const response = await fetch('/api/debate/test-connection', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  })
  const data = await response.json()
  return data
}

export async function fetchAvailableModels(payload) {
  const response = await fetch('/api/debate/models', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  })
  const data = await response.json()
  return data
}

export async function stopDebate(requestId) {
  if (!requestId) return { stopped: false }
  const response = await fetch('/api/debate/stop', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ requestId }),
  })
  return response.json()
}


