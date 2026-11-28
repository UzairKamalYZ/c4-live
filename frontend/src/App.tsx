import { Link, Route, Routes } from 'react-router-dom'
import HomePage from './pages/HomePage'
import AnalysisPage from './pages/AnalysisPage'
import HistoryPage from './pages/HistoryPage'

export default function App() {
  return (
    <div className="min-h-screen">
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-6xl items-center gap-3 px-4 py-3">
          <Link to="/" className="text-lg font-semibold tracking-tight text-indigo-600">
            ArchLens
          </Link>
          <span className="text-sm text-slate-500">living architecture maps</span>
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
