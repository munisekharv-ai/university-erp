import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api } from '../api'
import { Alert, Modal, StatusBadge, fmtDate, useApi } from '../components/ui'

// M08 Examinations and Digital Evaluation: exam setup, scanning, segmentation, assignment, approval, release.
export default function Examinations() {
  const { examId } = useParams()
  return examId ? <ExamDetail id={examId} /> : <ExamList />
}

function ExamList() {
  const exams = useApi('/exams')
  const [creating, setCreating] = useState(false)
  return (
    <>
      <h2>Examinations</h2>
      <div className="toolbar"><span className="spacer" /><button className="primary" onClick={() => setCreating(true)}>New exam</button></div>
      <Alert>{exams.error}</Alert>
      <table>
        <thead><tr><th>Code</th><th>Name</th><th>Course</th><th>Year</th><th>Date</th><th>Approved / registered</th><th>Status</th></tr></thead>
        <tbody>
          {(exams.data ?? []).map((e) => (
            <tr key={e.id}>
              <td><Link to={`/exams/${e.id}`}>{e.code}</Link></td><td>{e.name}</td><td>{e.courseCode} {e.courseTitle}</td>
              <td>{e.academicYear}</td><td>{e.examDate ?? ''}</td><td>{e.approved} / {e.registered}</td><td><StatusBadge value={e.status} /></td>
            </tr>
          ))}
          {exams.data?.length === 0 && <tr><td colSpan={7} className="muted">No exams yet.</td></tr>}
        </tbody>
      </table>
      {creating && <ExamForm onClose={() => setCreating(false)} onSaved={() => { setCreating(false); exams.reload() }} />}
    </>
  )
}

function ExamForm({ onClose, onSaved }) {
  const courses = useApi('/master/courses?activeOnly=true')
  const years = useApi('/master/academic-years?activeOnly=true')
  const [form, setForm] = useState({ code: '', name: '', courseId: '', academicYearId: '', examType: 'END_SEMESTER', examDate: '' })
  const [parts, setParts] = useState([{ partCode: 'Q1', maxMarks: 20 }])
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const setPart = (i, k, v) => setParts(parts.map((p, j) => (j === i ? { ...p, [k]: v } : p)))
  const total = parts.reduce((s, p) => s + Number(p.maxMarks || 0), 0)
  const submit = async (e) => {
    e.preventDefault()
    try {
      await api('/exams', { method: 'POST', body: { ...form, courseId: Number(form.courseId), academicYearId: Number(form.academicYearId), examDate: form.examDate || null, parts: parts.map((p) => ({ ...p, maxMarks: Number(p.maxMarks) })) } })
      onSaved()
    } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="New exam" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Code *<input value={form.code} onChange={set('code')} required /></label>
        <label>Name *<input value={form.name} onChange={set('name')} required /></label>
        <label>Course *<select value={form.courseId} onChange={set('courseId')} required>
          <option value="">Select…</option>
          {(courses.data ?? []).map((c) => <option key={c.id} value={c.id}>{c.code} – {c.title}</option>)}
        </select></label>
        <label>Academic year *<select value={form.academicYearId} onChange={set('academicYearId')} required>
          <option value="">Select…</option>
          {(years.data ?? []).map((y) => <option key={y.id} value={y.id}>{y.code}</option>)}
        </select></label>
        <label>Type<select value={form.examType} onChange={set('examType')}>
          {['END_SEMESTER', 'MID_SEMESTER', 'SUPPLEMENTARY'].map((t) => <option key={t}>{t}</option>)}
        </select></label>
        <label>Exam date<input type="date" value={form.examDate} onChange={set('examDate')} /></label>
        <fieldset>
          <legend>Question parts (total {total} marks)</legend>
          {parts.map((p, i) => (
            <div key={i} className="step-row">
              <span>{i + 1}.</span>
              <input placeholder="Part code, e.g. Q1a" value={p.partCode} onChange={(e) => setPart(i, 'partCode', e.target.value)} required />
              <input type="number" min="0.5" step="0.5" placeholder="Max marks" value={p.maxMarks} onChange={(e) => setPart(i, 'maxMarks', e.target.value)} required />
              <span />
              {parts.length > 1 && <button type="button" className="link danger" onClick={() => setParts(parts.filter((_, j) => j !== i))}>Remove</button>}
            </div>
          ))}
          <button type="button" className="link" onClick={() => setParts([...parts, { partCode: `Q${parts.length + 1}`, maxMarks: 10 }])}>+ Add part</button>
        </fieldset>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Create</button></div>
      </form>
    </Modal>
  )
}

