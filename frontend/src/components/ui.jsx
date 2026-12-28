import { useCallback, useEffect, useState } from 'react'
import { api } from '../api'

/** Loads a GET endpoint and exposes { data, error, reload }. */
export function useApi(path) {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const reload = useCallback(() => {
    if (!path) return
    setError(null)
    api(path).then(setData).catch((e) => setError(e.message))
  }, [path])
  useEffect(() => { reload() }, [reload])
  return { data, error, reload }
}

export function Alert({ kind = 'error', children }) {
  if (!children) return null
  return <div className={`alert ${kind}`}>{children}</div>
}

export function Modal({ title, onClose, children }) {
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-head">
          <h3>{title}</h3>
          <button className="link" onClick={onClose} aria-label="Close">✕</button>
        </div>
        {children}
      </div>
    </div>
  )
}

export function StatusBadge({ value }) {
  return <span className={`badge ${String(value).toLowerCase()}`}>{String(value)}</span>
}

export const fmtDate = (v) => (v ? new Date(v).toLocaleString() : '')

/** A row of tab buttons. tabs: [[key, label], ...] */
export function Tabs({ tabs, value, onChange }) {
  return (
    <div className="tabs">
      {tabs.filter(Boolean).map(([k, label]) => (
        <button key={k} className={value === k ? 'active' : ''} onClick={() => onChange(k)}>{label}</button>
      ))}
    </div>
  )
}

/** Runs an API action, keeping its error and an optional success notice. */
export function useAction() {
  const [error, setError] = useState(null)
  const [notice, setNotice] = useState(null)
  const run = useCallback(async (fn, done) => {
    setError(null); setNotice(null)
    try {
      const r = await fn()
      if (done) { const n = done(r); if (typeof n === 'string') setNotice(n) }
      return r
    } catch (e) { setError(e.message); return null }
  }, [])
  return { error, notice, run, setError, setNotice }
}

/** Asks for one line of text (a reason or note) in a modal and passes it to onSubmit. */
export function TextPrompt({ title, label, onClose, onSubmit, required = true }) {
  const [text, setText] = useState('')
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { await onSubmit(text) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={title} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>{label}{required ? ' *' : ''}<textarea rows={3} value={text} onChange={(e) => setText(e.target.value)} required={required} /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Save</button></div>
      </form>
    </Modal>
  )
}

export const today = () => new Date().toISOString().slice(0, 10)
