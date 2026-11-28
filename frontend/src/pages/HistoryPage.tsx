import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { api, ApiError, type ChangeType, type DiffResult, type SnapshotSummary, type ViewInfo } from '../api/client'
import MermaidDiagram from '../diagram/MermaidDiagram'

const KIND_LABEL: Record<ViewInfo['kind'], string> = { CONTEXT: 'L1', CONTAINER: 'L2', COMPONENT: 'L3' }
const BADGE: Record<ChangeType, string> = {
  ADDED: 'bg-green-100 text-green-800',
  REMOVED: 'bg-red-100 text-red-800',
  CHANGED: 'bg-amber-100 text-amber-800',
}
const SYMBOL: Record<ChangeType, string> = { ADDED: '+', REMOVED: '−', CHANGED: '~' }

const short = (sha: string) => sha.slice(0, 7)
const when = (iso: string) => new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })

export default function HistoryPage() {
  const { owner = '', repo = '' } = useParams()
  const [params, setParams] = useSearchParams()
  const navigate = useNavigate()
  const [history, setHistory] = useState<SnapshotSummary[] | null>(null)
  const [diff, setDiff] = useState<DiffResult | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [viewKey, setViewKey] = useState<string | undefined>()

  useEffect(() => {
    api.history(owner, repo).then(setHistory, (e: Error) => setError(e.message))
  }, [owner, repo])

  const to = params.get('to') ?? history?.[0]?.commitSha
  const from = params.get('from') ?? history?.[1]?.commitSha

  useEffect(() => {
    setDiff(null)
    if (!from || !to || from === to) return
    api.diff(owner, repo, from, to).then(
      (d) => {
        setDiff(d)
        setViewKey((k) => (d.views.some((v) => v.key === k) ? k : d.views.find((v) => v.kind === 'CONTAINER')?.key ?? d.views[0]?.key))
      },
      (e: Error) => setError(e instanceof ApiError && e.status === 404 ? 'One of the selected commits has no stored model.' : e.message),
    )
  }, [owner, repo, from, to])

  function select(which: 'from' | 'to', sha: string) {
    const next = new URLSearchParams(params)
    next.set(which, sha)
    if (!next.get(which === 'from' ? 'to' : 'from')) {
      const other = which === 'from' ? to : from
      if (other) next.set(which === 'from' ? 'to' : 'from', other)
    }
    setParams(next)
  }

  async function reanalyze() {
    try {
      const { analysisId } = await api.startAnalysis(`https://github.com/${owner}/${repo}`)
      navigate(`/analyses/${analysisId}`)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    }
  }

  if (error && !history) return <p role="alert" className="text-red-700">{error}</p>
  if (!history) return <p className="text-muted-foreground">Loading…</p>

  const view = diff?.views.find((v) => v.key === viewKey)
  const s = diff?.diff.summary

  return (
    <div className="space-y-6">
      <header className="flex flex-wrap items-baseline justify-between gap-2">
        <div>
          <h1 className="text-2xl font-semibold">{owner}/{repo} · history</h1>
          <p className="text-sm text-muted-foreground">
            {history.length} analysed commit{history.length === 1 ? '' : 's'} · models are cached per commit
          </p>
        </div>
        <button onClick={reanalyze} className="rounded-md bg-primary px-4 py-2 text-sm font-medium text-primary-foreground hover:bg-primary-hover">
          Analyze latest commit
        </button>
      </header>
      {error && <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">{error}</p>}

      {history.length === 0 ? (
        <p className="text-muted-foreground">This repository has not been analysed yet.</p>
      ) : (
        <div className="grid gap-6 lg:grid-cols-[22rem_1fr]">
          <ol aria-label="Commits" className="space-y-2">
            {history.map((h) => (
              <li key={h.commitSha} data-testid={`commit-${short(h.commitSha)}`}
                className={`rounded-lg border bg-card p-3 text-sm ${h.commitSha === to ? 'border-primary' : h.commitSha === from ? 'border-muted-foreground' : 'border-border'}`}>
                <div className="flex items-center justify-between">
                  <a href={`https://github.com/${owner}/${repo}/tree/${h.commitSha}`} target="_blank" rel="noopener noreferrer"
                    className="font-mono text-accent-foreground hover:underline">{short(h.commitSha)}</a>
                  <span className="text-xs text-muted-foreground">{when(h.createdAt)}</span>
                </div>
                <p className="mt-1 text-muted-foreground">
                  {h.elements} elements · {h.relationships} relationships
                  {h.violations > 0 && <> · <span className="text-red-700">{h.violations} violations</span></>}
                </p>
                <div className="mt-2 flex items-center gap-3 text-xs">
                  <label className="flex items-center gap-1">
                    <input type="radio" name="from" checked={h.commitSha === from} onChange={() => select('from', h.commitSha)} />
                    from
                  </label>
                  <label className="flex items-center gap-1">
                    <input type="radio" name="to" checked={h.commitSha === to} onChange={() => select('to', h.commitSha)} />
                    to
                  </label>
                  {h.analysisId && (
                    <Link to={`/analyses/${h.analysisId}`} className="ml-auto text-primary hover:underline">Open model →</Link>
                  )}
                </div>
              </li>
            ))}
          </ol>

          <section className="min-w-0 space-y-4" aria-label="Diff">
            {history.length < 2 && (
              <p className="rounded-lg border border-border bg-card p-4 text-sm text-muted-foreground">
                Only one commit has been analysed. Analyse again after new commits land to see how the architecture changes.
              </p>
            )}
            {from && to && from === to && history.length > 1 && <p className="text-sm text-muted-foreground">Pick two different commits.</p>}
            {diff && s && (
              <>
                <div className="flex flex-wrap items-center gap-2 text-sm" data-testid="diff-summary">
                  <span className="text-muted-foreground">
                    <span className="font-mono">{short(diff.diff.fromSha)}</span> → <span className="font-mono">{short(diff.diff.toSha)}</span>:
                  </span>
                  <span className={`rounded-full px-2 py-0.5 ${BADGE.ADDED}`}>+{s.addedNodes} elements</span>
                  <span className={`rounded-full px-2 py-0.5 ${BADGE.REMOVED}`}>−{s.removedNodes} elements</span>
                  <span className={`rounded-full px-2 py-0.5 ${BADGE.CHANGED}`}>~{s.changedNodes} changed</span>
                  <span className="rounded-full bg-surface px-2 py-0.5 text-surface-foreground">
                    relationships +{s.addedEdges} / −{s.removedEdges}
                  </span>
                  {(s.newViolations > 0 || s.resolvedViolations > 0) && (
                    <span className="rounded-full bg-surface px-2 py-0.5 text-surface-foreground">
                      violations +{s.newViolations} / resolved {s.resolvedViolations}
                    </span>
                  )}
                </div>

                <div role="tablist" aria-label="Diff view" className="flex flex-wrap gap-2">
                  {diff.views.map((v) => (
                    <button key={v.key} role="tab" aria-selected={v.key === viewKey} onClick={() => setViewKey(v.key)}
                      className={`rounded-md border px-3 py-1 text-sm ${v.key === viewKey ? 'border-primary bg-primary text-primary-foreground' : 'border-input bg-card text-surface-foreground hover:bg-muted'}`}>
                      {KIND_LABEL[v.kind]} · {v.title.replace(/^(System Context|Containers|Components): /, '')}
                    </button>
                  ))}
                </div>
                <p className="flex gap-4 text-xs text-muted-foreground" aria-label="Legend">
                  <span><span className="mr-1 inline-block h-3 w-3 rounded-sm bg-green-600 align-middle" />added</span>
                  <span><span className="mr-1 inline-block h-3 w-3 rounded-sm bg-red-600 align-middle" />removed</span>
                  <span><span className="mr-1 inline-block h-3 w-3 rounded-sm bg-amber-600 align-middle" />changed</span>
                </p>
                {view?.mermaid && <MermaidDiagram source={view.mermaid} title={view.title} />}

                {s && Object.values(s).every((n) => n === 0) && (
                  <p className="text-sm text-muted-foreground">No architectural changes between these commits.</p>
                )}
                {diff.diff.nodes.length > 0 && (
                  <section>
                    <h2 className="mb-2 text-sm font-semibold text-surface-foreground">Elements</h2>
                    <ul className="space-y-1 text-sm">
                      {diff.diff.nodes.map((n) => (
                        <li key={`${n.type}-${n.id}`} className="flex flex-wrap items-baseline gap-2">
                          <span className={`w-5 rounded text-center font-mono ${BADGE[n.type]}`}>{SYMBOL[n.type]}</span>
                          <span className="font-medium">{n.name}</span>
                          <span className="text-muted-foreground">{n.nodeType} · {n.level}</span>
                          {n.type === 'CHANGED' && (
                            <span className="text-muted-foreground">
                              {n.changedFields.map((f) => `${f}: ${String(n.before?.[f as keyof typeof n.before] ?? '–')} → ${String(n.after?.[f as keyof typeof n.after] ?? '–')}`).join('; ')}
                            </span>
                          )}
                          {n.previousId && <span className="text-xs text-muted-foreground">(id was {n.previousId})</span>}
                        </li>
                      ))}
                    </ul>
                  </section>
                )}
                {diff.diff.edges.length > 0 && (
                  <section>
                    <h2 className="mb-2 text-sm font-semibold text-surface-foreground">Relationships</h2>
                    <ul className="space-y-1 text-sm">
                      {diff.diff.edges.map((e) => (
                        <li key={`${e.type}-${e.from}-${e.to}-${e.kind}`} className="flex flex-wrap items-baseline gap-2">
                          <span className={`w-5 rounded text-center font-mono ${BADGE[e.type]}`}>{SYMBOL[e.type]}</span>
                          <span className="font-mono text-xs">{e.from} → {e.to}</span>
                          <span className="text-muted-foreground">{e.kind}</span>
                          <span className="text-muted-foreground">{e.label}</span>
                        </li>
                      ))}
                    </ul>
                  </section>
                )}
              </>
            )}
          </section>
        </div>
      )}
    </div>
  )
}
