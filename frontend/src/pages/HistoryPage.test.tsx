import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { DiffResult, SnapshotSummary } from '../api/client'
import HistoryPage from './HistoryPage'

vi.mock('mermaid', () => ({
  default: {
    initialize: vi.fn(),
    render: vi.fn(async (_id: string, source: string) => ({ svg: `<svg><text>${source.split('\n')[1]?.trim()}</text></svg>` })),
  },
}))

const NEW = 'b'.repeat(40)
const OLD = 'a'.repeat(40)
const OLDER = 'c'.repeat(40)
const snap = (sha: string, createdAt: string, elements: number): SnapshotSummary => ({
  repo: 'acme/shop', commitSha: sha, branch: 'main', createdAt, analysisId: `id-${sha[0]}`, elements, relationships: 10,
  violations: 0, provider: 'claude-cli', model: 'm',
})
const history = [snap(NEW, '2026-11-28T10:00:00Z', 19), snap(OLD, '2026-11-20T10:00:00Z', 16), snap(OLDER, '2026-11-01T10:00:00Z', 12)]

const diff = (from: string, to: string): DiffResult => ({
  diff: {
    repo: 'acme/shop', fromSha: from, toSha: to,
    nodes: [
      { type: 'ADDED', id: 'cache', previousId: null, name: 'Cache', nodeType: 'database', level: 'L2', changedFields: [], before: null, after: null },
      {
        type: 'CHANGED', id: 'orders-db', previousId: null, name: 'Orders DB', nodeType: 'database', level: 'L2', changedFields: ['tech'],
        before: { tech: 'MySQL 8' } as never, after: { tech: 'PostgreSQL 16' } as never,
      },
    ],
    edges: [{ type: 'REMOVED', from: 'order-service', to: 'payments-api', kind: 'rest', label: 'Charges payments', evidence: [] }],
    violations: [],
    summary: { addedNodes: 1, removedNodes: 0, changedNodes: 1, addedEdges: 0, removedEdges: 1, newViolations: 0, resolvedViolations: 0 },
  },
  views: [
    { key: 'context', kind: 'CONTEXT', title: 'System Context: acme/shop', mermaid: 'C4Context\n  title context-diff' },
    { key: 'containers:acme-shop', kind: 'CONTAINER', title: 'Containers: Acme Shop', mermaid: 'C4Container\n  title containers-diff' },
  ],
})

function renderPage(url = '/repos/acme/shop/history') {
  return render(
    <MemoryRouter initialEntries={[url]}>
      <Routes>
        <Route path="/repos/:owner/:repo/history" element={<HistoryPage />} />
        <Route path="/analyses/:id" element={<p>analysis page</p>} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('HistoryPage', () => {
  const fetchMock = vi.fn()

  beforeEach(() => {
    fetchMock.mockImplementation(async (url: string) => {
      if (url.endsWith('/history')) return new Response(JSON.stringify(history))
      const u = new URL(url, 'http://x')
      return new Response(JSON.stringify(diff(u.searchParams.get('from')!, u.searchParams.get('to')!)))
    })
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    fetchMock.mockReset()
  })

  it('diffs the two latest commits by default and shows the containers view', async () => {
    renderPage()

    expect(await screen.findByTestId('diff-summary')).toHaveTextContent('aaaaaaa → bbbbbbb')
    expect(fetchMock).toHaveBeenCalledWith(`/api/repos/acme/shop/diff?from=${OLD}&to=${NEW}`, expect.anything())
    expect(screen.getByTestId('diff-summary')).toHaveTextContent('+1 elements')
    expect(screen.getByTestId('diff-summary')).toHaveTextContent('~1 changed')
    expect(await screen.findByText(/containers-diff/)).toBeInTheDocument()
    expect(screen.getByText('tech: MySQL 8 → PostgreSQL 16')).toBeInTheDocument()
    expect(screen.getByText('Charges payments')).toBeInTheDocument()
    expect(screen.getByLabelText('Legend')).toHaveTextContent('added')
  })

  it('lets you pick another base commit and switch views', async () => {
    renderPage()
    await screen.findByTestId('diff-summary')

    await userEvent.click(within(screen.getByTestId('commit-ccccccc')).getByLabelText('from'))

    await waitFor(() => expect(screen.getByTestId('diff-summary')).toHaveTextContent('ccccccc → bbbbbbb'))
    await userEvent.click(screen.getByRole('tab', { name: /L1/ }))
    expect(await screen.findByText(/context-diff/)).toBeInTheDocument()
  })

  it('links each commit to its model and to GitHub', async () => {
    renderPage()
    const item = await screen.findByTestId('commit-bbbbbbb')

    expect(within(item).getByText('bbbbbbb')).toHaveAttribute('href', `https://github.com/acme/shop/tree/${NEW}`)
    await userEvent.click(within(item).getByText('Open model →'))
    expect(await screen.findByText('analysis page')).toBeInTheDocument()
  })

  it('explains when there is nothing to compare yet', async () => {
    fetchMock.mockImplementation(async () => new Response(JSON.stringify([history[0]])))
    renderPage()

    expect(await screen.findByText(/Only one commit has been analysed/)).toBeInTheDocument()
    expect(fetchMock).toHaveBeenCalledTimes(1) // no diff request
  })
})
