import { describe, expect, it } from 'vitest'
import type { AnalysisEvent } from '../api/client'
import { shortPath } from './ArchitectureView'
import { formatDuration, initialProgress, reduceProgress } from './progress'

const ev = (type: AnalysisEvent['type'], stage: AnalysisEvent['stage'], message = '', durationMs: number | null = null): AnalysisEvent => ({
  type,
  stage,
  message,
  at: '2026-11-28T10:00:00Z',
  durationMs,
})

describe('reduceProgress', () => {
  it('tracks stages, durations, summaries and completion', () => {
    const events = [
      ev('stage-started', 'INGEST'),
      ev('stage-completed', 'INGEST', '28 files', 120),
      ev('stage-started', 'LLM'),
      ev('progress', 'LLM', 'Attempt 1/3'),
      ev('completed', 'COMPILE', 'Analysis completed'),
    ]
    const state = events.reduce(reduceProgress, initialProgress())

    expect(state.outcome).toBe('completed')
    expect(state.steps.every((s) => s.status === 'done')).toBe(true)
    expect(state.steps[0]).toMatchObject({ durationMs: 120, summary: '28 files' })
    expect(state.log.map((l) => l.message)).toEqual(['28 files', 'Attempt 1/3', 'Analysis completed'])
  })

  it('marks the failing stage and keeps the reason', () => {
    const state = [ev('stage-started', 'INGEST'), ev('failed', 'INGEST', 'Repository not found')].reduce(
      reduceProgress,
      initialProgress(),
    )

    expect(state.outcome).toBe('failed')
    expect(state.failure).toBe('Repository not found')
    expect(state.steps[0]!.status).toBe('failed')
    expect(state.steps[1]!.status).toBe('pending')
  })

  it('is idempotent for replays of the same history', () => {
    const history = [ev('stage-started', 'INGEST'), ev('stage-completed', 'INGEST', 'ok', 5)]
    const once = history.reduce(reduceProgress, initialProgress())
    const replayed = history.reduce(reduceProgress, initialProgress())
    expect(replayed).toEqual(once)
  })

  it('formats durations', () => {
    expect(formatDuration(undefined)).toBe('')
    expect(formatDuration(450)).toBe('450 ms')
    expect(formatDuration(65_400)).toBe('65.4 s')
  })
})

describe('shortPath', () => {
  it('keeps short paths and the file name of long ones', () => {
    expect(shortPath('pom.xml')).toBe('pom.xml')
    const long = 'order-service/src/main/java/com/acme/order/api/OrderController.java'
    expect(shortPath(long)).toBe('…/java/com/acme/order/api/OrderController.java')
    expect(shortPath(long).length).toBeLessThanOrEqual(48)
  })
})
