export type Stage = 'INGEST' | 'ANALYZE' | 'LLM' | 'VALIDATE' | 'COMPILE'
export const STAGES: Stage[] = ['INGEST', 'ANALYZE', 'LLM', 'VALIDATE', 'COMPILE']

export type NodeType = 'person' | 'system' | 'external-system' | 'container' | 'database' | 'queue' | 'component'

export interface C4Node {
  id: string
  name: string
  level: 'L1' | 'L2' | 'L3'
  type: NodeType
  parent: string | null
  tech: string
  description: string
  paths: string[]
}

export interface C4Edge {
  from: string
  to: string
  kind: 'rest' | 'grpc' | 'event' | 'db' | 'depends-on'
  label: string
  evidence: string[]
}

export interface Violation {
  ruleId: string
  severity: 'high' | 'medium' | 'low'
  from: string | null
  to: string | null
  evidence: string[]
  suggestedFix: string | null
}

export interface C4Graph {
  repo: string
  commitSha: string
  generatedAt: string
  nodes: C4Node[]
  edges: C4Edge[]
  violations: Violation[]
  unknowns: string[]
}

export interface ViewInfo {
  key: string
  kind: 'CONTEXT' | 'CONTAINER' | 'COMPONENT'
  title: string
  mermaid: string | null
}

export interface GenerationStats {
  provider: string
  model: string
  attempts: number
  estimatedInputTokens: number
  inputTokens: number
  outputTokens: number
  excerpts: number
}

export interface StartAnalysisResponse {
  analysisId: string
}

export interface AnalysisSummary {
  id: string
  repo: string
  status: 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED'
  stage: Stage | null
  commitSha: string | null
  failureReason: string | null
  createdAt: string
  finishedAt: string | null
  fromCache: boolean
  graph: C4Graph | null
  generation: GenerationStats | null
  views: ViewInfo[]
  analysisWarnings: string[]
}

export interface AnalysisEvent {
  type: 'stage-started' | 'stage-completed' | 'progress' | 'completed' | 'failed'
  stage: Stage | null
  message: string
  at: string
  durationMs: number | null
}

export interface SnapshotSummary {
  repo: string
  commitSha: string
  branch: string | null
  createdAt: string
  analysisId: string | null
  elements: number
  relationships: number
  violations: number
  provider: string | null
  model: string | null
}

export type ChangeType = 'ADDED' | 'REMOVED' | 'CHANGED'

export interface NodeChange {
  type: ChangeType
  id: string
  previousId: string | null
  name: string
  nodeType: NodeType
  level: 'L1' | 'L2' | 'L3'
  changedFields: string[]
  before: C4Node | null
  after: C4Node | null
}

export interface EdgeChange {
  type: ChangeType
  from: string
  to: string
  kind: C4Edge['kind']
  label: string
  evidence: string[]
}

export interface GraphDiff {
  repo: string
  fromSha: string
  toSha: string
  nodes: NodeChange[]
  edges: EdgeChange[]
  violations: { type: ChangeType; violation: Violation }[]
  summary: {
    addedNodes: number
    removedNodes: number
    changedNodes: number
    addedEdges: number
    removedEdges: number
    newViolations: number
    resolvedViolations: number
  }
}

export interface DiffResult {
  diff: GraphDiff
  views: ViewInfo[]
}

export type ExportFormat = 'md' | 'mermaid' | 'structurizr' | 'plantuml'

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

const enc = encodeURIComponent

export const api = {
  startAnalysis: (repoUrl: string, token?: string, force = false) =>
    request<StartAnalysisResponse>('/api/analyses', {
      method: 'POST',
      body: JSON.stringify({ repoUrl, token: token || undefined, force: force || undefined }),
    }),
  getAnalysis: (id: string) => request<AnalysisSummary>(`/api/analyses/${enc(id)}`),
  eventsUrl: (id: string) => `/api/analyses/${enc(id)}/events`,
  history: (owner: string, repo: string) => request<SnapshotSummary[]>(`/api/repos/${enc(owner)}/${enc(repo)}/history`),
  diff: (owner: string, repo: string, from: string, to: string) =>
    request<DiffResult>(`/api/repos/${enc(owner)}/${enc(repo)}/diff?from=${enc(from)}&to=${enc(to)}`),
  exportUrl: (id: string, format: ExportFormat, view?: string) =>
    `/api/analyses/${enc(id)}/export?format=${enc(format)}${view ? `&view=${enc(view)}` : ''}`,
}

const GITHUB_REPO = /^(?:https?:\/\/)?(?:www\.)?github\.com\/[A-Za-z0-9][\w.-]*\/[A-Za-z0-9][\w.-]*?(?:\.git)?\/?$/i

/** Client-side pre-check; the backend remains the authority. */
export function isGithubRepoUrl(url: string): boolean {
  return GITHUB_REPO.test(url.trim())
}

const REPO = /^[A-Za-z0-9][\w.-]*\/[A-Za-z0-9][\w.-]*$/
const SHA = /^[0-9a-f]{40}$/

/** github.com permalink for an evidence path; null if inputs look wrong (never another host). */
export function githubFileUrl(repo: string, sha: string, path: string): string | null {
  if (!REPO.test(repo) || !SHA.test(sha)) return null
  const clean = path.replace(/^\/+|\/+$/g, '')
  return `https://github.com/${repo}/blob/${sha}/${clean.split('/').map(enc).join('/')}`
}
