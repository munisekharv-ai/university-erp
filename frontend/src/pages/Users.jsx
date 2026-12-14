import { useState } from 'react'
import { api } from '../api'
import { Alert, Modal, useApi } from '../components/ui'

const TYPES = ['STUDENT', 'FACULTY', 'STAFF', 'EXTERNAL']

export default function Users() {
  const users = useApi('/admin/users')
  const roles = useApi('/admin/roles')
  const departments = useApi('/master/departments?activeOnly=true')
  const [editing, setEditing] = useState(null)
  const [resetting, setResetting] = useState(null)
  const [filter, setFilter] = useState('')

  const rows = (users.data ?? []).filter((u) => !filter || JSON.stringify(u).toLowerCase().includes(filter.toLowerCase()))
  const deptName = (id) => departments.data?.find((d) => d.id === id)?.code ?? ''

  return (
    <>
      <h2>Users and roles</h2>
      <div className="toolbar">
        <input placeholder="Search…" value={filter} onChange={(e) => setFilter(e.target.value)} />
        <span className="spacer" />
        <button className="primary" onClick={() => setEditing({})}>Add user</button>
      </div>
      <Alert>{users.error}</Alert>
      <table>
        <thead><tr><th>Username</th><th>Name</th><th>Type</th><th>University ID</th><th>Department</th><th>Roles</th><th>Status</th><th /></tr></thead>
        <tbody>
          {rows.map((u) => (
            <tr key={u.id} className={u.active ? '' : 'inactive'}>
              <td>{u.username}</td><td>{u.fullName}</td><td>{u.userType}</td><td>{u.uniqueId}</td>
              <td>{deptName(u.departmentId)}</td>
              <td>{u.roles.map((r) => r.code).sort().join(', ')}</td>
              <td>{u.active ? 'Active' : 'Disabled'}</td>
              <td className="actions">
                <button className="link" onClick={() => setEditing(u)}>Edit</button>
                <button className="link" onClick={() => setResetting(u)}>Reset password</button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {editing && (
        <UserForm user={editing} roles={roles.data ?? []} departments={departments.data ?? []}
          onClose={() => setEditing(null)} onSaved={() => { setEditing(null); users.reload() }} />
      )}
      {resetting && <ResetPassword user={resetting} onClose={() => setResetting(null)} />}
    </>
  )
}

function UserForm({ user, roles, departments, onClose, onSaved }) {
  const isNew = !user.id
  const [form, setForm] = useState({
    username: user.username ?? '', password: '', fullName: user.fullName ?? '', email: user.email ?? '',
    userType: user.userType ?? 'STAFF', uniqueId: user.uniqueId ?? '', departmentId: user.departmentId ?? '',
    roles: new Set((user.roles ?? []).map((r) => r.code)), active: user.active ?? true,
  })
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const toggleRole = (code) => {
    const next = new Set(form.roles)
    if (next.has(code)) next.delete(code)
    else next.add(code)
    setForm({ ...form, roles: next })
  }

  const submit = async (e) => {
    e.preventDefault()
    const body = {
      fullName: form.fullName, email: form.email || null, userType: form.userType, uniqueId: form.uniqueId || null,
      departmentId: form.departmentId ? Number(form.departmentId) : null, roles: [...form.roles],
    }
    try {
      if (isNew) await api('/admin/users', { method: 'POST', body: { ...body, username: form.username, password: form.password } })
      else await api(`/admin/users/${user.id}`, { method: 'PUT', body: { ...body, active: form.active } })
      onSaved()
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <Modal title={isNew ? 'Add user' : `Edit ${user.username}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        {isNew && <label>Username *<input value={form.username} onChange={set('username')} required /></label>}
        {isNew && <label>Initial password * (min 8)<input type="password" value={form.password} onChange={set('password')} minLength={8} required /></label>}
        <label>Full name *<input value={form.fullName} onChange={set('fullName')} required /></label>
        <label>Email<input type="email" value={form.email} onChange={set('email')} /></label>
        <label>User type *<select value={form.userType} onChange={set('userType')}>{TYPES.map((t) => <option key={t}>{t}</option>)}</select></label>
        <label>University ID<input value={form.uniqueId} onChange={set('uniqueId')} /></label>
        <label>Department
          <select value={form.departmentId} onChange={set('departmentId')}>
            <option value="">None</option>
            {departments.map((d) => <option key={d.id} value={d.id}>{d.code} – {d.name}</option>)}
          </select>
        </label>
        <fieldset>
          <legend>Roles *</legend>
          <div className="role-grid">
            {roles.map((r) => (
              <label key={r.code} className="inline" title={r.description}>
                <input type="checkbox" checked={form.roles.has(r.code)} onChange={() => toggleRole(r.code)} /> {r.name}
              </label>
            ))}
          </div>
        </fieldset>
        {!isNew && <label className="inline"><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} /> Account active</label>}
        <div className="form-actions">
          <button type="button" onClick={onClose}>Cancel</button>
          <button className="primary" disabled={form.roles.size === 0}>Save</button>
        </div>
      </form>
    </Modal>
  )
}

function ResetPassword({ user, onClose }) {
  const [pw, setPw] = useState('')
  const [msg, setMsg] = useState(null)
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try {
      await api(`/admin/users/${user.id}/reset-password`, { method: 'POST', body: { newPassword: pw } })
      setMsg('Password reset.')
      setPw('')
    } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Reset password for ${user.username}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <Alert kind="success">{msg}</Alert>
        <label>New password (min 8)<input type="password" value={pw} onChange={(e) => setPw(e.target.value)} minLength={8} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Close</button><button className="primary">Reset</button></div>
      </form>
    </Modal>
  )
}
