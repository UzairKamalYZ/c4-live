import mermaid from 'mermaid'
import { useEffect, useId, useRef, useState } from 'react'
import { sanitizeSvg } from './sanitize'

let initialized = false

function init() {
  if (initialized) return
  mermaid.initialize({
    startOnLoad: false,
    securityLevel: 'strict',
    theme: 'default',
    fontFamily: 'Manrope, system-ui, sans-serif',
  })
  initialized = true
}

interface Props {
  source: string
  title: string
  /** element name → github.com URL. Mermaid's C4 renderer ignores $link, so links are wired here. */
  links?: Record<string, string>
}

const ALLOWED_LINK = /^https:\/\/github\.com\//

/**
 * Makes every element whose label matches a known name open its source on GitHub
 * (click or Enter/Space). Only github.com URLs are wired.
 */
export function wireLinks(root: HTMLElement, links: Record<string, string>): number {
  let wired = 0
  root.querySelectorAll('text').forEach((text) => {
    const name = text.textContent?.trim() ?? ''
    const url = links[name]
    const group = text.parentElement
    if (!url || !ALLOWED_LINK.test(url) || !group || group.dataset.linked) return
    group.dataset.linked = 'true'
    group.setAttribute('role', 'link')
    group.setAttribute('tabindex', '0')
    group.setAttribute('aria-label', `Open ${name} source on GitHub`)
    group.style.cursor = 'pointer'
    const open = () => window.open(url, '_blank', 'noopener,noreferrer')
    group.addEventListener('click', open)
    group.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault()
        open()
      }
    })
    wired++
  })
  return wired
}

/** Renders Mermaid source to SVG (sanitised); elements open their GitHub source on click. */
export default function MermaidDiagram({ source, title, links }: Props) {
  const reactId = useId()
  const svgHost = useRef<HTMLDivElement>(null)
  const [svg, setSvg] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [zoom, setZoom] = useState(100)

  useEffect(() => {
    let cancelled = false
    init()
    setSvg(null)
    setError(null)
    const id = `mmd-${reactId.replace(/[^a-zA-Z0-9]/g, '')}-${Math.random().toString(36).slice(2, 8)}`
    mermaid
      .render(id, source)
      .then(({ svg: raw }) => {
        if (!cancelled) setSvg(sanitizeSvg(raw))
      })
      .catch((e: unknown) => {
        if (!cancelled) setError(e instanceof Error ? e.message : String(e))
      })
    return () => {
      cancelled = true
    }
  }, [source, reactId])

  useEffect(() => {
    if (svg && links && svgHost.current) wireLinks(svgHost.current, links)
  }, [svg, links])

  if (error) {
    return (
      <p role="alert" className="rounded-md bg-red-50 p-3 text-sm text-red-700">
        Could not render diagram: {error}
      </p>
    )
  }
  return (
    <figure className="rounded-lg border border-border bg-card">
      <figcaption className="flex items-center justify-between border-b border-border px-3 py-2 text-sm text-muted-foreground">
        <span>{title}</span>
        <span className="flex items-center gap-1" aria-label="Zoom">
          <button type="button" className="rounded px-2 hover:bg-muted" onClick={() => setZoom((z) => Math.max(40, z - 20))} aria-label="Zoom out">
            −
          </button>
          <span className="w-12 text-center tabular-nums">{zoom}%</span>
          <button type="button" className="rounded px-2 hover:bg-muted" onClick={() => setZoom((z) => Math.min(250, z + 20))} aria-label="Zoom in">
            +
          </button>
        </span>
      </figcaption>
      {svg === null ? (
        <p className="p-6 text-sm text-muted-foreground">Rendering diagram…</p>
      ) : (
        <div className="diagram overflow-auto p-3" style={{ maxHeight: '75vh' }}>
          <div
            ref={svgHost}
            data-testid="diagram-svg"
            style={{ width: `${zoom}%` }}
            // sanitised by DOMPurify (sanitizeSvg) — only github.com links survive
            dangerouslySetInnerHTML={{ __html: svg }}
          />
        </div>
      )}
    </figure>
  )
}
