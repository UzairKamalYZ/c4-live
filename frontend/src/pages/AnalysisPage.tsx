import { useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import { api, type AnalysisSummary } from '../api/client'

/** Placeholder until Phase 5 adds SSE progress and diagram views. */
export default function AnalysisPage() {
  const { id = '' } = useParams()
  const [analysis, setAnalysis] = useState<AnalysisSummary | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    api.getAnalysis(id).then(setAnalysis, (e: Error) => setError(e.message))
  }, [id])

  if (error) return <p role="alert" className="text-red-700">{error}</p>
  if (!analysis) return <p className="text-slate-500">Loading…</p>

  return (
    <section>
      <h1 className="text-2xl font-semibold">{analysis.repo}</h1>
      <dl className="mt-4 grid grid-cols-[max-content_1fr] gap-x-6 gap-y-1 text-sm">
        <dt className="text-slate-500">Status</dt>
        <dd>{analysis.status}</dd>
        <dt className="text-slate-500">Stage</dt>
        <dd>{analysis.stage ?? '—'}</dd>
        <dt className="text-slate-500">Analysis ID</dt>
        <dd className="font-mono">{analysis.id}</dd>
      </dl>
    </section>
  )
}
