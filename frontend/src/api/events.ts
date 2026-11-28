import { api, type AnalysisEvent } from './client'

const TYPES: AnalysisEvent['type'][] = ['stage-started', 'stage-completed', 'progress', 'completed', 'failed']

export interface EventHandlers {
  /** `replayStart` is true for the first event of a (re)connection: the server replays history. */
  onEvent: (event: AnalysisEvent, replayStart: boolean) => void
  onConnectionLost?: () => void
}

/** Subscribes to the analysis SSE stream; returns an unsubscribe function. */
export function subscribeToAnalysis(id: string, { onEvent, onConnectionLost }: EventHandlers): () => void {
  const source = new EventSource(api.eventsUrl(id))
  let first = true
  source.onopen = () => {
    first = true // each (re)connection replays the full history
  }
  for (const type of TYPES) {
    source.addEventListener(type, (message) => {
      const event = JSON.parse((message as MessageEvent<string>).data) as AnalysisEvent
      onEvent(event, first)
      first = false
      if (type === 'completed' || type === 'failed') source.close()
    })
  }
  source.onerror = () => {
    if (source.readyState === EventSource.CLOSED) onConnectionLost?.()
  }
  return () => source.close()
}
