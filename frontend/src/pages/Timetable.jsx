import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, useApi } from '../components/ui'

export const DAYS = ['', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun']

// M05 Timetable and Resource Scheduling: staff schedule classes; everyone sees their own week.
export default function Timetable() {
  const { hasRole } = useAuth()
  const staff = hasRole('ADMIN', 'REGISTRAR', 'HOD', 'DEAN', 'AUDITOR')
  const canManage = hasRole('ADMIN', 'REGISTRAR', 'HOD')
  const [view, setView] = useState(staff ? 'all' : 'mine')
  const slots = useApi(view === 'all' ? '/timetable/slots' : '/timetable/me')
  const [modal, setModal] = useState(null)
  const [error, setError] = useState(null)
  const remove = async (s) => {
    setError(null)
    try { await api(`/timetable/slots/${s.id}`, { method: 'DELETE' }); slots.reload() } catch (err) { setError(err.message) }
  }
  return (
    <>
      <h2>Timetable</h2>
      <div className="toolbar">
        {staff && (
          <select value={view} onChange={(e) => setView(e.target.value)} style={{ maxWidth: 220 }} aria-label="View">
            <option value="all">All classes</option>
            <option value="mine">My classes</option>
          </select>
        )}
        <span className="spacer" />
        {canManage && <button onClick={() => setModal('room')}>New room</button>}
        {canManage && <button className="primary" onClick={() => setModal('slot')}>Schedule class</button>}
      </div>
      <Alert>{error || slots.error}</Alert>
      <WeekTable slots={slots.data ?? []} onRemove={canManage && view === 'all' ? remove : null} />
      {modal === 'slot' && <SlotForm onClose={() => setModal(null)} onSaved={() => { setModal(null); slots.reload() }} />}
      {modal === 'room' && <RoomForm onClose={() => setModal(null)} />}
    </>
  )
}

export function WeekTable({ slots, onRemove, action }) {
  return (
    <table>
      <thead><tr><th>Day</th><th>Time</th><th>Course</th><th>Section</th><th>Teacher</th><th>Room</th><th>Students</th><th /></tr></thead>
      <tbody>
        {slots.map((s) => (
          <tr key={s.id}>
            <td>{DAYS[s.dayOfWeek]}</td><td>{s.startTime}–{s.endTime}</td><td>{s.courseCode} {s.courseTitle}</td><td>{s.section}</td>
            <td>{s.facultyName}</td><td>{s.roomCode}</td><td>{s.students}</td>
            <td>{action?.(s)}{onRemove && <button className="link" onClick={() => onRemove(s)}>Remove</button>}</td>
          </tr>
        ))}
        {slots.length === 0 && <tr><td colSpan={8} className="muted">No classes scheduled.</td></tr>}
      </tbody>
    </table>
  )
}

function SlotForm({ onClose, onSaved }) {
  const offerings = useApi('/registration/offerings')
  const rooms = useApi('/timetable/rooms')
  const faculty = useApi('/timetable/faculty')
  const [form, setForm] = useState({ offeringId: '', facultyId: '', roomId: '', dayOfWeek: 1, startTime: '09:00', endTime: '10:00' })
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const submit = async (e) => {
    e.preventDefault(); setError(null)
    try {
      await api('/timetable/slots', { method: 'POST', body: { ...form, offeringId: Number(form.offeringId), facultyId: Number(form.facultyId), roomId: Number(form.roomId), dayOfWeek: Number(form.dayOfWeek) } })
      onSaved()
    } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="Schedule a class" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Published roster *<select value={form.offeringId} onChange={set('offeringId')} required>
          <option value="">Select…</option>
          {(offerings.data ?? []).filter((o) => o.status === 'PUBLISHED').map((o) => <option key={o.id} value={o.id}>{o.courseCode} {o.courseTitle} · sec {o.section} · {o.academicYear} · {o.registered} students</option>)}
        </select></label>
        <label>Teacher *<select value={form.facultyId} onChange={set('facultyId')} required>
          <option value="">Select…</option>
          {(faculty.data ?? []).map((f) => <option key={f.id} value={f.id}>{f.fullName} ({f.username}){f.hrStatus && f.hrStatus !== 'ACTIVE' ? ` · ${f.hrStatus}` : ''}</option>)}
        </select></label>
        <label>Room *<select value={form.roomId} onChange={set('roomId')} required>
          <option value="">Select…</option>
          {(rooms.data ?? []).filter((r) => r.active).map((r) => <option key={r.id} value={r.id}>{r.code} {r.name} · seats {r.capacity}</option>)}
        </select></label>
        <label>Day *<select value={form.dayOfWeek} onChange={set('dayOfWeek')}>
          {DAYS.slice(1).map((d, i) => <option key={d} value={i + 1}>{d}</option>)}
        </select></label>
        <label>Starts *<input type="time" value={form.startTime} onChange={set('startTime')} required /></label>
        <label>Ends *<input type="time" value={form.endTime} onChange={set('endTime')} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Schedule</button></div>
      </form>
    </Modal>
  )
}

function RoomForm({ onClose }) {
  const [form, setForm] = useState({ code: '', name: '', capacity: 60 })
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { await api('/timetable/rooms', { method: 'POST', body: { ...form, capacity: Number(form.capacity) } }); onClose() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="New room" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Code *<input value={form.code} onChange={(e) => setForm({ ...form, code: e.target.value })} required /></label>
        <label>Name *<input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required /></label>
        <label>Seats *<input type="number" min="1" value={form.capacity} onChange={(e) => setForm({ ...form, capacity: e.target.value })} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Create</button></div>
      </form>
    </Modal>
  )
}
