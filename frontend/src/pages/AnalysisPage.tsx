import { useEffect, useReducer, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api, type AnalysisEvent, type AnalysisSummary } from '../api/client'
import { subscribeToAnalysis } from '../api/events'
import ArchitectureView from '../analysis/ArchitectureView'
import DriftPanel from '../analysis/DriftPanel'
import ProgressSteps from '../analysis/ProgressSteps'
import { initialProgress, reduceProgress } from '../analysis/progress'

type Action = { event: AnalysisEvent; replayStart: boolean }

function reducer(state: ReturnType<typeof initialProgress>, { event, replayStart }: Action) {
  return reduceProgress(replayStart ? initialProgress() : state, event)
}

export default function AnalysisPage() {
  const { id = '' } = useParams()
  const [progress, dispatch] = useReducer(reducer, undefined, initialProgress)
  const [analysis, setAnalysis] = useState<AnalysisSummary | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    api.getAnalysis(id).then(setAnalysis, (e: Error) => setError(e.message))
    return subscribeToAnalysis(id, {
      onEvent: (event, replayStart) => dispatch({ event, replayStart }),
      onConnectionLost: () => setError('Lost connection to the server'),
    })
  }, [id])

  // fetch the full result once the stream reports completion
  useEffect(() => {
    if (progress.outcome === 'completed' && analysis?.status !== 'COMPLETED') {
      api.getAnalysis(id).then(setAnalysis, (e: Error) => setError(e.message))
    }
  }, [progress.outcome, analysis?.status, id])

  if (error && !analysis) return <p role="alert" className="text-red-700">{error}</p>
  if (!analysis) return <p className="text-muted-foreground">Loading…</p>

  const done = analysis.status === 'COMPLETED' && analysis.graph
  const sha = analysis.commitSha ?? analysis.graph?.commitSha

  return (
    <div className="space-y-6">
      <header className="flex flex-wrap items-baseline justify-between gap-2">
        <div>
          <h1 className="text-2xl font-semibold">
            <a href={`https://github.com/${analysis.repo}`} target="_blank" rel="noopener noreferrer" className="hover:underline">
              {analysis.repo}
            </a>
          </h1>
          {sha && (
            <p className="font-mono text-xs text-muted-foreground">
              commit{' '}
              <a
                href={`https://github.com/${analysis.repo}/tree/${sha}`}
                target="_blank"
                rel="noopener noreferrer"
                className="hover:underline"
              >
                {sha.slice(0, 12)}
              </a>
            </p>
          )}
        </div>
        <nav className="flex gap-4 text-sm">
          <Link to={`/repos/${analysis.repo}/history`} className="text-primary hover:underline">
            History &amp; diff
          </Link>
          <Link to="/" className="text-primary hover:underline">
            ← Analyze another repo
          </Link>
        </nav>
      </header>

      <ProgressSteps progress={progress} />

      {done && (
        <>
          {analysis.generation && (
            <p className="text-sm text-muted-foreground" data-testid="generation">
              Modelled by <strong>{analysis.generation.provider}</strong> ({analysis.generation.model}) in{' '}
              {analysis.generation.attempts} attempt{analysis.generation.attempts > 1 ? 's' : ''} · ~
              {analysis.generation.inputTokens.toLocaleString()} input / {analysis.generation.outputTokens.toLocaleString()}{' '}
              output tokens · {analysis.graph!.nodes.length} elements, {analysis.graph!.edges.length} relationships
              {analysis.fromCache && (
                <span className="ml-2 rounded-full bg-emerald-100 px-2 py-0.5 text-xs text-emerald-800" title="This commit was modelled before; no new LLM call was made">
                  cached · no LLM call
                </span>
              )}
            </p>
          )}
          <DriftPanel violations={analysis.graph!.violations} repo={analysis.repo} sha={analysis.graph!.commitSha} />
          <ArchitectureView analysis={analysis} />
          {analysis.graph!.unknowns.length > 0 && (
            <section className="rounded-lg border border-amber-200 bg-amber-50 p-4">
              <h2 className="mb-2 text-sm font-semibold text-amber-900">Open questions the model could not answer from the code</h2>
              <ul className="list-disc space-y-1 pl-5 text-sm text-amber-900">
                {analysis.graph!.unknowns.map((u) => (
                  <li key={u}>{u}</li>
                ))}
              </ul>
            </section>
          )}
          {analysis.analysisWarnings.length > 0 && (
            <details className="text-sm text-muted-foreground">
              <summary>{analysis.analysisWarnings.length} static-analysis warning(s)</summary>
              <ul className="mt-2 list-disc pl-5">
                {analysis.analysisWarnings.map((w) => (
                  <li key={w}>{w}</li>
                ))}
              </ul>
            </details>
          )}
        </>
      )}
    </div>
  )
}
