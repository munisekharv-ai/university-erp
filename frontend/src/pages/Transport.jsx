import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, Tabs, TextPrompt, useAction, useApi } from '../components/ui'
import { SimpleForm } from './Procurement'

const money = (v) => (v == null ? '' : Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2 }))

// M20 Transport Management.
export default function Transport() {
  const { hasRole } = useAuth()
  const desk = hasRole('ADMIN', 'TRANSPORT')
  const student = hasRole('STUDENT')
  const [tab, setTab] = useState(student ? 'mine' : desk ? 'passes' : 'routes')
  return (
    <>
      <h2>Transport</h2>
      <Tabs value={tab} onChange={setTab} tabs={[
        student && ['mine', 'My transport pass'],
        desk && ['passes', 'Passes'],
        ['routes', 'Routes'],
        desk && ['check', 'Check a pass'],
      ]} />
      {tab === 'mine' && <MyPass />}
      {tab === 'passes' && <Passes />}
      {tab === 'routes' && <Routes desk={desk} />}
      {tab === 'check' && <CheckPass />}
    </>
  )
}

function PassStatus({ p }) {
  return (
    <>
      <StatusBadge value={p.status} />
      {p.status === 'AWAITING_PAYMENT' && <div className="muted">Pay invoice {p.invoiceNo} ({money(p.fee)}) to activate.</div>}
      {p.note && <div className="muted">{p.note}</div>}
    </>
  )
}

function MyPass() {
  const mine = useApi('/transport/passes/mine')
  const [apply, setApply] = useState(false)
  const [cancel, setCancel] = useState(null)
  const act = useAction()
  return (
    <>
      <div className="toolbar"><span className="spacer" /><button className="primary" onClick={() => setApply(true)}>Apply for a pass</button></div>
      <Alert>{act.error || mine.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <table><thead><tr><th>Pass</th><th>Route</th><th>Stop and pickup</th><th>Semester</th><th>Fee invoice</th><th>Status</th><th /></tr></thead>
        <tbody>
          {(mine.data ?? []).map((p) => <tr key={p.id}><td>{p.passNo}</td><td>{p.routeCode}</td><td>{p.stopName}, {p.pickupTime}</td><td>{p.semester}</td><td>{p.invoiceNo ?? '–'}</td>
            <td><PassStatus p={p} /></td>
            <td>{(p.status === 'APPLIED' || p.status === 'AWAITING_PAYMENT' || p.status === 'ACTIVE') && <button className="link" onClick={() => setCancel(p)}>Cancel</button>}</td></tr>)}
          {mine.data?.length === 0 && <tr><td colSpan={7} className="muted">You have no transport pass.</td></tr>}
        </tbody></table>
      {apply && <Apply onClose={() => setApply(false)} onSaved={(p) => { setApply(false); mine.reload(); act.setNotice(`${p.passNo} submitted. Once transport approves it, a fee invoice appears under My fees; the pass works after it is paid.`) }} />}
      {cancel && <TextPrompt title={`Cancel ${cancel.passNo}`} label="Reason" onClose={() => setCancel(null)}
        onSubmit={async (reason) => { await api(`/transport/passes/${cancel.id}/cancel`, { method: 'POST', body: { reason } }); setCancel(null); mine.reload() }} />}
    </>
  )
}

function Apply({ onClose, onSaved }) {
  const routes = useApi('/transport/routes')
  const years = useApi('/master/academic-years?activeOnly=true')
  const [form, setForm] = useState({ routeId: '', stopId: '', academicYearId: '', semester: 1 })
  const route = useApi(form.routeId ? `/transport/routes/${form.routeId}` : null)
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value, ...(k === 'routeId' ? { stopId: '' } : {}) })
  const submit = async (e) => {
    e.preventDefault()
    try { onSaved(await api('/transport/passes', { method: 'POST', body: { routeId: Number(form.routeId), stopId: Number(form.stopId), academicYearId: Number(form.academicYearId), semester: Number(form.semester) } })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="Apply for a transport pass" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error || routes.error}</Alert>
        <label>Route *<select value={form.routeId} onChange={set('routeId')} required>
          <option value="">Select…</option>{(routes.data ?? []).filter((r) => r.active).map((r) => <option key={r.id} value={r.id}>{r.code} – {r.name} ({money(r.feePerSemester)} a semester)</option>)}
        </select></label>
        <label>Stop *<select value={form.stopId} onChange={set('stopId')} required disabled={!route.data}>
          <option value="">Select…</option>{(route.data?.stops ?? []).map((s) => <option key={s.id} value={s.id}>{s.seq}. {s.name} ({s.pickupTime})</option>)}
        </select></label>
        <label>Academic year *<select value={form.academicYearId} onChange={set('academicYearId')} required>
          <option value="">Select…</option>{(years.data ?? []).map((y) => <option key={y.id} value={y.id}>{y.code}</option>)}
        </select></label>
        <label>Semester *<input type="number" min="1" max="14" value={form.semester} onChange={set('semester')} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Apply</button></div>
      </form>
    </Modal>
  )
}

