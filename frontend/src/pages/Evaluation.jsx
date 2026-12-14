import { useState } from 'react'
import { api } from '../api'
import { Alert, Modal, StatusBadge, useApi } from '../components/ui'

// Evaluator workspace: scripts assigned to me, marked question part by question part.
export default function Evaluation() {
  const scripts = useApi('/exams/scripts/mine')
  const [open, setOpen] = useState(null)
  return (
    <>
      <h2>My evaluation</h2>
      <Alert>{scripts.error}</Alert>
      <table>
        <thead><tr><th>Exam</th><th>Script</th><th>Hall ticket</th><th>Status</th></tr></thead>
        <tbody>
          {(scripts.data ?? []).map((s) => (
            <tr key={s.id} className="clickable" onClick={() => setOpen(s.id)}>
              <td>{s.examCode} {s.examName}</td><td>{s.barcode}</td><td>{s.hallTicketNo}</td><td><StatusBadge value={s.status} /></td>
            </tr>
          ))}
          {scripts.data?.length === 0 && <tr><td colSpan={4} className="muted">No scripts waiting for you.</td></tr>}
        </tbody>
      </table>
      {open && <MarkSheet scriptId={open} onClose={() => setOpen(null)} onSaved={() => { setOpen(null); scripts.reload() }} />}
    </>
  )
}

function MarkSheet({ scriptId, onClose, onSaved }) {
  const script = useApi(`/exams/scripts/${scriptId}`)
  const [marks, setMarks] = useState({})
  const [error, setError] = useState(null)
  const d = script.data
  const value = (g) => marks[g.id] ?? g.marks ?? ''
  const total = (d?.segments ?? []).reduce((t, g) => t + Number(value(g) || 0), 0)
  const submit = async (e) => {
    e.preventDefault()
    const body = d.segments.filter((g) => value(g) !== '').map((g) => ({ segmentId: g.id, marks: Number(value(g)) }))
    try { await api(`/exams/scripts/${scriptId}/marks`, { method: 'PUT', body: { marks: body } }); onSaved() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Script ${d?.barcode ?? ''}`} onClose={onClose}>
      {d && (
        <form className="form" onSubmit={submit}>
          <Alert>{error}</Alert>
          <table>
            <thead><tr><th>Part</th><th>Answer pages</th><th>Marks</th><th>Max</th></tr></thead>
            <tbody>
              {d.segments.map((g) => (
                <tr key={g.id}>
                  <td>{g.partCode}</td><td>{g.pageFrom}–{g.pageTo} <span className="muted">{g.imageRef}</span></td>
                  <td><input type="number" min="0" max={g.maxMarks} step="0.5" value={value(g)} onChange={(e) => setMarks({ ...marks, [g.id]: e.target.value })} /></td>
                  <td>{g.maxMarks}</td>
                </tr>
              ))}
              <tr><td colSpan={2}><strong>Total</strong></td><td colSpan={2}><strong>{total}</strong></td></tr>
            </tbody>
          </table>
          <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Save marks</button></div>
        </form>
      )}
    </Modal>
  )
}
