import { formatDuration, STAGE_LABELS, type ProgressState, type StepStatus } from './progress'

const ICON: Record<StepStatus, string> = { pending: '○', running: '◌', done: '✓', failed: '✕' }
const COLOR: Record<StepStatus, string> = {
  pending: 'text-muted-foreground/70 border-border',
  running: 'text-primary border-primary/40 bg-brand-soft',
  done: 'text-emerald-700 border-emerald-200 bg-emerald-50',
  failed: 'text-red-700 border-red-300 bg-red-50',
}

export default function ProgressSteps({ progress }: { progress: ProgressState }) {
  const latest = progress.log.at(-1)
  return (
    <section aria-label="Analysis progress" className="space-y-3">
      <ol className="grid grid-cols-1 gap-2 sm:grid-cols-5">
        {progress.steps.map((step) => (
          <li
            key={step.stage}
            data-testid={`step-${step.stage}`}
            data-status={step.status}
            className={`rounded-lg border px-3 py-2 text-sm ${COLOR[step.status]}`}
          >
            <div className="flex items-center justify-between font-medium">
              <span>
                <span aria-hidden className={step.status === 'running' ? 'inline-block animate-spin' : ''}>
                  {ICON[step.status]}
                </span>{' '}
                {STAGE_LABELS[step.stage]}
              </span>
              <span className="text-xs tabular-nums opacity-75">{formatDuration(step.durationMs)}</span>
            </div>
            {step.summary && <p className="mt-1 text-xs text-muted-foreground">{step.summary}</p>}
          </li>
        ))}
      </ol>
      {progress.outcome === 'running' && latest && (
        <p className="text-sm text-muted-foreground" aria-live="polite">
          {latest.message}
        </p>
      )}
      {progress.outcome === 'failed' && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">
          Analysis failed: {progress.failure}
        </p>
      )}
    </section>
  )
}
