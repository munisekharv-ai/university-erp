import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, Tabs, TextPrompt, useAction, useApi } from '../components/ui'

const CATEGORIES = [['ACADEMIC', 'Academic (goes to your HOD)'], ['EXAMINATION', 'Examination (Controller of Examinations)'], ['FEES', 'Fees (Finance)'],
  ['HOSTEL', 'Hostel (Campus services)'], ['HARASSMENT', 'Harassment (Grievance cell only, confidential)'], ['OTHER', 'Other (Grievance cell)']]

// M15 Student Support and Grievances.
export default function Support() {
  const { hasRole } = useAuth()
  const student = hasRole('STUDENT')
  const handler = hasRole('HOD', 'COE', 'FINANCE', 'CAMPUS', 'GRIEVANCE', 'ADMIN', 'AUDITOR')
  const counsellor = hasRole('COUNSELLOR')
  const [tab, setTab] = useState(student ? 'mine' : handler ? 'queue' : 'sessions')
  return (
    <>
      <h2>Student support</h2>
      <Tabs value={tab} onChange={setTab} tabs={[
        student && ['mine', 'My grievances'],
        student && ['counselling', 'Counselling'],
        handler && ['queue', 'Grievances'],
        counsellor && ['sessions', 'My counselling sessions'],
      ]} />
      {tab === 'mine' && <MyGrievances />}
      {tab === 'counselling' && <StudentCounselling />}
      {tab === 'queue' && <GrievanceQueue />}
      {tab === 'sessions' && <CounsellorSessions />}
    </>
  )
}

function GrievanceTable({ rows, actions, empty, showStudent }) {
  return (
    <table>
      <thead><tr><th>Grievance</th>{showStudent && <th>Student</th>}<th>Category</th><th>Subject</th><th>With</th><th>Due</th><th>Status</th><th /></tr></thead>
      <tbody>
        {rows.map((g) => (
          <tr key={g.id}><td>{g.grievanceNo}</td>{showStudent && <td>{g.rollNo}</td>}
            <td>{g.category}{g.confidential && <span className="muted"> (confidential)</span>}</td>
            <td>{g.subject}{g.invoiceNo && <div className="muted">Invoice {g.invoiceNo}</div>}</td>
            <td>{g.handledByName ?? g.handlerRole}</td><td>{g.dueOn}</td>
            <td><StatusBadge value={g.status} />
              {g.resolution && <div className="muted">Resolution: {g.resolution}</div>}
              {g.appealReason && <div className="muted">Appeal: {g.appealReason}</div>}
              {g.finalDecision && <div><strong>Final decision:</strong> {g.finalDecision}</div>}</td>
            <td>{actions(g)}</td></tr>
        ))}
        {rows.length === 0 && <tr><td colSpan={8} className="muted">{empty}</td></tr>}
      </tbody>
    </table>
  )
}

