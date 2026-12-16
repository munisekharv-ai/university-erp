import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert } from '../components/ui'

export default function Profile({ required = false }) {
  const { user, applySession } = useAuth()
  const [form, setForm] = useState({ currentPassword: '', newPassword: '', confirm: '' })
  const [msg, setMsg] = useState(null)
  const [error, setError] = useState(null)

  const submit = async (e) => {
    e.preventDefault()
    setMsg(null); setError(null)
    if (form.newPassword !== form.confirm) return setError('The new passwords do not match.')
    try {
      const res = await api('/auth/change-password', { method: 'POST', body: { currentPassword: form.currentPassword, newPassword: form.newPassword } })
      applySession(res)
      setMsg('Password changed.')
      setForm({ currentPassword: '', newPassword: '', confirm: '' })
    } catch (err) { setError(err.message) }
  }
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })

  if (required) {
    return (
      <form className="form" onSubmit={submit}>
        <h2>Choose your own password</h2>
        <p className="muted">Welcome, {user.fullName}. Your account was set up with a temporary password. Choose a new one to continue.</p>
        <Alert>{error}</Alert>
        <label>Temporary password<input type="password" value={form.currentPassword} onChange={set('currentPassword')} required /></label>
        <label>New password (min 8)<input type="password" value={form.newPassword} onChange={set('newPassword')} minLength={8} required /></label>
        <label>Confirm new password<input type="password" value={form.confirm} onChange={set('confirm')} required /></label>
        <div className="form-actions"><button className="primary">Save and continue</button></div>
      </form>
    )
  }

  return (
    <>
      <h2>My profile</h2>
      <dl className="profile">
        <dt>Username</dt><dd>{user.username}</dd>
        <dt>Name</dt><dd>{user.fullName}</dd>
        <dt>University ID</dt><dd>{user.uniqueId ?? '–'}</dd>
        <dt>Type</dt><dd>{user.userType}</dd>
        <dt>Roles</dt><dd>{user.roles.map((r) => r.name).join(', ')}</dd>
      </dl>
      <form className="form card narrow" onSubmit={submit}>
        <h3>Change password</h3>
        <Alert>{error}</Alert>
        <Alert kind="success">{msg}</Alert>
        <label>Current password<input type="password" value={form.currentPassword} onChange={set('currentPassword')} required /></label>
        <label>New password (min 8)<input type="password" value={form.newPassword} onChange={set('newPassword')} minLength={8} required /></label>
        <label>Confirm new password<input type="password" value={form.confirm} onChange={set('confirm')} required /></label>
        <div className="form-actions"><button className="primary">Change password</button></div>
      </form>
    </>
  )
}
