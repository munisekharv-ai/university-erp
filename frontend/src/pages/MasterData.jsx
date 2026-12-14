import { useState } from 'react'
import { NavLink, Navigate, useParams } from 'react-router-dom'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, useApi } from '../components/ui'
import { ENTITIES } from './masterConfig'

const display = (row, f) => {
  const v = row[f.name]
  if (f.ref) return v ? `${v.code} – ${v.name ?? v.title ?? ''}` : ''
  if (f.type === 'checkbox') return v ? 'Yes' : ''
  return v ?? ''
}

export default function MasterData() {
  const { entity } = useParams()
  const { hasRole } = useAuth()
  const canEdit = hasRole('ADMIN', 'REGISTRAR')
  const cfg = ENTITIES[entity]
  const { data, error, reload } = useApi(cfg ? `/master/${entity}` : null)
  const [editing, setEditing] = useState(null) // {} for new, row for edit
  const [filter, setFilter] = useState('')
  const [showInactive, setShowInactive] = useState(false)

  if (!entity) return <Navigate to="/master/campuses" replace />
  if (!cfg) return <Alert>Unknown entity {entity}</Alert>

  const rows = (data ?? [])
    .filter((r) => showInactive || r.active)
    .filter((r) => !filter || JSON.stringify(r).toLowerCase().includes(filter.toLowerCase()))

  const deactivate = async (row) => {
    if (!window.confirm(`Deactivate ${row.code}? It stays in history but can no longer be chosen.`)) return
    await api(`/master/${entity}/${row.id}`, { method: 'DELETE' })
    reload()
  }

  return (
    <>
      <h2>Master data</h2>
      <div className="tabs">
        {Object.entries(ENTITIES).map(([key, e]) => (
          <NavLink key={key} to={`/master/${key}`}>{e.label}</NavLink>
        ))}
      </div>
      <div className="toolbar">
        <input placeholder="Search…" value={filter} onChange={(e) => setFilter(e.target.value)} />
        <label className="inline"><input type="checkbox" checked={showInactive} onChange={(e) => setShowInactive(e.target.checked)} /> Show inactive</label>
        <span className="spacer" />
        {canEdit && <button className="primary" onClick={() => setEditing({})}>Add {cfg.label.toLowerCase().replace(/s$/, '')}</button>}
      </div>
      <Alert>{error}</Alert>
      <table>
        <thead>
          <tr>
            {cfg.fields.map((f) => <th key={f.name}>{f.label}</th>)}
            <th>Status</th>
            {canEdit && <th />}
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.id} className={r.active ? '' : 'inactive'}>
              {cfg.fields.map((f) => <td key={f.name}>{display(r, f)}</td>)}
              <td>{r.active ? 'Active' : 'Inactive'}</td>
              {canEdit && (
                <td className="actions">
                  <button className="link" onClick={() => setEditing(r)}>Edit</button>
                  {r.active && <button className="link danger" onClick={() => deactivate(r)}>Deactivate</button>}
                </td>
              )}
            </tr>
          ))}
          {data && rows.length === 0 && <tr><td colSpan={cfg.fields.length + 2} className="muted">No records yet.</td></tr>}
        </tbody>
      </table>
      {editing && (
        <EntityForm entity={entity} cfg={cfg} row={editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); reload() }} />
      )}
    </>
  )
}

function EntityForm({ entity, cfg, row, onClose, onSaved }) {
  const isNew = !row.id
  const [form, setForm] = useState(() => {
    const f = { active: row.active ?? true }
    cfg.fields.forEach((fd) => { f[fd.name] = fd.ref ? row[fd.name]?.id ?? '' : row[fd.name] ?? (fd.type === 'checkbox' ? false : '') })
    return f
  })
  const [error, setError] = useState(null)

  const submit = async (e) => {
    e.preventDefault()
    const body = { active: form.active }
    cfg.fields.forEach((fd) => {
      const v = form[fd.name]
      if (fd.ref) body[fd.name] = v ? { id: Number(v) } : null
      else if (fd.type === 'number') body[fd.name] = v === '' ? null : Number(v)
      else body[fd.name] = v === '' ? null : v
    })
    try {
      await api(isNew ? `/master/${entity}` : `/master/${entity}/${row.id}`, { method: isNew ? 'POST' : 'PUT', body })
      onSaved()
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <Modal title={`${isNew ? 'Add' : 'Edit'} ${cfg.label.toLowerCase().replace(/s$/, '')}`} onClose={onClose}>
      <form onSubmit={submit} className="form">
        <Alert>{error}</Alert>
        {cfg.fields.map((fd) => (
          <Field key={fd.name} fd={fd} value={form[fd.name]} onChange={(v) => setForm({ ...form, [fd.name]: v })} />
        ))}
        {!isNew && (
          <label className="inline"><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} /> Active</label>
        )}
        <div className="form-actions">
          <button type="button" onClick={onClose}>Cancel</button>
          <button className="primary">Save</button>
        </div>
      </form>
    </Modal>
  )
}

function Field({ fd, value, onChange }) {
  const refData = useApi(fd.ref ? `/master/${fd.ref}?activeOnly=true` : null)
  if (fd.type === 'checkbox') {
    return <label className="inline"><input type="checkbox" checked={!!value} onChange={(e) => onChange(e.target.checked)} /> {fd.label}</label>
  }
  return (
    <label>{fd.label}{fd.required && ' *'}
      {fd.ref ? (
        <select value={value} onChange={(e) => onChange(e.target.value)} required={fd.required}>
          <option value="">Select…</option>
          {(refData.data ?? []).map((o) => <option key={o.id} value={o.id}>{o.code} – {o.name ?? o.title}</option>)}
        </select>
      ) : fd.options ? (
        <select value={value} onChange={(e) => onChange(e.target.value)} required={fd.required}>
          <option value="">Select…</option>
          {fd.options.map((o) => <option key={o}>{o}</option>)}
        </select>
      ) : (
        <input type={fd.type ?? 'text'} step={fd.step} value={value} onChange={(e) => onChange(e.target.value)} required={fd.required} />
      )}
    </label>
  )
}
