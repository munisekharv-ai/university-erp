import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, Tabs, TextPrompt, fmtDate, today, useAction, useApi } from '../components/ui'
import { SimpleForm } from './Procurement'

const CATEGORIES = ['ELECTRICAL', 'PLUMBING', 'CARPENTRY', 'HOUSEKEEPING', 'IT', 'HOSTEL', 'OTHER']

// M14 Campus Services: service requests and facility bookings.
export default function Campus() {
  const { hasRole } = useAuth()
  const desk = hasRole('ADMIN', 'CAMPUS')
  const [tab, setTab] = useState(desk ? 'queue' : 'mine')
  return (
    <>
      <h2>Campus services</h2>
      <Tabs value={tab} onChange={setTab} tabs={[
        desk && ['queue', 'All requests'],
        desk && ['assigned', 'Assigned to me'],
        ['mine', 'My requests'],
        ['facilities', 'Facility bookings'],
      ]} />
      {tab === 'queue' && <Queue />}
      {tab === 'assigned' && <Assigned />}
      {tab === 'mine' && <MyRequests />}
      {tab === 'facilities' && <Facilities desk={desk} />}
    </>
  )
}

function RequestTable({ rows, actions, empty }) {
  return (
    <table>
      <thead><tr><th>Request</th><th>Category</th><th>Where</th><th>Problem</th><th>Asset</th><th>Assigned to</th><th>Due</th><th>Status</th><th /></tr></thead>
      <tbody>
        {rows.map((r) => (
          <tr key={r.id}><td>{r.requestNo}</td><td>{r.category} <span className="muted">{r.priority}</span></td><td>{r.location}</td><td>{r.description}</td>
            <td>{r.assetTag ?? '–'}</td><td>{r.assignedToName ?? '–'}</td><td>{fmtDate(r.dueAt)}</td>
            <td>{r.overdue ? <StatusBadge value="OVERDUE" /> : <StatusBadge value={r.status} />}{r.resolution && <div className="muted">{r.resolution}</div>}</td>
            <td>{actions(r)}</td></tr>
        ))}
        {rows.length === 0 && <tr><td colSpan={9} className="muted">{empty}</td></tr>}
      </tbody>
    </table>
  )
}

function Queue() {
  const [status, setStatus] = useState('')
  const [overdue, setOverdue] = useState(false)
  const list = useApi(`/campus/requests?overdue=${overdue}${status ? `&status=${status}` : ''}`)
  const [assign, setAssign] = useState(null)
  return (
    <>
      <div className="toolbar">
        <select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status" style={{ maxWidth: 180 }}>
          <option value="">All</option><option>OPEN</option><option>ASSIGNED</option><option>RESOLVED</option><option>CLOSED</option><option>CANCELLED</option>
        </select>
        <label className="inline"><input type="checkbox" checked={overdue} onChange={(e) => setOverdue(e.target.checked)} /> Overdue only</label>
      </div>
      <Alert>{list.error}</Alert>
      <RequestTable rows={list.data ?? []} empty="No service requests."
        actions={(r) => (r.status === 'OPEN' || r.status === 'ASSIGNED') && <button className="link" onClick={() => setAssign(r)}>{r.assignedTo ? 'Reassign' : 'Assign'}</button>} />
      {assign && <Assign request={assign} onClose={() => setAssign(null)} onSaved={() => { setAssign(null); list.reload() }} />}
    </>
  )
}

function Assign({ request, onClose, onSaved }) {
  const staff = useApi('/campus/staff')
  const [who, setWho] = useState('')
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { onSaved(await api(`/campus/requests/${request.id}/assign`, { method: 'POST', body: { assigneeId: Number(who) } })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Assign ${request.requestNo}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error || staff.error}</Alert>
        <p>{request.category} at {request.location}: {request.description}</p>
        <label>Campus staff *<select value={who} onChange={(e) => setWho(e.target.value)} required>
          <option value="">Select…</option>
          {(staff.data ?? []).map((s) => <option key={s.id} value={s.id}>{s.fullName} ({s.openRequests} open)</option>)}
        </select></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Assign</button></div>
      </form>
    </Modal>
  )
}