function Passes() {
  const [status, setStatus] = useState('')
  const list = useApi(`/transport/passes${status ? `?status=${status}` : ''}`)
  const [reject, setReject] = useState(null)
  const act = useAction()
  const approve = (p) => act.run(() => api(`/transport/passes/${p.id}/approve`, { method: 'POST' }), (r) => { list.reload(); return `${r.passNo} approved. Invoice ${r.invoiceNo} for ${money(r.fee)} was raised in Fees.` })
  return (
    <>
      <div className="toolbar">
        <select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status" style={{ maxWidth: 200 }}>
          <option value="">All</option><option>APPLIED</option><option value="AWAITING_PAYMENT">Awaiting payment</option><option>ACTIVE</option><option>REJECTED</option><option>CANCELLED</option>
        </select>
      </div>
      <Alert>{act.error || list.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <table><thead><tr><th>Pass</th><th>Student</th><th>Route</th><th>Stop</th><th>Semester</th><th>Invoice</th><th>Status</th><th /></tr></thead>
        <tbody>
          {(list.data ?? []).map((p) => <tr key={p.id}><td>{p.passNo}</td><td>{p.rollNo}</td><td>{p.routeCode}</td><td>{p.stopName}</td><td>{p.semester}</td><td>{p.invoiceNo ?? '–'}</td>
            <td><PassStatus p={p} /></td>
            <td>{p.status === 'APPLIED' && <><button className="link" onClick={() => approve(p)}>Approve</button>{' '}<button className="link" onClick={() => setReject(p)}>Reject</button></>}</td></tr>)}
          {list.data?.length === 0 && <tr><td colSpan={8} className="muted">No passes.</td></tr>}
        </tbody></table>
      {reject && <TextPrompt title={`Reject ${reject.passNo}`} label="Reason" onClose={() => setReject(null)}
        onSubmit={async (reason) => { await api(`/transport/passes/${reject.id}/reject`, { method: 'POST', body: { reason } }); setReject(null); list.reload() }} />}
    </>
  )
}

function Routes({ desk }) {
  const routes = useApi('/transport/routes')
  const vehicles = useApi(desk ? '/transport/vehicles' : null)
  const [open, setOpen] = useState(null)
  const route = useApi(open ? `/transport/routes/${open}` : null)
  const [modal, setModal] = useState(null)
  const act = useAction()
  const assign = (vehicleId) => act.run(() => api(`/transport/routes/${open}/vehicle`, { method: 'POST', body: { vehicleId: Number(vehicleId) } }), () => { route.reload(); routes.reload() })
  return (
    <>
      {desk && <div className="toolbar"><span className="spacer" /><button onClick={() => setModal({ kind: 'vehicle' })}>New vehicle</button><button className="primary" onClick={() => setModal({ kind: 'route' })}>New route</button></div>}
      <Alert>{act.error || routes.error}</Alert>
      <div className="split">
        <table><thead><tr><th>Route</th><th>Fee a semester</th><th>Vehicle</th></tr></thead>
          <tbody>
            {(routes.data ?? []).map((r) => <tr key={r.id}><td><button className="link" onClick={() => setOpen(r.id)}>{r.code} – {r.name}</button></td><td>{money(r.feePerSemester)}</td>
              <td>{r.vehicleRegNo ? `${r.vehicleRegNo} (${r.seats} seats)` : '–'}</td></tr>)}
            {routes.data?.length === 0 && <tr><td colSpan={3} className="muted">No routes yet.</td></tr>}
          </tbody></table>
        {route.data && (
          <div className="card">
            <h3>{route.data.code} – {route.data.name}</h3>
            <table><thead><tr><th>#</th><th>Stop</th><th>Pickup</th></tr></thead>
              <tbody>{route.data.stops.map((s) => <tr key={s.id}><td>{s.seq}</td><td>{s.name}</td><td>{s.pickupTime}</td></tr>)}
                {route.data.stops.length === 0 && <tr><td colSpan={3} className="muted">No stops yet.</td></tr>}</tbody></table>
            {desk && (
              <div className="toolbar" style={{ marginTop: 10 }}>
                <button onClick={() => setModal({ kind: 'stop' })}>Add stop</button>
                <select value={route.data.vehicleId ?? ''} onChange={(e) => assign(e.target.value)} aria-label="Vehicle" style={{ maxWidth: 220 }}>
                  <option value="" disabled>Assign a vehicle…</option>
                  {(vehicles.data ?? []).filter((v) => v.active).map((v) => <option key={v.id} value={v.id}>{v.regNo} ({v.seats} seats)</option>)}
                </select>
              </div>
            )}
          </div>
        )}
      </div>
      {modal?.kind === 'vehicle' && <SimpleForm title="New vehicle" path="/transport/vehicles" numeric={['seats']} onClose={() => setModal(null)} onSaved={() => { setModal(null); vehicles.reload() }}
        fields={[['regNo', 'Registration no.'], ['seats', 'Seats', null, true, 'number'], ['driver', 'Driver', null, false]]} />}
      {modal?.kind === 'route' && <SimpleForm title="New route" path="/transport/routes" numeric={['feePerSemester']} onClose={() => setModal(null)} onSaved={(r) => { setModal(null); routes.reload(); setOpen(r.id) }}
        fields={[['code', 'Code'], ['name', 'Name'], ['feePerSemester', 'Fee a semester', null, true, 'number']]} />}
      {modal?.kind === 'stop' && <SimpleForm title="Add a stop" path={`/transport/routes/${open}/stops`} numeric={['seq']} onClose={() => setModal(null)} onSaved={() => { setModal(null); route.reload() }}
        fields={[['seq', 'Stop number', null, true, 'number'], ['name', 'Name'], ['pickupTime', 'Pickup time', null, true, 'time']]} />}
    </>
  )
}

function CheckPass() {
  const [no, setNo] = useState('')
  const act = useAction()
  const [r, setR] = useState(null)
  const check = (e) => { e.preventDefault(); setR(null); act.run(() => api(`/transport/passes/check/${encodeURIComponent(no.trim())}`), setR) }
  return (
    <>
      <form className="toolbar" onSubmit={check}>
        <input placeholder="Pass number, e.g. TP-000012" value={no} onChange={(e) => setNo(e.target.value)} aria-label="Pass number" required />
        <button className="primary">Check</button>
      </form>
      <Alert>{act.error}</Alert>
      {r && <Alert kind={r.valid ? 'success' : 'error'}>{r.valid ? `Valid: ${r.rollNo}, route ${r.routeCode}, boards at ${r.stop}.` : `Not valid (${r.status.toLowerCase().replace('_', ' ')}). ${r.rollNo}, route ${r.routeCode}.`}</Alert>}
    </>
  )
}
