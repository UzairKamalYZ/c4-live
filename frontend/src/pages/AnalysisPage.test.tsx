import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AnalysisEvent, AnalysisSummary } from '../api/client'
import AnalysisPage from './AnalysisPage'

// jsdom cannot lay out SVG, so Mermaid itself is faked: it echoes the diagram type and a link.
vi.mock('mermaid', () => ({
  default: {
    initialize: vi.fn(),
    render: vi.fn(async (_id: string, source: string) => ({
      svg: `<svg><a href="https://github.com/acme/shop/blob/x/pom.xml"><text>${source.split('\n')[0]}</text></a><a href="https://evil.test"><text>bad</text></a><g><rect/><text>svc</text></g></svg>`,
    })),
  },
}))

class FakeEventSource {
  static instances: FakeEventSource[] = []
  static readonly CLOSED = 2
  readyState = 1
  onopen: (() => void) | null = null
  onerror: (() => void) | null = null
  private listeners = new Map<string, ((m: MessageEvent) => void)[]>()
  constructor(public url: string) {
    FakeEventSource.instances.push(this)
  }
  addEventListener(type: string, fn: (m: MessageEvent) => void) {
    this.listeners.set(type, [...(this.listeners.get(type) ?? []), fn])
  }
  close() {
    this.readyState = 2
  }
  emit(event: AnalysisEvent) {
    this.listeners.get(event.type)?.forEach((fn) => fn(new MessageEvent(event.type, { data: JSON.stringify(event) })))
  }
}

const SHA = '0123456789abcdef0123456789abcdef01234567'
const node = (id: string, level: 'L1' | 'L2' | 'L3', type: string, parent: string | null) => ({
  id,
  name: id,
  level,
  type,
  parent,
  tech: 'tech',
  description: `${id} desc`,
  paths: ['pom.xml'],
})

const running: AnalysisSummary = {
  id: 'a1',
  repo: 'acme/shop',
  status: 'RUNNING',
  stage: 'INGEST',
  commitSha: null,
  failureReason: null,
  createdAt: '2026-11-28T10:00:00Z',
  finishedAt: null,
  fromCache: false,
  graph: null,
  generation: null,
  views: [],
  analysisWarnings: [],
}

const completed: AnalysisSummary = {
  ...running,
  status: 'COMPLETED',
  stage: 'COMPILE',
  commitSha: SHA,
  graph: {
    repo: 'acme/shop',
    commitSha: SHA,
    generatedAt: '2026-11-28T10:01:00Z',
    nodes: [
      node('user', 'L1', 'person', null),
      node('shop', 'L1', 'system', null),
      node('svc', 'L2', 'container', 'shop'),
      node('db', 'L2', 'database', 'shop'),
      node('api', 'L3', 'component', 'svc'),
    ] as never,
    edges: [],
    violations: [],
    unknowns: ['Auth is not visible.'],
  },
  generation: { provider: 'claude-cli', model: 'claude-opus-5-5', attempts: 1, estimatedInputTokens: 7000, inputTokens: 12000, outputTokens: 4000, excerpts: 15 },
  views: [
    { key: 'context', kind: 'CONTEXT', title: 'System Context: acme/shop', mermaid: 'C4Context\n  title ctx' },
    { key: 'containers:shop', kind: 'CONTAINER', title: 'Containers: shop', mermaid: 'C4Container\n  title c' },
    { key: 'components:svc', kind: 'COMPONENT', title: 'Components: svc', mermaid: 'C4Component\n  title svc' },
  ],
}

