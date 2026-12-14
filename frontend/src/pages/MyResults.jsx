import { useState } from 'react'
import { Alert, useApi } from '../components/ui'
import { TraceModal } from './Results'

// Student view: current results, SGPA per academic year, CGPA.
export default function MyResults() {
  const rec = useApi('/results/me')
  const [trace, setTrace] = useState(null)
  const d = rec.data
  return (
    <>
      <h2>My results</h2>
      <Alert>{rec.error}</Alert>
      {d && (
        <>
          <p className="muted">{d.uniqueId} {d.fullName} · CGPA <strong>{d.cgpa}</strong>{d.sgpa.map((s) => ` · ${s.academicYear}: SGPA ${s.sgpa} (${s.credits} credits)`).join('')}</p>
          <table>
            <thead><tr><th>Year</th><th>Course</th><th>Credits</th><th>Marks</th><th>Grade</th><th>GP</th><th /></tr></thead>
            <tbody>
              {d.results.map((r) => (
                <tr key={r.id}><td>{r.academicYear}</td><td>{r.courseCode} {r.courseTitle}</td><td>{r.credits}</td><td>{r.totalMarks}/{r.maxMarks}</td>
                  <td><strong>{r.grade}</strong></td><td>{r.gradePoint}</td><td><button className="link" onClick={() => setTrace(r.id)}>Details</button></td></tr>
              ))}
              {d.results.length === 0 && <tr><td colSpan={7} className="muted">No published results yet.</td></tr>}
            </tbody>
          </table>
        </>
      )}
      {trace && <TraceModal resultId={trace} onClose={() => setTrace(null)} />}
    </>
  )
}
