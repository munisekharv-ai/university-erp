import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, fmtDate, useApi } from '../components/ui'

export default function Approvals() {
  const { hasRole } = useAuth()
  const [tab, setTab] = useState('inbox')
  const inbox = useApi('/workflow/requests/inbox')
  const mine = useApi('/workflow/requests/mine')
  const defs = useApi('/workflow/definitions')
  const [open, setOpen] = useState(null)
  const [submitting, setSubmitting] = useState(false)
  const [newDef, setNewDef] = useState(false)

  const reloadAll = () => { inbox.reload(); mine.reload() }
  const list = tab === 'inbox' ? inbox : tab === 'mine' ? mine : null

  return (
    <>
      <h2>Approvals</h2>
      <div className="tabs">
        <button className={tab === 'inbox' ? 'active' : ''} onClick={() => setTab('inbox')}>Awaiting my action ({inbox.data?.length ?? 0})</button>
        <button className={tab === 'mine' ? 'active' : ''} onClick={() => setTab('mine')}>My requests</button>
        <button className={tab === 'defs' ? 'active' : ''} onClick={() => setTab('defs')}>Workflows</button>
      </div>
      <div className="toolbar">
        <span className="spacer" />
        {tab !== 'defs' && <button className="primary" onClick={() => setSubmitting(true)}>New request</button>}
        {tab === 'defs' && hasRole('ADMIN') && <button className="primary" onClick={() => setNewDef(true)}>New workflow</button>}
      </div>

      {list && (
        <>
          <Alert>{list.error}</Alert>
          <table>
            <thead><tr><th>#</th><th>Title</th><th>Workflow</th><th>Record</th><th>Requested by</th><th>Step</th><th>Status</th><th>Due</th></tr></thead>
            <tbody>
              {(list.data ?? []).map((r) => (
                <tr key={r.id} className="clickable" onClick={() => setOpen(r)}>
                  <td>{r.id}</td><td>{r.title}</td><td>{r.definitionName}</td><td>{r.entityType} {r.entityId}</td>
                  <td>{r.requestedBy}</td>
                  <td>{r.currentStep ? `${r.currentStep}/${r.totalSteps} · ${r.pendingStepName} (${r.pendingRole})` : '–'}</td>
                  <td><StatusBadge value={r.status} /></td>
                  <td className={r.overdue ? 'danger' : ''}>{fmtDate(r.stepDueAt)}{r.overdue && ' · overdue'}</td>
                </tr>
              ))}
              {list.data?.length === 0 && <tr><td colSpan={8} className="muted">Nothing here.</td></tr>}
            </tbody>
          </table>
        </>
      )}

      {tab === 'defs' && (
        <table>
          <thead><tr><th>Code</th><th>Name</th><th>Record type</th><th>Steps</th></tr></thead>
          <tbody>
            {(defs.data ?? []).map((d) => (
              <tr key={d.id}>
                <td>{d.code}</td><td>{d.name}</td><td>{d.entityType}</td>
                <td>{d.steps.map((s) => `${s.stepOrder}. ${s.name} (${s.approverRole}${s.slaHours ? `, ${s.slaHours}h` : ''})`).join(' → ')}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      {open && <RequestDetail request={open} onClose={() => setOpen(null)} onChanged={() => { setOpen(null); reloadAll() }} />}
      {submitting && <SubmitForm defs={defs.data ?? []} onClose={() => setSubmitting(false)} onSaved={() => { setSubmitting(false); setTab('mine'); reloadAll() }} />}
      {newDef && <DefinitionForm onClose={() => setNewDef(false)} onSaved={() => { setNewDef(false); defs.reload() }} />}
    </>
  )
}

function RequestDetail({ request, onClose, onChanged }) {
  const { user, hasRole } = useAuth()
  const history = useApi(`/workflow/requests/${request.id}/history`)
  const [comment, setComment] = useState('')
  const [error, setError] = useState(null)
  const canAct = request.status === 'PENDING' && hasRole(request.pendingRole)
  const canCancel = request.status === 'PENDING' && request.requestedBy === user.username

  const act = async (action) => {
    try {
      await api(`/workflow/requests/${request.id}/${action}`, { method: 'POST', body: { comment } })
      onChanged()
    } catch (err) { setError(err.message) }
  }

  return (
    <Modal title={`#${request.id} ${request.title}`} onClose={onClose}>
      <p><StatusBadge value={request.status} /> {request.definitionName} · {request.entityType} {request.entityId}</p>
      {request.pendingRole && <p className="muted">Waiting on step {request.currentStep} of {request.totalSteps}: {request.pendingStepName} ({request.pendingRole})</p>}
      <h4>History</h4>
      <ol className="history">
        {(history.data ?? []).map((a) => (
          <li key={a.id}><strong>{a.action}</strong>{a.stepOrder ? ` (step ${a.stepOrder})` : ''} by {a.actor} · {fmtDate(a.actedAt)}{a.comment && <div className="muted">“{a.comment}”</div>}</li>
        ))}
      </ol>
      {(canAct || canCancel) && (
        <div className="form">
          <Alert>{error}</Alert>
          <label>Comment {canAct && '(required to reject)'}<textarea value={comment} onChange={(e) => setComment(e.target.value)} rows={3} /></label>
          <div className="form-actions">
            {canCancel && <button onClick={() => act('cancel')}>Cancel request</button>}
            {canAct && <button className="danger" onClick={() => act('reject')}>Reject</button>}
            {canAct && <button className="primary" onClick={() => act('approve')}>Approve</button>}
          </div>
        </div>
      )}
    </Modal>
  )
}

function SubmitForm({ defs, onClose, onSaved }) {
  const [form, setForm] = useState({ workflowCode: defs[0]?.code ?? '', entityId: '', title: '', comment: '' })
  const [error, setError] = useState(null)
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value })
  const submit = async (e) => {
    e.preventDefault()
    try { await api('/workflow/requests', { method: 'POST', body: form }); onSaved() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="New approval request" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Workflow<select value={form.workflowCode} onChange={set('workflowCode')} required>
          {defs.filter((d) => d.active).map((d) => <option key={d.code} value={d.code}>{d.name}</option>)}
        </select></label>
        <label>Record reference *<input value={form.entityId} onChange={set('entityId')} placeholder="e.g. course code CS201" required /></label>
        <label>Title *<input value={form.title} onChange={set('title')} required /></label>
        <label>Comment<textarea value={form.comment} onChange={set('comment')} rows={3} /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Submit</button></div>
      </form>
    </Modal>
  )
}

function DefinitionForm({ onClose, onSaved }) {
  const roles = useApi('/admin/roles')
  const [form, setForm] = useState({ code: '', name: '', entityType: '', steps: [{ name: '', approverRole: 'HOD', slaHours: 48 }] })
  const [error, setError] = useState(null)
  const setStep = (i, k, v) => setForm({ ...form, steps: form.steps.map((s, j) => (j === i ? { ...s, [k]: v } : s)) })
  const submit = async (e) => {
    e.preventDefault()
    try {
      await api('/workflow/definitions', { method: 'POST', body: { ...form, steps: form.steps.map((s) => ({ ...s, slaHours: s.slaHours ? Number(s.slaHours) : null })) } })
      onSaved()
    } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="New workflow" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Code (CAPITALS_AND_UNDERSCORES) *<input value={form.code} onChange={(e) => setForm({ ...form, code: e.target.value.toUpperCase() })} required /></label>
        <label>Name *<input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required /></label>
        <label>Record type (e.g. COURSE, LEAVE, ADMISSION) *<input value={form.entityType} onChange={(e) => setForm({ ...form, entityType: e.target.value.toUpperCase() })} required /></label>
        <fieldset>
          <legend>Steps, in order</legend>
          {form.steps.map((s, i) => (
            <div key={i} className="step-row">
              <span>{i + 1}.</span>
              <input placeholder="Step name" value={s.name} onChange={(e) => setStep(i, 'name', e.target.value)} required />
              <select value={s.approverRole} onChange={(e) => setStep(i, 'approverRole', e.target.value)}>
                {(roles.data ?? []).map((r) => <option key={r.code} value={r.code}>{r.code}</option>)}
              </select>
              <input type="number" placeholder="SLA hours" value={s.slaHours ?? ''} onChange={(e) => setStep(i, 'slaHours', e.target.value)} />
              {form.steps.length > 1 && <button type="button" className="link danger" onClick={() => setForm({ ...form, steps: form.steps.filter((_, j) => j !== i) })}>Remove</button>}
            </div>
          ))}
          <button type="button" className="link" onClick={() => setForm({ ...form, steps: [...form.steps, { name: '', approverRole: 'DEAN', slaHours: 48 }] })}>+ Add step</button>
        </fieldset>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Create</button></div>
      </form>
    </Modal>
  )
}
