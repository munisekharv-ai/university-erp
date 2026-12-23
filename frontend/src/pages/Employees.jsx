import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, useApi } from '../components/ui'

// M11 HR: employee records.
export default function Employees() {
  const { hasRole } = useAuth()
  const canEdit = hasRole('ADMIN', 'HR')
  const [status, setStatus] = useState('')
  const list = useApi(`/hr/employees${status ? `?status=${status}` : ''}`)
  const [modal, setModal] = useState(null)
  const [error, setError] = useState(null)
  const [notice, setNotice] = useState(null)
  const setStat = async (e, s) => {
    setError(null)
    try { await api(`/hr/employees/${e.userId}/status`, { method: 'POST', body: { status: s } }); list.reload() } catch (err) { setError(err.message) }
  }
  return (
    <>
      <h2>Employees</h2>
      <div className="toolbar">
        <select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status" style={{ maxWidth: 180 }}>
          <option value="">All</option><option>ACTIVE</option><option value="ON_LEAVE">On leave</option><option>EXITED</option>
        </select>
        <span className="spacer" />
        {canEdit && <button className="primary" onClick={() => setModal({ kind: 'new' })}>New employee record</button>}
      </div>
      <Alert>{error || list.error}</Alert>
      <Alert kind="info">{notice}</Alert>
      <table>
        <thead><tr><th>Employee no.</th><th>Name</th><th>Department</th><th>Designation</th><th>Type</th><th>Joined</th><th>Status</th><th /></tr></thead>
        <tbody>
          {(list.data ?? []).map((e) => (
            <tr key={e.userId}>
              <td>{e.employeeNo}</td><td>{e.fullName}</td><td>{e.departmentCode}</td><td>{e.designation}</td><td>{e.employmentType}</td><td>{e.joinedOn}</td>
              <td><StatusBadge value={e.status} />{e.exitedOn && <span className="muted"> {e.exitedOn}</span>}</td>
              <td>{canEdit && e.status !== 'EXITED' && (
                <>
                  {e.status === 'ACTIVE' ? <button className="link" onClick={() => setStat(e, 'ON_LEAVE')}>On leave</button> : <button className="link" onClick={() => setStat(e, 'ACTIVE')}>Back</button>}{' '}
                  <button className="link" onClick={() => setModal({ kind: 'exit', emp: e })}>Exit</button>
                </>
              )}</td>
            </tr>
          ))}
          {list.data?.length === 0 && <tr><td colSpan={8} className="muted">No employee records.</td></tr>}
        </tbody>
      </table>
      {modal?.kind === 'new' && <NewEmployee onClose={() => setModal(null)} onSaved={() => { setModal(null); list.reload() }} />}
      {modal?.kind === 'exit' && <ExitForm emp={modal.emp} onClose={() => setModal(null)} onSaved={(r) => {
        setModal(null); list.reload()
        setNotice(r.classesToReassign.length ? `${r.fullName} has exited. Classes that need a new teacher: ${r.classesToReassign.map((c) => `${c.courseCode} sec ${c.section}`).join(', ')}.` : `${r.fullName} has exited.`)
      }} />}
    </>
  )
}

function NewEmployee({ onClose, onSaved }) {
  const users = useApi('/hr/employees/candidates')
  const depts = useApi('/master/departments?activeOnly=true')
  const [form, setForm] = useState({ userId: '', employeeNo: '', departmentId: '', designation: '', employmentType: 'PERMANENT', joinedOn: '' })
  const [error, setError] = useState(null)
  const set = (k) => (e) => {
    const v = e.target.value
    const u = k === 'userId' ? (users.data ?? []).find((x) => String(x.id) === v) : null
    setForm({ ...form, [k]: v, ...(u?.departmentId ? { departmentId: String(u.departmentId) } : {}) })
  }
  const people = users.data ?? []
  const submit = async (e) => {
    e.preventDefault()
    try { await api('/hr/employees', { method: 'POST', body: { ...form, userId: Number(form.userId), departmentId: Number(form.departmentId) } }); onSaved() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="New employee record" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error || users.error}</Alert>
        <label>Account *<select value={form.userId} onChange={set('userId')} required>
          <option value="">Select…</option>
          {people.map((u) => <option key={u.id} value={u.id}>{u.fullName} ({u.username}, {u.userType.toLowerCase()})</option>)}
        </select></label>
        <label>Employee no. *<input value={form.employeeNo} onChange={set('employeeNo')} required /></label>
        <label>Department *<select value={form.departmentId} onChange={set('departmentId')} required>
          <option value="">Select…</option>
          {(depts.data ?? []).map((d) => <option key={d.id} value={d.id}>{d.code} – {d.name}</option>)}
        </select></label>
        <label>Designation *<input value={form.designation} onChange={set('designation')} required /></label>
        <label>Type *<select value={form.employmentType} onChange={set('employmentType')}><option>PERMANENT</option><option>CONTRACT</option><option>VISITING</option></select></label>
        <label>Joined on *<input type="date" value={form.joinedOn} onChange={set('joinedOn')} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Create</button></div>
      </form>
    </Modal>
  )
}

function ExitForm({ emp, onClose, onSaved }) {
  const [form, setForm] = useState(() => ({ exitedOn: new Date().toISOString().slice(0, 10), reason: '' }))
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { onSaved(await api(`/hr/employees/${emp.userId}/exit`, { method: 'POST', body: form })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Exit ${emp.fullName}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <Alert kind="info">Exit is final. The record cannot be reactivated.</Alert>
        <label>Last day *<input type="date" value={form.exitedOn} onChange={(e) => setForm({ ...form, exitedOn: e.target.value })} required /></label>
        <label>Reason *<input value={form.reason} onChange={(e) => setForm({ ...form, reason: e.target.value })} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Record exit</button></div>
      </form>
    </Modal>
  )
}
