import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, fmtDate, useApi } from '../components/ui'

// M04 Course Registration: offerings, cohort registration from the curriculum, rosters.
export default function Registration() {
  const { hasRole } = useAuth()
  const canManage = hasRole('ADMIN', 'REGISTRAR', 'HOD')
  const years = useApi('/master/academic-years?activeOnly=true')
  const [yearId, setYearId] = useState('')
  const offerings = useApi(`/registration/offerings${yearId ? `?academicYearId=${yearId}` : ''}`)
  const [modal, setModal] = useState(null)
  const [error, setError] = useState(null)
  const [notice, setNotice] = useState(null)
  const publish = async (o) => {
    setError(null)
    try { await api(`/registration/offerings/${o.id}/publish`, { method: 'POST' }); setNotice(`Roster of ${o.courseCode} section ${o.section} published and frozen.`); offerings.reload() }
    catch (err) { setError(err.message) }
  }
  return (
    <>
      <h2>Course registration</h2>
      <div className="toolbar">
        <select value={yearId} onChange={(e) => setYearId(e.target.value)} style={{ maxWidth: 220 }} aria-label="Academic year">
          <option value="">All years</option>
          {(years.data ?? []).map((y) => <option key={y.id} value={y.id}>{y.code}</option>)}
        </select>
        <span className="spacer" />
        {canManage && <button onClick={() => setModal({ kind: 'cohort' })}>Register cohort</button>}
        {canManage && <button className="primary" onClick={() => setModal({ kind: 'offering' })}>New offering</button>}
      </div>
      <Alert>{error || offerings.error}</Alert>
      <Alert kind="info">{notice}</Alert>
      <table>
        <thead><tr><th>Year</th><th>Semester</th><th>Course</th><th>Section</th><th>Registered</th><th>Roster</th><th /></tr></thead>
        <tbody>
          {(offerings.data ?? []).map((o) => (
            <tr key={o.id}>
              <td>{o.academicYear}</td><td>{o.semester}</td><td>{o.courseCode} {o.courseTitle}</td><td>{o.section}</td>
              <td>{o.registered} / {o.capacity}</td><td><StatusBadge value={o.status} /></td>
              <td>
                <button className="link" onClick={() => setModal({ kind: 'roster', id: o.id })}>Roster</button>{' '}
                {canManage && o.status === 'OPEN' && o.registered > 0 && <button className="link" onClick={() => publish(o)}>Publish</button>}
              </td>
            </tr>
          ))}
          {offerings.data?.length === 0 && <tr><td colSpan={7} className="muted">No offerings yet.</td></tr>}
        </tbody>
      </table>
      {modal?.kind === 'offering' && <OfferingForm years={years.data ?? []} onClose={() => setModal(null)} onSaved={() => { setModal(null); offerings.reload() }} />}
      {modal?.kind === 'cohort' && <CohortForm years={years.data ?? []} onClose={() => { setModal(null); offerings.reload() }} />}
      {modal?.kind === 'roster' && <Roster id={modal.id} onClose={() => setModal(null)} />}
    </>
  )
}

function OfferingForm({ years, onClose, onSaved }) {
  const courses = useApi('/master/courses?activeOnly=true')
  const [form, setForm] = useState({ courseId: '', academicYearId: '', semester: 1, section: 'A', capacity: 60 })
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const submit = async (e) => {
    e.preventDefault()
    try {
      await api('/registration/offerings', { method: 'POST', body: { ...form, courseId: Number(form.courseId), academicYearId: Number(form.academicYearId), semester: Number(form.semester), capacity: Number(form.capacity) } })
      onSaved()
    } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="New offering" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Course *<select value={form.courseId} onChange={set('courseId')} required>
          <option value="">Select…</option>
          {(courses.data ?? []).map((c) => <option key={c.id} value={c.id}>{c.code} – {c.title}</option>)}
        </select></label>
        <label>Academic year *<select value={form.academicYearId} onChange={set('academicYearId')} required>
          <option value="">Select…</option>
          {years.map((y) => <option key={y.id} value={y.id}>{y.code}</option>)}
        </select></label>
        <label>Semester *<input type="number" min="1" max="14" value={form.semester} onChange={set('semester')} required /></label>
        <label>Section<input value={form.section} onChange={set('section')} maxLength={10} /></label>
        <label>Capacity *<input type="number" min="1" value={form.capacity} onChange={set('capacity')} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Create</button></div>
      </form>
    </Modal>
  )
}

function CohortForm({ years, onClose }) {
  const programs = useApi('/master/programs?activeOnly=true')
  const [form, setForm] = useState({ programId: '', academicYearId: '', semester: 1 })
  const [error, setError] = useState(null)
  const [result, setResult] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const submit = async (e) => {
    e.preventDefault(); setError(null)
    try { setResult(await api('/registration/cohort', { method: 'POST', body: { programId: Number(form.programId), academicYearId: Number(form.academicYearId), semester: Number(form.semester) } })) }
    catch (err) { setError(err.message) }
  }
  return (
    <Modal title="Register a cohort into core courses" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <p className="muted">Registers every active student of the program in this semester into the core courses of their curriculum. Running it again is safe.</p>
        <label>Program *<select value={form.programId} onChange={set('programId')} required>
          <option value="">Select…</option>
          {(programs.data ?? []).map((p) => <option key={p.id} value={p.id}>{p.code} – {p.name}</option>)}
        </select></label>
        <label>Academic year *<select value={form.academicYearId} onChange={set('academicYearId')} required>
          <option value="">Select…</option>
          {years.map((y) => <option key={y.id} value={y.id}>{y.code}</option>)}
        </select></label>
        <label>Semester *<input type="number" min="1" max="14" value={form.semester} onChange={set('semester')} required /></label>
        {result && (
          <Alert kind={result.unplaced.length ? 'error' : 'info'}>
            {result.students} students: {result.registered} registered, {result.alreadyRegistered} already registered, {result.unplaced.length} not placed.
            {result.unplaced.map((u) => <div key={`${u.studentId}-${u.courseCode}`}>{u.rollNo} · {u.courseCode}: {u.reason}</div>)}
          </Alert>
        )}
        <div className="form-actions"><button type="button" onClick={onClose}>Close</button><button className="primary">Register</button></div>
      </form>
    </Modal>
  )
}

function Roster({ id, onClose }) {
  const r = useApi(`/registration/offerings/${id}/roster`)
  const d = r.data
  return (
    <Modal title={d ? `${d.courseCode} ${d.courseTitle} · section ${d.section}` : 'Roster'} onClose={onClose}>
      <Alert>{r.error}</Alert>
      {d && (
        <>
          <p className="muted">{d.academicYear} · semester {d.semester} · {d.registered} of {d.capacity} · <StatusBadge value={d.status} />{d.publishedAt && ` by ${d.publishedBy} ${fmtDate(d.publishedAt)}`}</p>
          <table>
            <thead><tr><th>Roll no.</th><th>Name</th><th>Program</th><th>Regulation</th></tr></thead>
            <tbody>
              {d.students.map((s) => <tr key={s.studentId}><td>{s.rollNo}</td><td>{s.fullName}</td><td>{s.programCode}</td><td>{s.regulationCode}</td></tr>)}
              {d.students.length === 0 && <tr><td colSpan={4} className="muted">No students registered.</td></tr>}
            </tbody>
          </table>
        </>
      )}
    </Modal>
  )
}
