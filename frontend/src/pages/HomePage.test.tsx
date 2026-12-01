import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import HomePage from './HomePage'

function renderHome() {
  return render(
    <MemoryRouter initialEntries={['/']}>
      <Routes>
        <Route path="/" element={<HomePage />} />
        <Route path="/analyses/:id" element={<p>analysis page</p>} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('HomePage', () => {
  afterEach(() => vi.restoreAllMocks())

  it('lists which languages are supported', () => {
    renderHome()

    const support = screen.getByRole('region', { name: /language support/i })
    expect(support).toHaveTextContent(/Full:.*Java/)
    expect(support).toHaveTextContent(/Build files only:.*Go/)
    expect(support).toHaveTextContent(/Not yet:.*Python/)
  })

  it('rejects non-GitHub URLs without calling the API', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch')
    renderHome()

    await userEvent.type(screen.getByLabelText(/repository url/i), 'https://gitlab.com/a/b')
    await userEvent.click(screen.getByRole('button', { name: /analyze/i }))

    expect(screen.getByRole('alert')).toHaveTextContent(/github\.com/)
    expect(fetchSpy).not.toHaveBeenCalled()
  })

  it('starts an analysis and navigates to it', async () => {
    const fetchSpy = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValue(new Response(JSON.stringify({ analysisId: 'abc' }), { status: 202 }))
    renderHome()

    await userEvent.type(screen.getByLabelText(/repository url/i), 'https://github.com/acme/shop')
    await userEvent.click(screen.getByRole('button', { name: /analyze/i }))

    expect(await screen.findByText('analysis page')).toBeInTheDocument()
    expect(fetchSpy).toHaveBeenCalledWith('/api/analyses', expect.objectContaining({ method: 'POST' }))
  })

  it('shows backend problem detail on failure', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ detail: 'Rate limit exceeded' }), { status: 429 }),
    )
    renderHome()

    await userEvent.type(screen.getByLabelText(/repository url/i), 'https://github.com/acme/shop')
    await userEvent.click(screen.getByRole('button', { name: /analyze/i }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Rate limit exceeded')
  })

  it('can force a re-analysis', async () => {
    const fetchSpy = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValue(new Response(JSON.stringify({ analysisId: 'abc' }), { status: 202 }))
    renderHome()

    await userEvent.type(screen.getByLabelText(/repository url/i), 'https://github.com/acme/shop')
    await userEvent.click(screen.getByLabelText(/re-analyse even if/i))
    await userEvent.click(screen.getByRole('button', { name: /analyze/i }))

    await screen.findByText('analysis page')
    const body = JSON.parse((fetchSpy.mock.calls[0]![1] as RequestInit).body as string)
    expect(body).toEqual({ repoUrl: 'https://github.com/acme/shop', force: true })
  })
})