function ExamDetail({ id }) {
  const exam = useApi(`/exams/${id}`)
  const regs = useApi(`/exams/${id}/registrations`)
  const releases = useApi(`/exams/${id}/releases`)
  const [modal, setModal] = useState(null)
  const [selected, setSelected] = useState([])
  const [error, setError] = useState(null)
  const [notice, setNotice] = useState(null)
  const reload = () => { exam.reload(); regs.reload(); releases.reload(); setSelected([]) }
  const run = async (fn, msg) => {
    setError(null); setNotice(null)
    try { await fn(); setNotice(msg); reload() } catch (err) { setError(err.message) }
  }
  const e = exam.data
  if (!e) return <Alert>{exam.error}</Alert>
  const rows = regs.data ?? []
  const toggle = (sid) => setSelected(selected.includes(sid) ? selected.filter((x) => x !== sid) : [...selected, sid])

  return (
    <>
      <p><Link to="/exams">← Examinations</Link></p>
      <h2>{e.code} · {e.name} <StatusBadge value={e.status} /></h2>
      <p className="muted">{e.courseCode} {e.courseTitle} · {e.academicYear} · {e.examType}{e.examDate && ` · ${e.examDate}`} · Parts: {e.parts.map((p) => `${p.partCode} (${p.maxMarks})`).join(', ')}</p>
      <Alert>{error}</Alert>
      <Alert kind="success">{notice}</Alert>
      <div className="toolbar">
        <button onClick={() => setModal({ kind: 'register' })}>Register students</button>
        <button disabled={!selected.length} onClick={() => setModal({ kind: 'assign' })}>Assign evaluator ({selected.length})</button>
        <span className="spacer" />
        <button className="primary" onClick={() => setModal({ kind: 'release' })}>Release awards</button>
      </div>
      <table>
        <thead><tr><th /><th>Hall ticket</th><th>Student</th><th>Script</th><th>Evaluator</th><th>Approved</th><th>Status</th><th /></tr></thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.id}>
              <td>{r.scriptId && ['SEGMENTED', 'ASSIGNED'].includes(r.scriptStatus) && <input type="checkbox" checked={selected.includes(r.scriptId)} onChange={() => toggle(r.scriptId)} />}</td>
              <td>{r.hallTicketNo}</td><td>{r.studentUid} {r.studentName}</td><td>{r.barcode ?? '–'}</td><td>{r.evaluator ?? '–'}</td>
              <td>{r.approvedVersion ? `v${r.approvedVersion} · ${r.approvedTotal}` : '–'}</td>
              <td><StatusBadge value={r.scriptStatus ?? 'NOT_SCANNED'} /></td>
              <td className="nowrap">
                {!r.scriptId && <button className="link" onClick={() => setModal({ kind: 'scan', reg: r })}>Scan</button>}
                {['SCANNED', 'SEGMENTED'].includes(r.scriptStatus) && <button className="link" onClick={() => setModal({ kind: 'segment', reg: r })}>Segment</button>}
                {r.scriptId && <button className="link" onClick={() => setModal({ kind: 'script', reg: r })}>Open</button>}
              </td>
            </tr>
          ))}
          {rows.length === 0 && <tr><td colSpan={8} className="muted">No students registered.</td></tr>}
        </tbody>
      </table>

      <h3 style={{ marginTop: 24 }}>Award releases</h3>
      <table>
        <thead><tr><th>No.</th><th>Students</th><th>Released by</th><th>When</th><th>Reason</th></tr></thead>
        <tbody>
          {(releases.data ?? []).map((r) => <tr key={r.id}><td>{r.releaseNo}</td><td>{r.students}</td><td>{r.releasedBy}</td><td>{fmtDate(r.releasedAt)}</td><td>{r.reason}</td></tr>)}
          {releases.data?.length === 0 && <tr><td colSpan={5} className="muted">Not released yet.</td></tr>}
        </tbody>
      </table>

      {modal?.kind === 'register' && <RegisterForm examId={id} onClose={() => setModal(null)} onSaved={() => { setModal(null); reload() }} />}
      {modal?.kind === 'scan' && <ScanForm examId={id} reg={modal.reg} onClose={() => setModal(null)} onSaved={() => { setModal(null); reload() }} />}
      {modal?.kind === 'segment' && <SegmentForm exam={e} reg={modal.reg} onClose={() => setModal(null)} onSaved={() => { setModal(null); reload() }} />}
      {modal?.kind === 'assign' && <AssignForm scriptIds={selected} onClose={() => setModal(null)} onSaved={() => { setModal(null); reload() }} />}
      {modal?.kind === 'script' && <ScriptReview scriptId={modal.reg.scriptId} onClose={() => setModal(null)} onChanged={() => { setModal(null); reload() }} />}
      {modal?.kind === 'release' && (
        <ReasonModal title="Release awards to Results" label="Reason (optional)" action="Release"
          onClose={() => setModal(null)}
          onSubmit={(reason) => run(() => api(`/exams/${id}/release`, { method: 'POST', body: { reason } }), 'Awards released. Results are being generated.').then(() => setModal(null))} />
      )}
    </>
  )
}

