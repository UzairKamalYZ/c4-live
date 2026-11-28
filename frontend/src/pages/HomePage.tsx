import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { api, ApiError, isGithubRepoUrl } from '../api/client'

export default function HomePage() {
  const navigate = useNavigate()
  const [repoUrl, setRepoUrl] = useState('')
  const [token, setToken] = useState('')
  const [showToken, setShowToken] = useState(false)
  const [force, setForce] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function onSubmit(e: FormEvent) {
    e.preventDefault()
    setError(null)
    if (!isGithubRepoUrl(repoUrl)) {
      setError('Enter a github.com repository URL, e.g. https://github.com/owner/repo')
      return
    }
    setSubmitting(true)
    try {
      const { analysisId } = await api.startAnalysis(repoUrl.trim(), token, force)
      navigate(`/analyses/${analysisId}`)
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not reach the ArchLens API')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="mx-auto max-w-2xl pt-12">
      <p className="inline-flex items-center gap-2 rounded-full border border-border bg-card px-3 py-1 text-xs text-muted-foreground">
        <span className="size-1.5 rounded-full bg-primary" aria-hidden="true" />
        by KamTech Solutions · Brussels
      </p>
      <h1 className="mt-4 text-4xl font-bold tracking-tight sm:text-5xl">
        Map any GitHub repo to <span className="text-primary">C4</span>.
      </h1>
      <p className="mt-2 text-muted-foreground">
        Context, containers and components — generated from code evidence, checked for drift, tracked per commit.
      </p>
      <form onSubmit={onSubmit} className="mt-8 space-y-4" noValidate>
        <div>
          <label htmlFor="repoUrl" className="block text-sm font-medium text-surface-foreground">
            Repository URL
          </label>
          <div className="mt-1 flex gap-2">
            <input
              id="repoUrl"
              type="url"
              value={repoUrl}
              onChange={(e) => setRepoUrl(e.target.value)}
              placeholder="https://github.com/owner/repo"
              className="w-full rounded-md border border-input bg-card px-3 py-2 shadow-sm focus:border-primary focus:ring-2 focus:ring-primary/20 focus:outline-none"
              autoComplete="off"
              spellCheck={false}
            />
            <button
              type="submit"
              disabled={submitting}
              className="rounded-md bg-primary px-5 py-2 font-medium text-primary-foreground shadow-sm hover:bg-primary-hover disabled:opacity-60"
            >
              {submitting ? 'Starting…' : 'Analyze'}
            </button>
          </div>
        </div>
        <div>
          <button
            type="button"
            onClick={() => setShowToken((v) => !v)}
            className="text-sm text-primary hover:underline"
          >
            {showToken ? 'Hide' : 'Private repo? Add a token'}
          </button>
          {showToken && (
            <div className="mt-2">
              <label htmlFor="token" className="block text-sm font-medium text-surface-foreground">
                GitHub token (read-only scope is enough; never stored in plain text)
              </label>
              <input
                id="token"
                type="password"
                value={token}
                onChange={(e) => setToken(e.target.value)}
                className="mt-1 w-full rounded-md border border-input bg-card px-3 py-2 shadow-sm focus:border-primary focus:outline-none"
                autoComplete="off"
              />
            </div>
          )}
        </div>
        <label className="flex items-center gap-2 text-sm text-muted-foreground">
          <input type="checkbox" checked={force} onChange={(e) => setForce(e.target.checked)} />
          Re-analyse even if this commit was analysed before (new LLM call)
        </label>
        {error && (
          <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">
            {error}
          </p>
        )}
      </form>
    </section>
  )
}
