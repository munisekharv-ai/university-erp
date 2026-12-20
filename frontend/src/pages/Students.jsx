import { useState } from 'react'
import { Alert, Modal, StatusBadge, useApi } from '../components/ui'

// M02 Student Information System: staff list and record view; students see their own record.
export default function Students() {
  const programs = useApi('/master/programs?activeOnly=true')
  const [programId, setProgramId] = useState('')
  const list = useApi(`/students${programId ? `?programId=${programId}` : ''}`)
  const [open, setOpen] = useState(null)
  return (
    <>
      <h2>Students</h2>
      <div className="toolbar">
        <select value={programId} onChange={(e) => setProgramId(e.target.value)} style={{ maxWidth: 360 }} aria-label="Program">
          <option value="">All programs</option>
          {(programs.data ?? []).map((p) => <option key={p.id} value={p.id}>{p.code} – {p.name}</option>)}
        </select>
      </div>
      <Alert>{list.error}</Alert>
      <table>
        <thead><tr><th>Roll no.</th><th>Name</th><th>Program</th><th>Regulation</th><th>Admitted</th><th>Semester</th><th>Status</th></tr></thead>
        <tbody>
          {(list.data ?? []).map((s) => (
            <tr key={s.studentId}>
              <td><button className="link" onClick={() => setOpen(s.studentId)}>{s.rollNo}</button></td><td>{s.fullName}</td>
              <td>{s.programCode}</td><td>{s.regulationCode}</td><td>{s.admissionYear}</td><td>{s.currentSemester}</td><td><StatusBadge value={s.status} /></td>
            </tr>
          ))}
          {list.data?.length === 0 && <tr><td colSpan={7} className="muted">No student records. Records are created when an application is admitted.</td></tr>}
        </tbody>
      </table>
      {open && <Modal title="Student record" onClose={() => setOpen(null)}><StudentRecord path={`/students/${open}`} /></Modal>}
    </>
  )
}

export function MyRecord() {
  return (
    <>
      <h2>My record</h2>
      <StudentRecord path="/students/me" />
    </>
  )
}

function StudentRecord({ path }) {
  const rec = useApi(path)
  const d = rec.data
  return (
    <>
      <Alert>{rec.error}</Alert>
      {d && (
        <>
          <p><strong>{d.rollNo}</strong> {d.fullName} · {d.programCode} {d.programName} · regulation {d.regulationCode} · admitted {d.admissionYear} · semester {d.currentSemester} · <StatusBadge value={d.status} /></p>
          <h3>Semester {d.currentSemester} curriculum</h3>
          <table>
            <thead><tr><th>Course</th><th>Credits</th><th>Category</th></tr></thead>
            <tbody>
              {d.curriculum.map((c) => <tr key={c.id}><td>{c.courseCode} {c.courseTitle}</td><td>{c.credits}</td><td>{c.category}</td></tr>)}
              {d.curriculum.length === 0 && <tr><td colSpan={3} className="muted">No courses in the curriculum for this semester yet.</td></tr>}
            </tbody>
          </table>
          <h3>Registrations</h3>
          <table>
            <thead><tr><th>Year</th><th>Semester</th><th>Course</th><th>Section</th><th>Roster</th></tr></thead>
            <tbody>
              {d.registrations.map((r) => <tr key={r.id}><td>{r.academicYear}</td><td>{r.semester}</td><td>{r.courseCode} {r.courseTitle}</td><td>{r.section}</td><td><StatusBadge value={r.rosterStatus} /></td></tr>)}
              {d.registrations.length === 0 && <tr><td colSpan={5} className="muted">Not registered for any course yet.</td></tr>}
            </tbody>
          </table>
        </>
      )}
    </>
  )
}
