import { useMemo, useState } from 'react'
import { githubFileUrl, type AnalysisSummary, type C4Graph, type C4Node, type ViewInfo } from '../api/client'
import MermaidDiagram from '../diagram/MermaidDiagram'
import ExportBar from './ExportBar'

type Level = 'L1' | 'L2' | 'L3'
const LEVELS: { level: Level; label: string; kind: ViewInfo['kind'] }[] = [
  { level: 'L1', label: 'L1 · Context', kind: 'CONTEXT' },
  { level: 'L2', label: 'L2 · Containers', kind: 'CONTAINER' },
  { level: 'L3', label: 'L3 · Components', kind: 'COMPONENT' },
]

/** Keeps the file name visible: "…/acme/order/api/OrderController.java". */
export function shortPath(path: string, max = 48): string {
  if (path.length <= max) return path
  const parts = path.split('/')
  let out = parts.pop()!
  while (parts.length && out.length + parts[parts.length - 1]!.length + 1 <= max - 2) out = `${parts.pop()}/${out}`
  return `…/${out}`
}

/** Elements drawn inside a view (same rule as the backend's C4Views). */
function elementsOf(graph: C4Graph, view: ViewInfo): C4Node[] {
  if (view.kind === 'CONTEXT') return graph.nodes.filter((n) => n.level === 'L1')
  const parent = view.key.slice(view.key.indexOf(':') + 1)
  return graph.nodes.filter((n) => n.parent === parent)
}

export default function ArchitectureView({ analysis }: { analysis: AnalysisSummary }) {
  const graph = analysis.graph!
  const views = analysis.views
  const [level, setLevel] = useState<Level>(views.some((v) => v.kind === 'CONTAINER') ? 'L2' : 'L1')
  const [selected, setSelected] = useState<Record<Level, string | undefined>>({ L1: undefined, L2: undefined, L3: undefined })

  const kind = LEVELS.find((l) => l.level === level)!.kind
  const candidates = views.filter((v) => v.kind === kind)
  const view = candidates.find((v) => v.key === selected[level]) ?? candidates[0]
  const elements = useMemo(() => (view ? elementsOf(graph, view) : []), [graph, view])
  // name → first evidence file; names used more than once are skipped (ambiguous on a diagram)
  const links = useMemo(() => {
    const counts = new Map<string, number>()
    graph.nodes.forEach((n) => counts.set(n.name, (counts.get(n.name) ?? 0) + 1))
    const out: Record<string, string> = {}
    for (const n of graph.nodes) {
      const url = n.paths[0] ? githubFileUrl(graph.repo, graph.commitSha, n.paths[0]) : null
      if (url && counts.get(n.name) === 1) out[n.name] = url
    }
    return out
  }, [graph])
  const zoomable = new Set(views.filter((v) => v.kind === 'COMPONENT').map((v) => v.key.slice('components:'.length)))

  function zoomInto(containerId: string) {
    setSelected((s) => ({ ...s, L3: `components:${containerId}` }))
    setLevel('L3')
  }

  const link = (path: string) => githubFileUrl(graph.repo, graph.commitSha, path)

  return (
    <section className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div role="tablist" aria-label="C4 level" className="inline-flex rounded-lg border border-border bg-card p-1">
          {LEVELS.map((l) => {
            const available = views.some((v) => v.kind === l.kind)
            return (
              <button
                key={l.level}
                role="tab"
                aria-selected={level === l.level}
                disabled={!available}
                onClick={() => setLevel(l.level)}
                className={`rounded-md px-3 py-1.5 text-sm font-medium disabled:opacity-40 ${
                  level === l.level ? 'bg-primary text-primary-foreground' : 'text-surface-foreground hover:bg-muted'
                }`}
              >
                {l.label}
              </button>
            )
          })}
        </div>
        {view && <ExportBar analysisId={analysis.id} view={view} />}
      </div>

      {candidates.length > 1 && (
        <div className="flex flex-wrap gap-2" aria-label={level === 'L3' ? 'Container' : 'System'}>
          {candidates.map((v) => (
            <button
              key={v.key}
              onClick={() => setSelected((s) => ({ ...s, [level]: v.key }))}
              aria-pressed={v.key === view?.key}
              className={`rounded-full border px-3 py-1 text-sm ${
                v.key === view?.key ? 'border-primary bg-brand-soft text-accent-foreground' : 'border-input text-muted-foreground hover:bg-muted'
              }`}
            >
              {v.title.replace(/^(Containers|Components): /, '')}
            </button>
          ))}
        </div>
      )}

      {view?.mermaid ? (
        <MermaidDiagram source={view.mermaid} title={view.title} links={links} />
      ) : (
        <p className="text-sm text-muted-foreground">No diagram for this level.</p>
      )}

      <div className="overflow-x-auto rounded-lg border border-border bg-card">
        <table className="w-full text-left text-sm">
          <thead className="bg-surface text-xs uppercase text-muted-foreground">
            <tr>
              <th className="px-3 py-2">Element</th>
              <th className="px-3 py-2">Type</th>
              <th className="px-3 py-2">Technology</th>
              <th className="px-3 py-2">Description</th>
              <th className="px-3 py-2">Evidence</th>
              <th className="px-3 py-2" />
            </tr>
          </thead>
          <tbody>
            {elements.map((n) => (
              <tr key={n.id} className="border-t border-border align-top">
                <td className="px-3 py-2 font-medium">{n.name}</td>
                <td className="px-3 py-2 text-muted-foreground">{n.type}</td>
                <td className="px-3 py-2 text-muted-foreground">{n.tech}</td>
                <td className="px-3 py-2 text-muted-foreground">{n.description}</td>
                <td className="px-3 py-2">
                  <ul>
                    {n.paths.map((p) => {
                      const href = link(p)
                      return (
                        <li key={p} className="font-mono text-xs" title={p}>
                          {href ? (
                            <a href={href} target="_blank" rel="noopener noreferrer" className="text-primary hover:underline">
                              {shortPath(p)}
                            </a>
                          ) : (
                            shortPath(p)
                          )}
                        </li>
                      )
                    })}
                  </ul>
                </td>
                <td className="px-3 py-2 text-right">
                  {level === 'L2' && zoomable.has(n.id) && (
                    <button onClick={() => zoomInto(n.id)} className="whitespace-nowrap text-sm text-primary hover:underline">
                      Zoom in →
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  )
}
