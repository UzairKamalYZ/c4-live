export interface StartAnalysisResponse {
  analysisId: string
}

export interface AnalysisSummary {
  id: string
  repo: string
  status: 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED'
  stage: 'INGEST' | 'ANALYZE' | 'LLM' | 'VALIDATE' | 'COMPILE' | null
  commitSha: string | null
  failureReason: string | null
  createdAt: string
  finishedAt: string | null
}

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(path, {
    ...init,
    headers: { 'Content-Type': 'application/json', Accept: 'application/json', ...init?.headers },
  })
  if (!res.ok) {
    let detail = res.statusText
    try {
      const body = (await res.json()) as { detail?: string }
      detail = body.detail ?? detail
    } catch {
      /* non-JSON error body */
    }
    throw new ApiError(res.status, detail)
  }
  return (await res.json()) as T
}

export const api = {
  startAnalysis: (repoUrl: string, token?: string) =>
    request<StartAnalysisResponse>('/api/analyses', {
      method: 'POST',
      body: JSON.stringify({ repoUrl, token: token || undefined }),
    }),
  getAnalysis: (id: string) => request<AnalysisSummary>(`/api/analyses/${encodeURIComponent(id)}`),
}

const GITHUB_REPO = /^(?:https?:\/\/)?(?:www\.)?github\.com\/[A-Za-z0-9][\w.-]*\/[A-Za-z0-9][\w.-]*?(?:\.git)?\/?$/i

/** Client-side pre-check; the backend remains the authority. */
export function isGithubRepoUrl(url: string): boolean {
  return GITHUB_REPO.test(url.trim())
}
