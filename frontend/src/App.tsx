import { Link, Route, Routes } from 'react-router-dom'
import HomePage from './pages/HomePage'
import AnalysisPage from './pages/AnalysisPage'
import HistoryPage from './pages/HistoryPage'

export default function App() {
  return (
    <div className="min-h-screen">
      <header className="sticky top-0 z-10 border-b border-border bg-background/80 backdrop-blur">
        <div className="mx-auto flex max-w-6xl items-center gap-3 px-4 py-3">
          <a href="https://kamtechsolutions.eu" target="_blank" rel="noopener noreferrer" aria-label="KamTech Solutions">
            <img src="/kamtech-logo.png" alt="KamTech Solutions" className="h-9 w-auto" />
          </a>
          <span className="h-6 w-px bg-border" aria-hidden="true" />
          <Link to="/" className="font-display text-lg font-bold tracking-tight text-foreground">
            Arch<span className="text-primary">Lens</span>
          </Link>
          <span className="hidden text-sm text-muted-foreground sm:inline">living architecture maps</span>
          <a
            href="https://kamtechsolutions.eu/contact"
            target="_blank"
            rel="noopener noreferrer"
            className="ml-auto rounded-md bg-primary px-4 py-2 text-sm font-medium text-primary-foreground shadow-sm hover:bg-primary-hover"
          >
            KamTech Solutions
          </a>
        </div>
      </header>
      <main className="mx-auto max-w-6xl px-4 py-8">
        <Routes>
          <Route path="/" element={<HomePage />} />
          <Route path="/analyses/:id" element={<AnalysisPage />} />
          <Route path="/repos/:owner/:repo/history" element={<HistoryPage />} />
        </Routes>
      </main>
    </div>
  )
}
