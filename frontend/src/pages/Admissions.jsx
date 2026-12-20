import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, fmtDate, useApi } from '../components/ui'
import { ReasonModal } from './Examinations'

// M01 Admissions and Enrollment: applications, admit and reject.
export default function Admissions() {
  const { hasRole } = useAuth()
  const canDecide = hasRole('ADMIN', 'REGISTRAR', 'ADMISSIONS')
  const [status, setStatus] = useState('SUBMITTED')
  const apps = useApi(`/admissions/applications${status ? `?status=${status}` : ''}`)
  const [modal, setModal] = useState(null)
  const [error, setError] = useState(null)
  const [admitted, setAdmitted] = useState(null)

  const decide = async (app, kind, reason) => {
    setError(null)
    try {
      const res = await api(`/admissions/applications/${app.id}/${kind}`, { method: 'POST', body: { reason } })
      setModal(null)
      if (kind === 'admit') setAdmitted(res)
      apps.reload()
    } catch (err) { setError(err.message); setModal(null) }
  }

  return (
    <>
      <h2>Admissions</h2>
      <div className="toolbar">
        <select value={status} onChange={(e) => setStatus(e.target.value)} style={{ maxWidth: 200 }} aria-label="Status">
          <option value="">All applications</option>
          <option value="SUBMITTED">Submitted</option>
          <option value="ADMITTED">Admitted</option>
          <option value="REJECTED">Rejected</option>
        </select>
        <span className="spacer" />
        {canDecide && <button className="primary" onClick={() => setModal({ kind: 'new' })}>New application</button>}
      </div>
      <Alert>{error || apps.error}</Alert>
      <table>
        <thead><tr><th>Application</th><th>Applicant</th><th>Program</th><th>Year</th><th>Score</th><th>Status</th><th>Decision</th><th /></tr></thead>
        <tbody>
          {(apps.data ?? []).map((a) => (
            <tr key={a.id}>
              <td>{a.applicationNo}</td><td>{a.fullName}<div className="muted">{a.email}</div></td><td>{a.programCode}</td>
              <td>{a.academicYear}</td><td>{a.qualifyingScore ?? '–'}</td><td><StatusBadge value={a.status} /></td>
              <td className="muted">{a.decisionReason}{a.decidedBy && ` · ${a.decidedBy} ${fmtDate(a.decidedAt)}`}</td>
              <td>{canDecide && a.status === 'SUBMITTED' && (
                <>
                  <button className="link" onClick={() => setModal({ kind: 'admit', app: a })}>Admit</button>{' '}
                  <button className="link" onClick={() => setModal({ kind: 'reject', app: a })}>Reject</button>
                </>
              )}</td>
            </tr>
          ))}
          {apps.data?.length === 0 && <tr><td colSpan={8} className="muted">No applications.</td></tr>}
        </tbody>
      </table>
      {modal?.kind === 'new' && <ApplicationForm onClose={() => setModal(null)} onSaved={() => { setModal(null); setStatus('SUBMITTED'); apps.reload() }} />}
      {modal?.kind === 'admit' && <ReasonModal title={`Admit ${modal.app.fullName}`} label="Reason *" action="Admit"
        onClose={() => setModal(null)} onSubmit={(r) => decide(modal.app, 'admit', r)} />}
      {modal?.kind === 'reject' && <ReasonModal title={`Reject ${modal.app.fullName}`} label="Reason *" action="Reject"
        onClose={() => setModal(null)} onSubmit={(r) => decide(modal.app, 'reject', r)} />}
      {admitted && (
        <Modal title="Student admitted" onClose={() => setAdmitted(null)}>
          <p>{admitted.fullName} is admitted as <strong>{admitted.student.rollNo}</strong>.</p>
          <table>
            <tbody>
              <tr><th>Username</th><td>{admitted.student.username}</td></tr>
              <tr><th>Temporary password</th><td><code>{admitted.student.temporaryPassword}</code></td></tr>
            </tbody>
          </table>
          <Alert kind="info">The temporary password is shown only once. The student must change it at first sign-in.</Alert>
          <div className="form-actions"><button className="primary" onClick={() => setAdmitted(null)}>Done</button></div>
        </Modal>
      )}
    </>
  )
}

function ApplicationForm({ onClose, onSaved }) {
  const programs = useApi('/master/programs?activeOnly=true')
  const years = useApi('/master/academic-years?activeOnly=true')
  const [form, setForm] = useState({ fullName: '', email: '', dateOfBirth: '', programId: '', academicYearId: '', qualifyingScore: '' })
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const submit = async (e) => {
    e.preventDefault()
    try {
      await api('/admissions/applications', { method: 'POST', body: { ...form, dateOfBirth: form.dateOfBirth || null,
        programId: Number(form.programId), academicYearId: Number(form.academicYearId),
        qualifyingScore: form.qualifyingScore === '' ? null : Number(form.qualifyingScore) } })
      onSaved()
    } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="New application" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Full name *<input value={form.fullName} onChange={set('fullName')} required /></label>
        <label>Email *<input type="email" value={form.email} onChange={set('email')} required /></label>
        <label>Date of birth<input type="date" value={form.dateOfBirth} onChange={set('dateOfBirth')} /></label>
        <label>Program *<select value={form.programId} onChange={set('programId')} required>
          <option value="">Select…</option>
          {(programs.data ?? []).map((p) => <option key={p.id} value={p.id}>{p.code} – {p.name}</option>)}
        </select></label>
        <label>Academic year *<select value={form.academicYearId} onChange={set('academicYearId')} required>
          <option value="">Select…</option>
          {(years.data ?? []).map((y) => <option key={y.id} value={y.id}>{y.code}</option>)}
        </select></label>
        <label>Qualifying score (%)<input type="number" min="0" max="100" step="0.01" value={form.qualifyingScore} onChange={set('qualifyingScore')} /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Submit</button></div>
      </form>
    </Modal>
  )
}
