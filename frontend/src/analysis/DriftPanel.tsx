import { useState } from 'react'
import { githubFileUrl, type Violation } from '../api/client'
import { shortPath } from './ArchitectureView'

type Filter = 'all' | Violation['severity']
const ORDER: Violation['severity'][] = ['high', 'medium', 'low']
const BADGE: Record<Violation['severity'], string> = {
  high: 'bg-red-100 text-red-800 border-red-200',
  medium: 'bg-amber-100 text-amber-800 border-amber-200',
  low: 'bg-surface text-surface-foreground border-border',
}

/** Drift violations of the model, with a severity filter. */
export default function DriftPanel({ violations, repo, sha }: { violations: Violation[]; repo: string; sha: string }) {
  const [filter, setFilter] = useState<Filter>('all')
  const count = (s: Violation['severity']) => violations.filter((v) => v.severity === s).length
  const shown = violations.filter((v) => filter === 'all' || v.severity === filter)

  return (
    <section aria-label="Architecture drift" className="rounded-lg border border-border bg-card">
      <header className="flex flex-wrap items-center justify-between gap-2 border-b border-border px-4 py-3">
        <h2 className="font-semibold">
          Architecture drift{' '}
          <span className="text-sm font-normal text-muted-foreground">
            {violations.length === 0 ? 'no violations' : `${violations.length} violation${violations.length > 1 ? 's' : ''}`}
          </span>
        </h2>
        {violations.length > 0 && (
          <div role="group" aria-label="Severity filter" className="flex gap-1 text-sm">
            {(['all', ...ORDER] as Filter[]).map((f) => (
              <button
                key={f}
                aria-pressed={filter === f}
                onClick={() => setFilter(f)}
                className={`rounded-md border px-2.5 py-1 capitalize ${filter === f ? 'border-primary bg-primary text-primary-foreground' : 'border-input text-surface-foreground hover:bg-muted'}`}
              >
                {f} ({f === 'all' ? violations.length : count(f)})
              </button>
            ))}
          </div>
        )}
      </header>
      {violations.length === 0 ? (
        <p className="px-4 py-3 text-sm text-muted-foreground">
          No rule is violated. Rules can be tuned per repository with an <code>archlens.yml</code>.
        </p>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="bg-surface text-xs uppercase text-muted-foreground">
              <tr>
                <th className="px-3 py-2">Severity</th>
                <th className="px-3 py-2">Rule</th>
                <th className="px-3 py-2">From → To</th>
                <th className="px-3 py-2">Suggested fix</th>
                <th className="px-3 py-2">Evidence</th>
              </tr>
            </thead>
            <tbody>
              {shown.map((v, i) => (
                <tr key={`${v.ruleId}-${v.from}-${v.to}-${i}`} className="border-t border-border align-top" data-testid="violation">
                  <td className="px-3 py-2">
                    <span className={`rounded border px-1.5 py-0.5 text-xs font-medium uppercase ${BADGE[v.severity]}`}>{v.severity}</span>
                  </td>
                  <td className="px-3 py-2 font-mono text-xs">{v.ruleId}</td>
                  <td className="px-3 py-2 font-mono text-xs">
                    {v.from ?? '–'} <span className="text-muted-foreground/70">→</span> {v.to ?? '–'}
                  </td>
                  <td className="px-3 py-2 text-surface-foreground">{v.suggestedFix}</td>
                  <td className="px-3 py-2">
                    <ul>
                      {v.evidence.map((p) => {
                        const href = githubFileUrl(repo, sha, p)
                        return (
                          <li key={p} className="font-mono text-xs" title={p}>
                            {href ? (
                              <a href={href} target="_blank" rel="noopener noreferrer" className="text-primary hover:underline">
                                {shortPath(p, 40)}
                              </a>
                            ) : (
                              shortPath(p, 40)
                            )}
                          </li>
                        )
                      })}
                    </ul>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
