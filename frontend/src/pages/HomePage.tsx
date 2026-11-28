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
      <h1 className="text-3xl font-bold tracking-tight">Map any GitHub repo to C4</h1>
      <p className="mt-2 text-slate-600">
        Context, containers and components — generated from code evidence, checked for drift, tracked per commit.
      </p>
      <form onSubmit={onSubmit} className="mt-8 space-y-4" noValidate>
        <div>
          <label htmlFor="repoUrl" className="block text-sm font-medium text-slate-700">
            Repository URL
          </label>
          <div className="mt-1 flex gap-2">
            <input
              id="repoUrl"
              type="url"
              value={repoUrl}
              onChange={(e) => setRepoUrl(e.target.value)}
              placeholder="https://github.com/owner/repo"
              className="w-full rounded-md border border-slate-300 bg-white px-3 py-2 shadow-sm focus:border-indigo-500 focus:ring-2 focus:ring-indigo-200 focus:outline-none"
              autoComplete="off"
              spellCheck={false}
            />
            <button
              type="submit"
              disabled={submitting}
              className="rounded-md bg-indigo-600 px-5 py-2 font-medium text-white shadow-sm hover:bg-indigo-700 disabled:opacity-60"
            >
              {submitting ? 'Starting…' : 'Analyze'}
            </button>
          </div>
        </div>
        <div>
          <button
            type="button"
            onClick={() => setShowToken((v) => !v)}
            className="text-sm text-indigo-600 hover:underline"
          >
            {showToken ? 'Hide' : 'Private repo? Add a token'}
          </button>
          {showToken && (
            <div className="mt-2">
              <label htmlFor="token" className="block text-sm font-medium text-slate-700">
                GitHub token (read-only scope is enough; never stored in plain text)
              </label>
              <input
                id="token"
                type="password"
                value={token}
                onChange={(e) => setToken(e.target.value)}
                className="mt-1 w-full rounded-md border border-slate-300 bg-white px-3 py-2 shadow-sm focus:border-indigo-500 focus:outline-none"
                autoComplete="off"
              />
            </div>
          )}
        </div>
        <label className="flex items-center gap-2 text-sm text-slate-600">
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