function Assigned() {
  const list = useApi('/campus/requests/assigned')
  const [resolve, setResolve] = useState(null)
  return (
    <>
      <Alert>{list.error}</Alert>
      <RequestTable rows={list.data ?? []} empty="Nothing assigned to you."
        actions={(r) => <button className="link" onClick={() => setResolve(r)}>Resolve</button>} />
      {resolve && <TextPrompt title={`Resolve ${resolve.requestNo}`} label="What was done" onClose={() => setResolve(null)}
        onSubmit={async (resolution) => { await api(`/campus/requests/${resolve.id}/resolve`, { method: 'POST', body: { resolution } }); setResolve(null); list.reload() }} />}
    </>
  )
}

function MyRequests() {
  const list = useApi('/campus/requests/mine')
  const [modal, setModal] = useState(null)
  const act = useAction()
  const confirm = (r) => act.run(() => api(`/campus/requests/${r.id}/confirm`, { method: 'POST' }), () => { list.reload(); return `${r.requestNo} closed. Thank you.` })
  return (
    <>
      <div className="toolbar"><span className="spacer" /><button className="primary" onClick={() => setModal({ kind: 'new' })}>Raise a request</button></div>
      <Alert>{act.error || list.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <RequestTable rows={list.data ?? []} empty="You have not raised any requests."
        actions={(r) => (
          <>
            {r.status === 'RESOLVED' && <><button className="link" onClick={() => confirm(r)}>Fixed</button>{' '}<button className="link" onClick={() => setModal({ kind: 'reopen', r })}>Not fixed</button></>}
            {(r.status === 'OPEN' || r.status === 'ASSIGNED') && <button className="link" onClick={() => setModal({ kind: 'cancel', r })}>Cancel</button>}
          </>
        )} />
      {modal?.kind === 'new' && <SimpleForm title="Raise a service request" path="/campus/requests" onClose={() => setModal(null)}
        onSaved={(r) => { setModal(null); list.reload(); act.setNotice(`${r.requestNo} raised. It is due by ${fmtDate(r.dueAt)}.`) }}
        fields={[['category', 'Category', CATEGORIES], ['priority', 'Priority', ['MEDIUM', 'HIGH', 'LOW']], ['location', 'Location (building, room)'], ['description', 'What is wrong'], ['assetTag', 'Asset tag, if the problem is with a tagged item', null, false]]} />}
      {modal?.kind === 'reopen' && <TextPrompt title={`Reopen ${modal.r.requestNo}`} label="What is still wrong" onClose={() => setModal(null)}
        onSubmit={async (reason) => { await api(`/campus/requests/${modal.r.id}/reopen`, { method: 'POST', body: { reason } }); setModal(null); list.reload() }} />}
      {modal?.kind === 'cancel' && <TextPrompt title={`Cancel ${modal.r.requestNo}`} label="Reason" onClose={() => setModal(null)}
        onSubmit={async (reason) => { await api(`/campus/requests/${modal.r.id}/cancel`, { method: 'POST', body: { reason } }); setModal(null); list.reload() }} />}
    </>
  )
}

function Facilities({ desk }) {
  const { hasRole } = useAuth()
  const canBook = hasRole('ADMIN', 'CAMPUS', 'FACULTY', 'HOD', 'DEAN', 'REGISTRAR', 'STORES', 'LIBRARIAN', 'HR', 'FINANCE')
  const facilities = useApi('/campus/facilities')
  const bookings = useApi(desk ? '/campus/bookings' : null)
  const [fid, setFid] = useState('')
  const [day, setDay] = useState(today)
  const schedule = useApi(fid ? `/campus/facilities/${fid}/bookings?from=${day}&to=${day}` : null)
  const [modal, setModal] = useState(null)
  const act = useAction()
  const refresh = () => { bookings.reload(); schedule.reload() }
  const approve = (b) => act.run(() => api(`/campus/bookings/${b.id}/approve`, { method: 'POST', body: {} }), refresh)
  const cancel = (b) => act.run(() => api(`/campus/bookings/${b.id}/cancel`, { method: 'POST' }), refresh)
  return (
    <>
      <div className="toolbar">
        <select value={fid} onChange={(e) => setFid(e.target.value)} aria-label="Facility" style={{ maxWidth: 260 }}>
          <option value="">Choose a facility…</option>
          {(facilities.data ?? []).map((f) => <option key={f.id} value={f.id}>{f.name} ({f.capacity} seats)</option>)}
        </select>
        <input type="date" value={day} onChange={(e) => setDay(e.target.value)} aria-label="Day" style={{ maxWidth: 170 }} />
        <span className="spacer" />
        {desk && <button onClick={() => setModal({ kind: 'facility' })}>New facility</button>}
        {canBook && <button className="primary" onClick={() => setModal({ kind: 'book' })}>Book a facility</button>}
      </div>
      <Alert>{act.error || facilities.error || bookings.error}</Alert>
      {fid && (
        <>
          <h3>Bookings on {day}</h3>
          <table><thead><tr><th>From</th><th>To</th><th>Purpose</th><th>Booked by</th><th>Status</th></tr></thead>
            <tbody>
              {(schedule.data ?? []).map((b) => <tr key={b.id}><td>{b.startsAt.slice(11)}</td><td>{b.endsAt.slice(11)}</td><td>{b.purpose}</td><td>{b.bookedByName}</td><td><StatusBadge value={b.status} /></td></tr>)}
              {schedule.data?.length === 0 && <tr><td colSpan={5} className="muted">Free all day.</td></tr>}
            </tbody></table>
        </>
      )}
      {desk && (
        <>
          <h3>All bookings</h3>
          <table><thead><tr><th>Facility</th><th>When</th><th>Purpose</th><th>Attendees</th><th>Booked by</th><th>Status</th><th /></tr></thead>
            <tbody>
              {(bookings.data ?? []).map((b) => (
                <tr key={b.id}><td>{b.facilityCode}</td><td>{b.startsAt.replace('T', ' ')} – {b.endsAt.slice(11)}</td><td>{b.purpose}</td><td>{b.attendees}</td><td>{b.bookedByName}</td>
                  <td><StatusBadge value={b.status} />{b.decisionNote && <div className="muted">{b.decisionNote}</div>}</td>
                  <td>{b.status === 'REQUESTED' && <><button className="link" onClick={() => approve(b)}>Approve</button>{' '}<button className="link" onClick={() => setModal({ kind: 'reject', b })}>Reject</button>{' '}</>}
                    {(b.status === 'REQUESTED' || b.status === 'APPROVED') && <button className="link" onClick={() => cancel(b)}>Cancel</button>}</td></tr>
              ))}
              {bookings.data?.length === 0 && <tr><td colSpan={7} className="muted">No bookings.</td></tr>}
            </tbody></table>
        </>
      )}
      {modal?.kind === 'facility' && <SimpleForm title="New facility" path="/campus/facilities" numeric={['capacity']} onClose={() => setModal(null)} onSaved={() => { setModal(null); facilities.reload() }}
        fields={[['code', 'Code'], ['name', 'Name'], ['kind', 'Kind', ['SEMINAR_HALL', 'AUDITORIUM', 'SPORTS', 'GUEST_HOUSE', 'OTHER']], ['capacity', 'Seats', null, true, 'number']]} />}
      {modal?.kind === 'book' && <Book facilities={facilities.data ?? []} onClose={() => setModal(null)} onSaved={(b) => { setModal(null); refresh(); act.setNotice(`Booking requested for ${b.facilityCode}; campus services will approve it.`) }} />}
      {modal?.kind === 'reject' && <TextPrompt title="Reject booking" label="Reason" onClose={() => setModal(null)}
        onSubmit={async (reason) => { await api(`/campus/bookings/${modal.b.id}/reject`, { method: 'POST', body: { reason } }); setModal(null); refresh() }} />}
      <Alert kind="success">{act.notice}</Alert>
    </>
  )
}

function Book({ facilities, onClose, onSaved }) {
  const [form, setForm] = useState(() => ({ facilityId: '', purpose: '', attendees: 20, day: today(), from: '10:00', to: '12:00' }))
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const submit = async (e) => {
    e.preventDefault()
    const body = { facilityId: Number(form.facilityId), purpose: form.purpose, attendees: Number(form.attendees), startsAt: `${form.day}T${form.from}`, endsAt: `${form.day}T${form.to}` }
    try { onSaved(await api('/campus/bookings', { method: 'POST', body })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="Book a facility" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Facility *<select value={form.facilityId} onChange={set('facilityId')} required>
          <option value="">Select…</option>{facilities.filter((f) => f.active).map((f) => <option key={f.id} value={f.id}>{f.name} ({f.capacity} seats)</option>)}
        </select></label>
        <label>Purpose *<input value={form.purpose} onChange={set('purpose')} required /></label>
        <label>Attendees *<input type="number" min="1" value={form.attendees} onChange={set('attendees')} required /></label>
        <label>Day *<input type="date" value={form.day} onChange={set('day')} required /></label>
        <label>From *<input type="time" value={form.from} onChange={set('from')} required /></label>
        <label>To *<input type="time" value={form.to} onChange={set('to')} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Request booking</button></div>
      </form>
    </Modal>
  )
}
