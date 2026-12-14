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
