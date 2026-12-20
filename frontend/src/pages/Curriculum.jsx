import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, useApi } from '../components/ui'

// M03 Curriculum and Academic Planning: courses per regulation and semester.
export default function Curriculum() {
  const { hasRole } = useAuth()
  const canEdit = hasRole('ADMIN', 'REGISTRAR', 'HOD')
  const regs = useApi('/master/regulations?activeOnly=true')
  const courses = useApi('/master/courses?activeOnly=true')
  const [regId, setRegId] = useState('')
  const reg = useApi(regId ? `/curriculum/regulations/${regId}` : null)
  const [form, setForm] = useState({ semester: 1, courseId: '', category: 'CORE' })
  const [error, setError] = useState(null)
  const add = async (e) => {
    e.preventDefault(); setError(null)
    try {
      await api(`/curriculum/regulations/${regId}/courses`, { method: 'POST', body: { semester: Number(form.semester), courseId: Number(form.courseId), category: form.category } })
      setForm({ ...form, courseId: '' }); reg.reload()
    } catch (err) { setError(err.message) }
  }
  const bySem = {}
  for (const c of reg.data?.courses ?? []) (bySem[c.semester] ??= []).push(c)
  return (
    <>
      <h2>Curriculum</h2>
      <div className="toolbar">
        <select value={regId} onChange={(e) => setRegId(e.target.value)} style={{ maxWidth: 420 }} aria-label="Regulation">
          <option value="">Select a regulation…</option>
          {(regs.data ?? []).map((r) => <option key={r.id} value={r.id}>{r.code} – {r.name} ({r.program?.code}, from {r.effectiveFrom})</option>)}
        </select>
      </div>
      <Alert>{error || reg.error}</Alert>
      {reg.data && (
        <>
          {canEdit && (
            <form className="toolbar" onSubmit={add}>
              <label className="inline">Semester <input type="number" min="1" max="14" value={form.semester} onChange={(e) => setForm({ ...form, semester: e.target.value })} style={{ width: 70 }} /></label>
              <select value={form.courseId} onChange={(e) => setForm({ ...form, courseId: e.target.value })} required aria-label="Course" style={{ maxWidth: 320 }}>
                <option value="">Course…</option>
                {(courses.data ?? []).map((c) => <option key={c.id} value={c.id}>{c.code} – {c.title}</option>)}
              </select>
              <select value={form.category} onChange={(e) => setForm({ ...form, category: e.target.value })} aria-label="Category" style={{ maxWidth: 140 }}>
                <option>CORE</option><option>ELECTIVE</option>
              </select>
              <button className="primary">Add course</button>
            </form>
          )}
          <table>
            <thead><tr><th>Semester</th><th>Course</th><th>Credits</th><th>Category</th></tr></thead>
            <tbody>
              {Object.entries(bySem).flatMap(([sem, list]) => list.map((c, i) => (
                <tr key={c.id}><td>{i === 0 ? sem : ''}</td><td>{c.courseCode} {c.courseTitle}</td><td>{c.credits}</td><td>{c.category}</td></tr>
              )))}
              {reg.data.courses.length === 0 && <tr><td colSpan={4} className="muted">No courses in this curriculum yet.</td></tr>}
            </tbody>
          </table>
        </>
      )}
    </>
  )
}
