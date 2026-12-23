import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, StatusBadge, fmtDate, useApi } from '../components/ui'

// M07 Learning Management Integration: sync a published roster to the LMS and see its enrolments.
export default function Lms() {
  const { hasRole } = useAuth()
  const canSync = hasRole('ADMIN', 'REGISTRAR', 'HOD')
  const offerings = useApi('/registration/offerings')
  const [offeringId, setOfferingId] = useState('')
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const load = async (id) => {
    setOfferingId(id); setData(null); setError(null)
    if (!id) return
    try { setData(await api(`/lms/offerings/${id}`)) } catch (err) { setError(err.message) }
  }
  const sync = async () => {
    setError(null)
    try { setData(await api(`/lms/offerings/${offeringId}/sync`, { method: 'POST' })) } catch (err) { setError(err.message) }
  }
  const run = data?.lastRun
  return (
    <>
      <h2>LMS sync</h2>
      <div className="toolbar">
        <select value={offeringId} onChange={(e) => load(e.target.value)} style={{ maxWidth: 420 }} aria-label="Course">
          <option value="">Select a published roster…</option>
          {(offerings.data ?? []).filter((o) => o.status === 'PUBLISHED').map((o) => <option key={o.id} value={o.id}>{o.courseCode} {o.courseTitle} · sec {o.section} · {o.academicYear}</option>)}
        </select>
        <span className="spacer" />
        {canSync && offeringId && <button className="primary" onClick={sync}>Sync now</button>}
      </div>
      <Alert>{error}</Alert>
      {run && <Alert kind="info">Sync done: {run.added} added, {run.reactivated} reactivated, {run.dropped} dropped, {run.unchanged} unchanged.</Alert>}
      {data && (
        <>
          <p className="muted">LMS course {data.externalRef}</p>
          <table>
            <thead><tr><th>Role</th><th>User</th><th>Name</th><th>Status</th><th>Updated</th></tr></thead>
            <tbody>
              {data.enrollments.map((e) => <tr key={`${e.userId}-${e.role}`}><td>{e.role}</td><td>{e.username}</td><td>{e.fullName}</td><td><StatusBadge value={e.status} /></td><td>{fmtDate(e.updatedAt)}</td></tr>)}
            </tbody>
          </table>
          <h3>Recent syncs</h3>
          <table>
            <thead><tr><th>When</th><th>By</th><th>Added</th><th>Reactivated</th><th>Dropped</th><th>Unchanged</th></tr></thead>
            <tbody>{data.runs.map((r, i) => <tr key={i}><td>{fmtDate(r.runAt)}</td><td>{r.runBy}</td><td>{r.added}</td><td>{r.reactivated}</td><td>{r.dropped}</td><td>{r.unchanged}</td></tr>)}</tbody>
          </table>
        </>
      )}
    </>
  )
}
