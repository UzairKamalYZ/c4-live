import { STAGES, type AnalysisEvent, type Stage } from '../api/client'

export type StepStatus = 'pending' | 'running' | 'done' | 'failed'

export interface Step {
  stage: Stage
  status: StepStatus
  durationMs?: number
  summary?: string
}

export interface ProgressState {
  steps: Step[]
  log: { at: string; stage: Stage | null; message: string }[]
  outcome: 'running' | 'completed' | 'failed'
  failure?: string
}

export const STAGE_LABELS: Record<Stage, string> = {
  INGEST: 'Ingest from GitHub',
  ANALYZE: 'Static analysis',
  LLM: 'LLM modelling',
  VALIDATE: 'Validate',
  COMPILE: 'Compile diagrams',
}

export function initialProgress(): ProgressState {
  return { steps: STAGES.map((stage) => ({ stage, status: 'pending' })), log: [], outcome: 'running' }
}

function update(state: ProgressState, stage: Stage | null, patch: Partial<Step>): Step[] {
  return state.steps.map((s) => (s.stage === stage ? { ...s, ...patch } : s))
}

/** Pure reducer: folding the event history always yields the same state (safe for replays). */
export function reduceProgress(state: ProgressState, event: AnalysisEvent): ProgressState {
  const log = event.message ? [...state.log, { at: event.at, stage: event.stage, message: event.message }] : state.log
  switch (event.type) {
    case 'stage-started':
      return { ...state, log, steps: update(state, event.stage, { status: 'running' }) }
    case 'stage-completed':
      return {
        ...state,
        log,
        steps: update(state, event.stage, {
          status: 'done',
          durationMs: event.durationMs ?? undefined,
          summary: event.message || undefined,
        }),
      }
    case 'progress':
      return { ...state, log, steps: event.stage ? update(state, event.stage, { status: 'running' }) : state.steps }
    case 'completed':
      return { ...state, log, outcome: 'completed', steps: state.steps.map((s) => ({ ...s, status: 'done' })) }
    case 'failed':
      return {
        ...state,
        log,
        outcome: 'failed',
        failure: event.message,
        steps: update(state, event.stage, { status: 'failed' }),
      }
  }
}

export function formatDuration(ms?: number): string {
  if (ms === undefined) return ''
  return ms < 1000 ? `${ms} ms` : `${(ms / 1000).toFixed(1)} s`
}
