import { useState } from 'react'
import { api, type ViewInfo } from '../api/client'

const DOWNLOADS = [
  { format: 'md', label: 'Report (.md)' },
  { format: 'structurizr', label: 'Structurizr' },
  { format: 'plantuml', label: 'PlantUML' },
] as const

export default function ExportBar({ analysisId, view }: { analysisId: string; view: ViewInfo }) {
  const [copied, setCopied] = useState<'idle' | 'ok' | 'error'>('idle')

  async function copy() {
    try {
      await navigator.clipboard.writeText(view.mermaid ?? '')
      setCopied('ok')
    } catch {
      setCopied('error')
    }
    setTimeout(() => setCopied('idle'), 2000)
  }

  const btn = 'rounded-md border border-input bg-card px-3 py-1.5 text-sm text-surface-foreground hover:bg-muted'
  return (
    <div className="flex flex-wrap items-center gap-2" aria-label="Export">
      <button type="button" onClick={copy} className={btn}>
        {copied === 'ok' ? 'Copied ✓' : copied === 'error' ? 'Copy failed' : 'Copy Mermaid'}
      </button>
      <a className={btn} href={api.exportUrl(analysisId, 'mermaid', view.key)} download>
        Mermaid (.mmd)
      </a>
      {DOWNLOADS.map((d) => (
        <a key={d.format} className={btn} href={api.exportUrl(analysisId, d.format)} download>
          {d.label}
        </a>
      ))}
    </div>
  )
}