const ev = (type: AnalysisEvent['type'], stage: AnalysisEvent['stage'], message = '', durationMs: number | null = null): AnalysisEvent => ({
  type,
  stage,
  message,
  at: '2026-11-28T10:00:00Z',
  durationMs,
})

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/analyses/a1']}>
      <Routes>
        <Route path="/analyses/:id" element={<AnalysisPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('AnalysisPage', () => {
  let fetchMock: ReturnType<typeof vi.fn>

  beforeEach(() => {
    FakeEventSource.instances = []
    vi.stubGlobal('EventSource', FakeEventSource)
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('streams progress, then shows the diagrams with level tabs, zoom-in and exports', async () => {
    fetchMock
      .mockResolvedValueOnce(new Response(JSON.stringify(running)))
      .mockResolvedValueOnce(new Response(JSON.stringify(completed)))
    renderPage()
    expect(await screen.findByText('acme/shop')).toBeInTheDocument()
    const source = FakeEventSource.instances[0]!
    expect(source.url).toBe('/api/analyses/a1/events')

    act(() => {
      source.emit(ev('stage-started', 'INGEST'))
      source.emit(ev('stage-completed', 'INGEST', '28 files at 0123456789ab', 1200))
      source.emit(ev('stage-started', 'LLM'))
      source.emit(ev('progress', 'LLM', 'Attempt 1/3: asking claude-cli'))
    })
    expect(screen.getByTestId('step-INGEST')).toHaveAttribute('data-status', 'done')
    expect(screen.getByTestId('step-INGEST')).toHaveTextContent('1.2 s')
    expect(screen.getByTestId('step-LLM')).toHaveAttribute('data-status', 'running')
    expect(screen.getByText('Attempt 1/3: asking claude-cli')).toBeInTheDocument()

    act(() => source.emit(ev('completed', 'COMPILE', 'Analysis completed')))
    expect(source.readyState).toBe(2) // stream closed after terminal event

    // L2 is the default view
    expect(await screen.findByText(/C4Container/)).toBeInTheDocument()
    expect(screen.getByTestId('generation')).toHaveTextContent('claude-cli')
    expect(screen.getByText('Auth is not visible.')).toBeInTheDocument()

    // sanitised SVG: github link kept (new tab), other host dropped
    const svg = screen.getByTestId('diagram-svg')
    expect(svg.querySelector('a[href^="https://github.com/"]')).toHaveAttribute('target', '_blank')
    expect(svg.innerHTML).not.toContain('evil.test')

    // Mermaid C4 ignores $link: element shapes are wired to GitHub by the UI
    const open = vi.spyOn(window, 'open').mockReturnValue(null)
    const element = screen.getByRole('link', { name: 'Open svc source on GitHub' })
    await userEvent.click(element)
    expect(open).toHaveBeenCalledWith(`https://github.com/acme/shop/blob/${SHA}/pom.xml`, '_blank', 'noopener,noreferrer')
    element.focus()
    await userEvent.keyboard('{Enter}')
    expect(open).toHaveBeenCalledTimes(2)

    // zoom from container to its components
    await userEvent.click(screen.getByRole('button', { name: 'Zoom in →' }))
    expect(await screen.findByText(/C4Component/)).toBeInTheDocument()
    expect(screen.getByRole('tab', { name: /L3/ })).toHaveAttribute('aria-selected', 'true')

    // L1 tab
    await userEvent.click(screen.getByRole('tab', { name: /L1/ }))
    expect(await screen.findByText(/C4Context/)).toBeInTheDocument()

    const exports = screen.getByLabelText('Export')
    expect(within(exports).getByText('Report (.md)')).toHaveAttribute('href', '/api/analyses/a1/export?format=md')
    expect(within(exports).getByText('Mermaid (.mmd)')).toHaveAttribute(
      'href',
      '/api/analyses/a1/export?format=mermaid&view=context',
    )
  })

  it('copies the current Mermaid view', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    fetchMock.mockResolvedValue(new Response(JSON.stringify(completed)))
    renderPage()
    await screen.findByText(/C4Container/)

    await userEvent.click(screen.getByRole('button', { name: 'Copy Mermaid' }))

    expect(writeText).toHaveBeenCalledWith('C4Container\n  title c')
    expect(await screen.findByRole('button', { name: 'Copied ✓' })).toBeInTheDocument()
  })

  it('shows the failure reason', async () => {
    fetchMock.mockResolvedValue(new Response(JSON.stringify(running)))
    renderPage()
    await screen.findByText('acme/shop')

    act(() => FakeEventSource.instances[0]!.emit(ev('failed', 'INGEST', 'Repository not found')))

    expect(screen.getByRole('alert')).toHaveTextContent('Analysis failed: Repository not found')
    expect(screen.getByTestId('step-INGEST')).toHaveAttribute('data-status', 'failed')
  })

  it('reports an unknown analysis', async () => {
    fetchMock.mockResolvedValue(new Response('{}', { status: 404, statusText: 'Not Found' }))
    renderPage()

    expect(await screen.findByRole('alert')).toHaveTextContent('Not Found')
  })
})
