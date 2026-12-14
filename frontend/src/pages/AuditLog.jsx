import { useState } from 'react'
import { Alert, fmtDate, useApi } from '../components/ui'

export default function AuditLog() {
  const [filters, setFilters] = useState({ entityType: '', entityId: '', actor: '' })
  const [applied, setApplied] = useState(filters)
  const [page, setPage] = useState(0)
  const qs = new URLSearchParams({ ...applied, page, size: 50 }).toString()
  const { data, error } = useApi(`/audit?${qs}`)
  const set = (k) => (e) => setFilters({ ...filters, [k]: e.target.value })
  const totalPages = data?.page?.totalPages ?? data?.totalPages ?? 1

  return (
    <>
      <h2>Audit trail</h2>
      <p className="muted">Every change and sign-in is recorded here. Entries cannot be edited or deleted.</p>
      <form className="toolbar" onSubmit={(e) => { e.preventDefault(); setPage(0); setApplied(filters) }}>
        <input placeholder="Record type (e.g. COURSE)" value={filters.entityType} onChange={set('entityType')} />
        <input placeholder="Record id" value={filters.entityId} onChange={set('entityId')} />
        <input placeholder="User" value={filters.actor} onChange={set('actor')} />
        <button className="primary">Filter</button>
      </form>
      <Alert>{error}</Alert>
      <table>
        <thead><tr><th>When</th><th>User</th><th>Action</th><th>Record</th><th>Details</th><th>IP</th></tr></thead>
        <tbody>
          {(data?.content ?? []).map((a) => (
            <tr key={a.id}>
              <td className="nowrap">{fmtDate(a.occurredAt)}</td><td>{a.actor}</td><td>{a.action}</td>
              <td>{a.entityType} {a.entityId}</td><td className="details">{a.details}</td><td>{a.ipAddress}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <div className="pager">
        <button disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
        <span>Page {page + 1} of {Math.max(totalPages, 1)}</span>
        <button disabled={page + 1 >= totalPages} onClick={() => setPage(page + 1)}>Next</button>
      </div>
    </>
  )
}
