import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, useApi } from '../components/ui'
import { DAYS, WeekTable } from './Timetable'

const STATUSES = ['PRESENT', 'ABSENT', 'LATE', 'EXCUSED']

// M06 Attendance and Mentoring.
export default function Attendance() {
  const { hasRole } = useAuth()
  if (hasRole('STUDENT') && !hasRole('FACULTY', 'ADMIN', 'REGISTRAR', 'HOD')) return <MyAttendance />
  return <StaffAttendance faculty={hasRole('FACULTY')} canAssign={hasRole('ADMIN', 'REGISTRAR', 'HOD')} />
}

function StaffAttendance({ faculty, canAssign }) {
  const mine = useApi('/timetable/me')
  const offerings = useApi('/registration/offerings')
  const [offeringId, setOfferingId] = useState('')
  const summary = useApi(offeringId ? `/attendance/offerings/${offeringId}` : null)
  const [taking, setTaking] = useState(null)
  const [assigning, setAssigning] = useState(null)
  const [notice, setNotice] = useState(null)
  return (
    <>
      <h2>Attendance</h2>
      <Alert kind="info">{notice}</Alert>
      {faculty && (
        <>
          <h3>My classes</h3>
          <Alert>{mine.error}</Alert>
          <WeekTable slots={mine.data ?? []} action={(s) => <button className="link" onClick={() => setTaking(s)}>Take attendance</button>} />
          <Mentees />
        </>
      )}
      <h3>Class summary</h3>
      <div className="toolbar">
        <select value={offeringId} onChange={(e) => setOfferingId(e.target.value)} style={{ maxWidth: 420 }} aria-label="Course">
          <option value="">Select a course…</option>
          {(offerings.data ?? []).filter((o) => o.status === 'PUBLISHED').map((o) => <option key={o.id} value={o.id}>{o.courseCode} {o.courseTitle} · sec {o.section} · {o.academicYear}</option>)}
        </select>
      </div>
      <Alert>{summary.error}</Alert>
      {summary.data && (
        <>
          <p className="muted">{summary.data.classesHeld} classes held · students below {summary.data.threshold}% are flagged to their mentor</p>
          <table>
            <thead><tr><th>Roll no.</th><th>Name</th><th>Attended</th><th>Absent</th><th>%</th><th>Mentor</th><th /></tr></thead>
            <tbody>
              {summary.data.students.map((s) => (
                <tr key={s.studentId}>
                  <td>{s.rollNo}</td><td>{s.fullName}</td><td>{s.attended} / {s.counted}</td><td>{s.absent}</td>
                  <td>{s.percentage ?? '–'} {s.belowThreshold && <StatusBadge value="Below" />}</td>
                  <td>{s.mentorName ?? <span className="muted">none</span>}</td>
                  <td>{canAssign && <button className="link" onClick={() => setAssigning(s)}>Assign mentor</button>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
      {taking && <TakeForm slot={taking} onClose={() => setTaking(null)} onSaved={(msg) => { setTaking(null); setNotice(msg); summary.reload() }} />}
      {assigning && <MentorForm student={assigning} onClose={() => setAssigning(null)} onSaved={() => { setAssigning(null); summary.reload() }} />}
    </>
  )
}

function lastDateFor(dayOfWeek) {
  const d = new Date()
  const iso = ((d.getDay() + 6) % 7) + 1
  d.setDate(d.getDate() - ((iso - dayOfWeek + 7) % 7))
  return d.toISOString().slice(0, 10)
}

function TakeForm({ slot, onClose, onSaved }) {
  const roster = useApi(`/registration/offerings/${slot.offeringId}/roster`)
  const [date, setDate] = useState(lastDateFor(slot.dayOfWeek))
  const [marks, setMarks] = useState({})
  const [error, setError] = useState(null)
  const students = roster.data?.students ?? []
  const submit = async (e) => {
    e.preventDefault(); setError(null)
    try {
      const res = await api(`/attendance/slots/${slot.id}`, { method: 'POST', body: { date, entries: students.map((s) => ({ studentId: s.studentId, status: marks[s.studentId] ?? 'PRESENT' })) } })
      onSaved(`Attendance saved for ${slot.courseCode} on ${date}: ${Object.entries(res.counts).map(([k, v]) => `${v} ${k.toLowerCase()}`).join(', ')}.`)
    } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`${slot.courseCode} · ${DAYS[slot.dayOfWeek]} ${slot.startTime}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error || roster.error}</Alert>
        <label>Date *<input type="date" value={date} onChange={(e) => setDate(e.target.value)} required /></label>
        <table>
          <thead><tr><th>Student</th><th>Status</th></tr></thead>
          <tbody>
            {students.map((s) => (
              <tr key={s.studentId}>
                <td>{s.rollNo} {s.fullName}</td>
                <td><select value={marks[s.studentId] ?? 'PRESENT'} onChange={(e) => setMarks({ ...marks, [s.studentId]: e.target.value })} aria-label={`Status for ${s.rollNo}`}>
                  {STATUSES.map((x) => <option key={x}>{x}</option>)}
                </select></td>
              </tr>
            ))}
          </tbody>
        </table>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary" disabled={!students.length}>Save attendance</button></div>
      </form>
    </Modal>
  )
}

function Mentees() {
  const m = useApi('/attendance/mentees')
  if (!m.data?.length) return null
  return (
    <>
      <h3>My mentees</h3>
      <table>
        <thead><tr><th>Roll no.</th><th>Name</th><th>Courses below threshold</th></tr></thead>
        <tbody>
          {m.data.map((s) => (
            <tr key={s.studentId}><td>{s.rollNo}</td><td>{s.fullName}</td>
              <td>{s.flagged.length ? s.flagged.map((f) => `${f.courseCode} ${f.percentage}%`).join(', ') : <span className="muted">none</span>}</td></tr>
          ))}
        </tbody>
      </table>
    </>
  )
}

function MentorForm({ student, onClose, onSaved }) {
  const faculty = useApi('/timetable/faculty')
  const [mentorId, setMentorId] = useState('')
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { await api('/attendance/mentors', { method: 'POST', body: { studentId: student.studentId, mentorId: Number(mentorId) } }); onSaved() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Mentor for ${student.rollNo}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Mentor *<select value={mentorId} onChange={(e) => setMentorId(e.target.value)} required>
          <option value="">Select…</option>
          {(faculty.data ?? []).map((f) => <option key={f.id} value={f.id}>{f.fullName}</option>)}
        </select></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Assign</button></div>
      </form>
    </Modal>
  )
}

function MyAttendance() {
  const a = useApi('/attendance/me')
  return (
    <>
      <h2>My attendance</h2>
      <Alert>{a.error}</Alert>
      <table>
        <thead><tr><th>Course</th><th>Attended</th><th>Absent</th><th>%</th></tr></thead>
        <tbody>
          {(a.data ?? []).map((r) => (
            <tr key={r.offeringId}><td>{r.courseCode} {r.courseTitle}</td><td>{r.attended} / {r.counted}</td><td>{r.absent}</td>
              <td>{r.percentage ?? '–'} {r.belowThreshold && <StatusBadge value="Below" />}</td></tr>
          ))}
          {a.data?.length === 0 && <tr><td colSpan={4} className="muted">No classes yet.</td></tr>}
        </tbody>
      </table>
    </>
  )
}
