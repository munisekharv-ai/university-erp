import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, fmtDate, useApi } from '../components/ui'

// M09 Results and Academic Records: versioned results, release processing, and traceability.
export default function Results() {
  const { hasRole } = useAuth()
  const [tab, setTab] = useState('results')
  return (
    <>
      <h2>Results</h2>
      <div className="tabs">
        <button className={tab === 'results' ? 'active' : ''} onClick={() => setTab('results')}>Results by exam</button>
        <button className={tab === 'releases' ? 'active' : ''} onClick={() => setTab('releases')}>Release processing</button>
      </div>
      {tab === 'results' ? <ResultsByExam /> : <ReleaseInbox canReplay={hasRole('ADMIN', 'COE')} canReset={hasRole('ADMIN')} />}
    </>
  )
}

function ResultsByExam() {
  const exams = useApi('/exams')
  const [examId, setExamId] = useState('')
  const [all, setAll] = useState(false)
  const results = useApi(examId ? `/results?examId=${examId}&includeSuperseded=${all}` : null)
  const summary = useApi(examId ? `/results/summary?examId=${examId}` : null)
  const [trace, setTrace] = useState(null)
  return (
    <>
      <div className="toolbar">
        <select value={examId} onChange={(e) => setExamId(e.target.value)} style={{ maxWidth: 360 }}>
          <option value="">Select an exam…</option>
          {(exams.data ?? []).map((e) => <option key={e.id} value={e.id}>{e.code} · {e.courseCode} · {e.academicYear}</option>)}
        </select>
        <label className="inline"><input type="checkbox" checked={all} onChange={(e) => setAll(e.target.checked)} /> Show superseded versions</label>
      </div>
      <Alert>{results.error}</Alert>
      {examId && summary.data && <ExamSummary s={summary.data} />}
      {examId && (
        <table>
          <thead><tr><th>Student</th><th>Version</th><th>Marks</th><th>%</th><th>Grade</th><th>GP</th><th>Release</th><th>Status</th><th /></tr></thead>
          <tbody>
            {(results.data ?? []).map((r) => (
              <tr key={r.id}>
                <td>{r.studentUid} {r.studentName}</td><td>v{r.version}</td><td>{r.totalMarks}/{r.maxMarks}</td><td>{r.percentage}</td>
                <td><strong>{r.grade}</strong></td><td>{r.gradePoint}</td><td>#{r.releaseId}</td><td><StatusBadge value={r.status} /></td>
                <td><button className="link" onClick={() => setTrace(r.id)}>Trace</button></td>
              </tr>
            ))}
            {results.data?.length === 0 && <tr><td colSpan={9} className="muted">No results yet. Results appear after awards are released.</td></tr>}
          </tbody>
        </table>
      )}
      {trace && <TraceModal resultId={trace} onClose={() => setTrace(null)} />}
    </>
  )
}

function ExamSummary({ s }) {
  return (
    <div className="toolbar" aria-label="Exam summary">
      <span><strong>{s.students}</strong> students</span>
      <span><strong>{s.passed}</strong> passed</span>
      <span><strong>{s.failed}</strong> failed</span>
      <span>Pass rate <strong>{s.passRate}%</strong></span>
      <span>Average <strong>{s.averagePercentage}%</strong></span>
      <span>{s.grades.map((g) => `${g.grade}: ${g.count}`).join(' · ') || 'No grades yet'}</span>
    </div>
  )
}

function ReleaseInbox({ canReplay, canReset }) {
  const inbox = useApi('/results/releases')
  const [error, setError] = useState(null)
  const act = async (id, path) => {
    setError(null)
    try { await api(`/results/releases/${id}/${path}`, { method: 'POST' }); inbox.reload() } catch (err) { setError(err.message) }
  }
  return (
    <>
      <Alert>{error || inbox.error}</Alert>
      <table>
        <thead><tr><th>Release</th><th>Exam</th><th>Students</th><th>Results created</th><th>Attempts</th><th>Status</th><th>Errors</th><th /></tr></thead>
        <tbody>
          {(inbox.data ?? []).map((r) => (
            <tr key={r.releaseId}>
              <td>#{r.releaseId} (no. {r.releaseNo})</td><td>{r.examCode}</td><td>{r.students}</td><td>{r.resultsCreated}</td><td>{r.attempts}</td>
              <td><StatusBadge value={r.status} /></td>
              <td className="muted">{r.errors.map((e, i) => <div key={i}>attempt {e.attempt}, student {e.studentId}: {e.message}</div>)}</td>
              <td className="nowrap">
                {canReplay && r.status !== 'PROCESSED' && <button className="link" onClick={() => act(r.releaseId, 'process')}>Retry now</button>}
                {canReset && r.status === 'FAILED' && <button className="link danger" onClick={() => act(r.releaseId, 'reset-attempts')}>Allow more attempts</button>}
              </td>
            </tr>
          ))}
          {inbox.data?.length === 0 && <tr><td colSpan={8} className="muted">No releases received.</td></tr>}
        </tbody>
      </table>
    </>
  )
}

export function TraceModal({ resultId, onClose }) {
  const t = useApi(`/results/${resultId}/trace`)
  const d = t.data
  return (
    <Modal title="Result trace" onClose={onClose}>
      <Alert>{t.error}</Alert>
      {d && (
        <>
          <dl className="profile">
            <dt>Student</dt><dd>{d.studentUid} {d.studentName}</dd>
            <dt>Course</dt><dd>{d.courseCode} {d.courseTitle} ({d.credits} credits)</dd>
            <dt>Result</dt><dd>v{d.version} <StatusBadge value={d.status} /> · {d.totalMarks}/{d.maxMarks} · {d.percentage}% · <strong>{d.grade}</strong> ({d.gradePoint})</dd>
            <dt>Release</dt><dd>no. {d.release.releaseNo} by {d.release.releasedBy} · {fmtDate(d.release.releasedAt)}{d.release.reason && ` · ${d.release.reason}`}</dd>
            <dt>Approved marks</dt><dd>v{d.approval.version} by {d.approval.approvedBy} · {fmtDate(d.approval.approvedAt)}{d.approval.reason && ` · ${d.approval.reason}`}</dd>
            <dt>Answer script</dt><dd>{d.approval.barcode}</dd>
          </dl>
          <h4>Question-part marks and answer segments</h4>
          <table>
            <thead><tr><th>Part</th><th>Marks</th><th>Evaluator</th><th>Segment</th><th>Pages</th></tr></thead>
            <tbody>
              {d.parts.map((p) => <tr key={p.segmentId}><td>{p.partCode}</td><td>{p.marks}/{p.maxMarks}</td><td>{p.evaluator}</td><td>#{p.segmentId} <span className="muted">{p.imageRef}</span></td><td>{p.pageFrom}–{p.pageTo}</td></tr>)}
            </tbody>
          </table>
        </>
      )}
    </Modal>
  )
}