function RegisterForm({ examId, onClose, onSaved }) {
  const students = useApi('/exams/people/students')
  const [ids, setIds] = useState([])
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { await api(`/exams/${examId}/registrations`, { method: 'POST', body: { studentIds: ids } }); onSaved() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="Register students" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <div className="role-grid">
          {(students.data ?? []).map((s) => (
            <label key={s.id} className="inline"><input type="checkbox" checked={ids.includes(s.id)} onChange={() => setIds(ids.includes(s.id) ? ids.filter((x) => x !== s.id) : [...ids, s.id])} /> {s.uniqueId ?? s.username} {s.fullName}</label>
          ))}
        </div>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary" disabled={!ids.length}>Register {ids.length}</button></div>
      </form>
    </Modal>
  )
}

function ScanForm({ examId, reg, onClose, onSaved }) {
  const [form, setForm] = useState({ barcode: '', pageCount: 8 })
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { await api(`/exams/${examId}/scripts`, { method: 'POST', body: { registrationId: reg.id, barcode: form.barcode, pageCount: Number(form.pageCount) } }); onSaved() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Record scanned script · ${reg.hallTicketNo}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Barcode *<input value={form.barcode} onChange={(e) => setForm({ ...form, barcode: e.target.value })} required /></label>
        <label>Pages *<input type="number" min="1" value={form.pageCount} onChange={(e) => setForm({ ...form, pageCount: e.target.value })} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Save</button></div>
      </form>
    </Modal>
  )
}