function MyGrievances() {
  const list = useApi('/support/grievances/mine')
  const [modal, setModal] = useState(null)
  const act = useAction()
  const accept = (g) => act.run(() => api(`/support/grievances/${g.id}/accept`, { method: 'POST' }), () => { list.reload(); return `${g.grievanceNo} closed.` })
  const text = (g, what, label) => setModal({ kind: 'text', g, what, label })
  return (
    <>
      <div className="toolbar"><span className="spacer" /><button className="primary" onClick={() => setModal({ kind: 'new' })}>Raise a grievance</button></div>
      <Alert>{act.error || list.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <GrievanceTable rows={list.data ?? []} empty="You have not raised any grievances."
        actions={(g) => (
          <>
            {g.status === 'RESOLVED' && <><button className="link" onClick={() => accept(g)}>Accept</button>{' '}<button className="link" onClick={() => text(g, 'appeal', 'Why the resolution is not enough')}>Appeal</button></>}
            {(g.status === 'SUBMITTED' || g.status === 'IN_REVIEW') && <button className="link" onClick={() => text(g, 'withdraw', 'Reason')}>Withdraw</button>}
          </>
        )} />
      {modal?.kind === 'new' && <NewGrievance onClose={() => setModal(null)} onSaved={(g) => { setModal(null); list.reload(); act.setNotice(`${g.grievanceNo} sent to ${g.handlerRole}. A response is due by ${g.dueOn}.`) }} />}
      {modal?.kind === 'text' && <TextPrompt title={`${modal.what === 'appeal' ? 'Appeal' : 'Withdraw'} ${modal.g.grievanceNo}`} label={modal.label} onClose={() => setModal(null)}
        onSubmit={async (t) => { await api(`/support/grievances/${modal.g.id}/${modal.what}`, { method: 'POST', body: { text: t } }); setModal(null); list.reload() }} />}
    </>
  )
}

function NewGrievance({ onClose, onSaved }) {
  const invoices = useApi('/finance/invoices/me')
  const [form, setForm] = useState({ category: 'ACADEMIC', subject: '', details: '', invoiceId: '' })
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const submit = async (e) => {
    e.preventDefault()
    const body = { ...form, invoiceId: form.category === 'FEES' && form.invoiceId ? Number(form.invoiceId) : null }
    try { onSaved(await api('/support/grievances', { method: 'POST', body })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="Raise a grievance" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>About *<select value={form.category} onChange={set('category')}>{CATEGORIES.map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select></label>
        {form.category === 'HARASSMENT' && <Alert kind="info">Only the grievance cell will see this complaint. Administrators and auditors cannot open it.</Alert>}
        {form.category === 'FEES' && <label>Invoice<select value={form.invoiceId} onChange={set('invoiceId')}>
          <option value="">None</option>{(invoices.data ?? []).map((i) => <option key={i.id} value={i.id}>{i.invoiceNo} ({i.purpose}, {i.status})</option>)}
        </select></label>}
        <label>Subject *<input value={form.subject} onChange={set('subject')} required /></label>
        <label>Details *<textarea rows={5} value={form.details} onChange={set('details')} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Submit</button></div>
      </form>
    </Modal>
  )
}

function GrievanceQueue() {
  const { hasRole, user } = useAuth()
  const [status, setStatus] = useState('')
  const list = useApi(`/support/grievances${status ? `?status=${status}` : ''}`)
  const [modal, setModal] = useState(null)
  const act = useAction()
  const handles = !hasRole('ADMIN', 'AUDITOR') || hasRole('HOD', 'COE', 'FINANCE', 'CAMPUS', 'GRIEVANCE')
  const take = (g) => act.run(() => api(`/support/grievances/${g.id}/take`, { method: 'POST' }), () => list.reload())
  return (
    <>
      <div className="toolbar">
        <select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status" style={{ maxWidth: 180 }}>
          <option value="">All</option><option>SUBMITTED</option><option value="IN_REVIEW">In review</option><option>RESOLVED</option><option>ESCALATED</option><option>DECIDED</option><option>CLOSED</option>
        </select>
        {hasRole('ADMIN', 'AUDITOR') && !hasRole('GRIEVANCE') && <span className="muted">Confidential complaints are visible only to the grievance cell.</span>}
      </div>
      <Alert>{act.error || list.error}</Alert>
      <GrievanceTable rows={list.data ?? []} showStudent empty="No grievances for you."
        actions={(g) => handles && (
          <>
            {g.status === 'SUBMITTED' && <button className="link" onClick={() => take(g)}>Take</button>}
            {g.status === 'IN_REVIEW' && g.handledByName === user.fullName && <button className="link" onClick={() => setModal({ g, what: 'resolve', label: 'Resolution' })}>Resolve</button>}
            {g.status === 'ESCALATED' && hasRole('GRIEVANCE') && g.handledByName !== user.fullName && <button className="link" onClick={() => setModal({ g, what: 'decide', label: 'Final decision' })}>Decide appeal</button>}
          </>
        )} />
      {modal && <TextPrompt title={`${modal.what === 'decide' ? 'Decide appeal on' : 'Resolve'} ${modal.g.grievanceNo}`} label={modal.label} onClose={() => setModal(null)}
        onSubmit={async (t) => { await api(`/support/grievances/${modal.g.id}/${modal.what}`, { method: 'POST', body: { text: t } }); setModal(null); list.reload() }} />}
    </>
  )
}

function StudentCounselling() {
  const slots = useApi('/support/counselling/slots')
  const mine = useApi('/support/counselling/appointments/mine')
  const [book, setBook] = useState(null)
  const act = useAction()
  const refresh = () => { slots.reload(); mine.reload() }
  const cancel = (a) => act.run(() => api(`/support/counselling/appointments/${a.id}/cancel`, { method: 'POST' }), refresh)
  return (
    <>
      <Alert>{act.error || slots.error || mine.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <h3>My appointments</h3>
      <table><thead><tr><th>When</th><th>Counsellor</th><th>Mode</th><th>Status</th><th /></tr></thead>
        <tbody>
          {(mine.data ?? []).map((a) => <tr key={a.id}><td>{a.startsAt.replace('T', ' ')} ({a.minutes} min)</td><td>{a.counsellorName}</td><td>{a.mode}</td><td><StatusBadge value={a.status} /></td>
            <td>{a.status === 'BOOKED' && <button className="link" onClick={() => cancel(a)}>Cancel</button>}</td></tr>)}
          {mine.data?.length === 0 && <tr><td colSpan={5} className="muted">No appointments.</td></tr>}
        </tbody></table>
      <h3>Open slots</h3>
      <p className="muted">What you discuss stays between you and the counsellor.</p>
      <table><thead><tr><th>When</th><th>Counsellor</th><th>Mode</th><th /></tr></thead>
        <tbody>
          {(slots.data ?? []).map((s) => <tr key={s.id}><td>{s.startsAt.replace('T', ' ')} ({s.minutes} min)</td><td>{s.counsellorName}</td><td>{s.mode}</td>
            <td><button className="link" onClick={() => setBook(s)}>Book</button></td></tr>)}
          {slots.data?.length === 0 && <tr><td colSpan={4} className="muted">No open slots right now.</td></tr>}
        </tbody></table>
      {book && <TextPrompt title={`Book ${book.startsAt.replace('T', ' ')} with ${book.counsellorName}`} label="What you would like to talk about (optional)" required={false}
        onClose={() => setBook(null)}
        onSubmit={async (concern) => { await api('/support/counselling/appointments', { method: 'POST', body: { slotId: book.id, concern: concern || null } }); setBook(null); refresh(); act.setNotice('Appointment booked.') }} />}
    </>
  )
}

function CounsellorSessions() {
  const mine = useApi('/support/counselling/appointments/mine')
  const [modal, setModal] = useState(null)
  const act = useAction()
  const viewNote = (a) => act.run(() => api(`/support/counselling/appointments/${a.id}/note`), (n) => setModal({ kind: 'note', a, n }))
  return (
    <>
      <div className="toolbar"><span className="spacer" /><button className="primary" onClick={() => setModal({ kind: 'slot' })}>Offer a slot</button></div>
      <Alert>{act.error || mine.error}</Alert>
      <table><thead><tr><th>When</th><th>Student</th><th>Concern</th><th>Status</th><th /></tr></thead>
        <tbody>
          {(mine.data ?? []).map((a) => <tr key={a.id}><td>{a.startsAt.replace('T', ' ')} ({a.minutes} min, {a.mode.toLowerCase().replace('_', ' ')})</td><td>{a.studentId}</td><td>{a.concern ?? '–'}</td><td><StatusBadge value={a.status} /></td>
            <td>{a.status === 'BOOKED' && <button className="link" onClick={() => setModal({ kind: 'complete', a })}>Close session</button>}
              {a.hasNote && <button className="link" onClick={() => viewNote(a)}>My note</button>}</td></tr>)}
          {mine.data?.length === 0 && <tr><td colSpan={5} className="muted">No sessions booked.</td></tr>}
        </tbody></table>
      {modal?.kind === 'slot' && <NewSlot onClose={() => setModal(null)} onSaved={() => { setModal(null); act.setNotice('Slot offered.') }} />}
      {modal?.kind === 'complete' && <CloseSession appt={modal.a} onClose={() => setModal(null)} onSaved={() => { setModal(null); mine.reload() }} />}
      {modal?.kind === 'note' && <Modal title="Session note (only you can read this)" onClose={() => setModal(null)}><p style={{ whiteSpace: 'pre-wrap' }}>{modal.n.note}</p></Modal>}
      <Alert kind="success">{act.notice}</Alert>
    </>
  )
}

function NewSlot({ onClose, onSaved }) {
  const [form, setForm] = useState({ day: '', time: '10:00', minutes: 45, mode: 'IN_PERSON' })
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const submit = async (e) => {
    e.preventDefault()
    try { onSaved(await api('/support/counselling/slots', { method: 'POST', body: { startsAt: `${form.day}T${form.time}`, minutes: Number(form.minutes), mode: form.mode } })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="Offer a counselling slot" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Day *<input type="date" value={form.day} onChange={set('day')} required /></label>
        <label>Time *<input type="time" value={form.time} onChange={set('time')} required /></label>
        <label>Minutes *<input type="number" min="15" max="120" value={form.minutes} onChange={set('minutes')} required /></label>
        <label>Mode *<select value={form.mode} onChange={set('mode')}><option value="IN_PERSON">In person</option><option value="ONLINE">Online</option></select></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Offer</button></div>
      </form>
    </Modal>
  )
}

function CloseSession({ appt, onClose, onSaved }) {
  const [outcome, setOutcome] = useState('COMPLETED')
  const [note, setNote] = useState('')
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { onSaved(await api(`/support/counselling/appointments/${appt.id}/complete`, { method: 'POST', body: { outcome, note: note || null } })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="Close session" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Outcome *<select value={outcome} onChange={(e) => setOutcome(e.target.value)}><option value="COMPLETED">Completed</option><option value="NO_SHOW">Student did not come</option></select></label>
        <label>Private note<textarea rows={5} value={note} onChange={(e) => setNote(e.target.value)} /></label>
        <Alert kind="info">Only you can read this note. It is not shown to the student, administrators or auditors.</Alert>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Save</button></div>
      </form>
    </Modal>
  )
}