function SegmentForm({ exam, reg, onClose, onSaved }) {
  const script = useApi(`/exams/scripts/${reg.scriptId}`)
  const pages = script.data?.pageCount ?? 1
  const [segs, setSegs] = useState(null)
  const [error, setError] = useState(null)
  // Default split: spread pages evenly across parts in order.
  const current = segs ?? exam.parts.map((p, i) => {
    const per = Math.max(1, Math.floor(pages / exam.parts.length))
    const from = Math.min(pages, i * per + 1)
    return { questionPartId: p.id, pageFrom: from, pageTo: i === exam.parts.length - 1 ? pages : Math.min(pages, from + per - 1) }
  })
  const setSeg = (i, k, v) => setSegs(current.map((s, j) => (j === i ? { ...s, [k]: Number(v) } : s)))
  const submit = async (e) => {
    e.preventDefault()
    try { await api(`/exams/scripts/${reg.scriptId}/segments`, { method: 'PUT', body: { segments: current } }); onSaved() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Segment script ${reg.barcode} (${pages} pages)`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <table>
          <thead><tr><th>Part</th><th>From page</th><th>To page</th></tr></thead>
          <tbody>
            {exam.parts.map((p, i) => (
              <tr key={p.id}><td>{p.partCode}</td>
                <td><input type="number" min="1" max={pages} value={current[i].pageFrom} onChange={(e) => setSeg(i, 'pageFrom', e.target.value)} /></td>
                <td><input type="number" min="1" max={pages} value={current[i].pageTo} onChange={(e) => setSeg(i, 'pageTo', e.target.value)} /></td></tr>
            ))}
          </tbody>
        </table>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary" disabled={!script.data}>Save segments</button></div>
      </form>
    </Modal>
  )
}

function AssignForm({ scriptIds, onClose, onSaved }) {
  const evaluators = useApi('/exams/people/evaluators')
  const [evaluator, setEvaluator] = useState('')
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { await api('/exams/scripts/assign', { method: 'POST', body: { scriptIds, evaluator } }); onSaved() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Assign ${scriptIds.length} script(s)`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Evaluator *<select value={evaluator} onChange={(e) => setEvaluator(e.target.value)} required>
          <option value="">Select…</option>
          {(evaluators.data ?? []).map((u) => <option key={u.id} value={u.username}>{u.fullName} ({u.username})</option>)}
        </select></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Assign</button></div>
      </form>
    </Modal>
  )
}

function ScriptReview({ scriptId, onClose, onChanged }) {
  const s = useApi(`/exams/scripts/${scriptId}`)
  const [reason, setReason] = useState('')
  const [error, setError] = useState(null)
  const act = async (path) => {
    try { await api(`/exams/scripts/${scriptId}/${path}`, { method: 'POST', body: { reason } }); onChanged() } catch (err) { setError(err.message) }
  }
  const d = s.data
  return (
    <Modal title={`Script ${d?.barcode ?? ''} · ${d?.hallTicketNo ?? ''}`} onClose={onClose}>
      {d && (
        <>
          <p><StatusBadge value={d.status} /> Evaluator: {d.evaluator ?? '–'}</p>
          <SegmentTable segments={d.segments} />
          <h4>Approved versions</h4>
          <ol className="history">
            {d.approvals.map((a) => <li key={a.id}><strong>v{a.version}</strong> · {a.totalMarks}/{a.maxMarks} by {a.approvedBy} · {fmtDate(a.approvedAt)}{a.reason && <div className="muted">“{a.reason}”</div>}</li>)}
            {d.approvals.length === 0 && <li className="muted">Not approved yet.</li>}
          </ol>
          <div className="form">
            <Alert>{error}</Alert>
            {(d.status === 'EVALUATED' || d.status === 'APPROVED') && (
              <label>{d.status === 'APPROVED' ? 'Revaluation reason (required)' : 'Comment'}<input value={reason} onChange={(e) => setReason(e.target.value)} /></label>
            )}
            <div className="form-actions">
              {d.status === 'APPROVED' && <button className="danger" onClick={() => act('reopen')}>Reopen for revaluation</button>}
              {d.status === 'EVALUATED' && <button className="primary" onClick={() => act('approve')}>Approve marks</button>}
            </div>
          </div>
        </>
      )}
    </Modal>
  )
}

export function SegmentTable({ segments }) {
  const total = segments.reduce((t, g) => t + Number(g.marks ?? 0), 0)
  const max = segments.reduce((t, g) => t + Number(g.maxMarks), 0)
  return (
    <table>
      <thead><tr><th>Part</th><th>Pages</th><th>Segment</th><th>Marks</th></tr></thead>
      <tbody>
        {segments.map((g) => <tr key={g.id}><td>{g.partCode}</td><td>{g.pageFrom}–{g.pageTo}</td><td className="muted">#{g.id} {g.imageRef}</td><td>{g.marks ?? '–'} / {g.maxMarks}</td></tr>)}
        <tr><td colSpan={3}><strong>Total</strong></td><td><strong>{total} / {max}</strong></td></tr>
      </tbody>
    </table>
  )
}

export function ReasonModal({ title, label, action, onClose, onSubmit }) {
  const [reason, setReason] = useState('')
  return (
    <Modal title={title} onClose={onClose}>
      <form className="form" onSubmit={(e) => { e.preventDefault(); onSubmit(reason) }}>
        <label>{label}<input value={reason} onChange={(e) => setReason(e.target.value)} /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">{action}</button></div>
      </form>
    </Modal>
  )
}
