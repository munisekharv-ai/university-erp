import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, Tabs, TextPrompt, today, useAction, useApi } from '../components/ui'

const money = (v) => (v == null ? '' : Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2 }))

// M12 Procurement, Inventory and Assets.
export default function Procurement() {
  const { hasRole } = useAuth()
  const stores = hasRole('ADMIN', 'STORES')
  const reader = hasRole('ADMIN', 'STORES', 'HOD', 'DEAN', 'FINANCE', 'AUDITOR')
  const [tab, setTab] = useState('requests')
  return (
    <>
      <h2>Procurement and assets</h2>
      <Tabs value={tab} onChange={setTab} tabs={[
        ['requests', 'Purchase requests'],
        reader && ['orders', 'Purchase orders'],
        ['items', 'Items and stock'],
        reader && ['assets', 'Asset register'],
        ['mine', 'Assets I hold'],
      ]} />
      {tab === 'requests' && <Requests stores={stores} />}
      {tab === 'orders' && <Orders stores={stores} />}
      {tab === 'items' && <Items stores={stores} />}
      {tab === 'assets' && <Assets stores={stores} />}
      {tab === 'mine' && <MyAssets />}
    </>
  )
}

function Requests({ stores }) {
  const { hasRole, user } = useAuth()
  const [status, setStatus] = useState('')
  const list = useApi(`/procurement/requests${status ? `?status=${status}` : ''}`)
  const [modal, setModal] = useState(null)
  const act = useAction()
  const canDecide = (r) => r.status === 'SUBMITTED' && r.requestedBy !== user.username && hasRole('ADMIN', 'HOD')
  const approve = (r) => act.run(() => api(`/procurement/requests/${r.id}/approve`, { method: 'POST', body: {} }), () => { list.reload(); return `${r.requestNo} approved.` })
  return (
    <>
      <div className="toolbar">
        <select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status" style={{ maxWidth: 180 }}>
          <option value="">All</option><option>SUBMITTED</option><option>APPROVED</option><option>REJECTED</option><option>ORDERED</option>
        </select>
        <span className="spacer" />
        {hasRole('ADMIN', 'STORES', 'HOD', 'DEAN', 'FACULTY', 'REGISTRAR') && <button className="primary" onClick={() => setModal({ kind: 'new' })}>New purchase request</button>}
      </div>
      <Alert>{act.error || list.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <table>
        <thead><tr><th>Request</th><th>Department</th><th>Purpose</th><th>Estimated</th><th>Raised by</th><th>Status</th><th /></tr></thead>
        <tbody>
          {(list.data ?? []).map((r) => (
            <tr key={r.id}>
              <td><button className="link" onClick={() => setModal({ kind: 'view', id: r.id })}>{r.requestNo}</button></td>
              <td>{r.departmentCode}</td><td>{r.purpose}</td><td>{money(r.estimatedTotal)}</td><td>{r.requestedBy}</td>
              <td><StatusBadge value={r.status} />{r.decisionNote && <div className="muted">{r.decisionNote}</div>}</td>
              <td>
                {canDecide(r) && <><button className="link" onClick={() => approve(r)}>Approve</button>{' '}<button className="link" onClick={() => setModal({ kind: 'reject', r })}>Reject</button></>}
                {stores && r.status === 'APPROVED' && <button className="link" onClick={() => setModal({ kind: 'order', id: r.id })}>Place order</button>}
              </td>
            </tr>
          ))}
          {list.data?.length === 0 && <tr><td colSpan={7} className="muted">No purchase requests.</td></tr>}
        </tbody>
      </table>
      {modal?.kind === 'new' && <NewRequest onClose={() => setModal(null)} onSaved={(r) => { setModal(null); list.reload(); act.setNotice(`${r.requestNo} submitted to the HOD of ${r.departmentCode}.`) }} />}
      {modal?.kind === 'view' && <RequestView id={modal.id} onClose={() => setModal(null)} />}
      {modal?.kind === 'reject' && <TextPrompt title={`Reject ${modal.r.requestNo}`} label="Reason" onClose={() => setModal(null)}
        onSubmit={async (note) => { await api(`/procurement/requests/${modal.r.id}/reject`, { method: 'POST', body: { note } }); setModal(null); list.reload() }} />}
      {modal?.kind === 'order' && <PlaceOrder requestId={modal.id} onClose={() => setModal(null)} onSaved={(o) => { setModal(null); list.reload(); act.setNotice(`${o.poNo} issued to ${o.vendorName} for ${money(o.total)}.`) }} />}
    </>
  )
}

function NewRequest({ onClose, onSaved }) {
  const items = useApi('/procurement/items')
  const [purpose, setPurpose] = useState('')
  const [lines, setLines] = useState([{ itemId: '', quantity: 1, estimatedUnitCost: '' }])
  const [error, setError] = useState(null)
  const setLine = (i, k, v) => setLines(lines.map((l, j) => (j === i ? { ...l, [k]: v } : l)))
  const submit = async (e) => {
    e.preventDefault()
    try {
      onSaved(await api('/procurement/requests', { method: 'POST', body: { purpose, lines: lines.map((l) => ({ itemId: Number(l.itemId), quantity: Number(l.quantity), estimatedUnitCost: Number(l.estimatedUnitCost) })) } }))
    } catch (err) { setError(err.message) }
  }
  return (
    <Modal title="New purchase request" onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error || items.error}</Alert>
        <Alert kind="info">The request goes to the HOD of your department for approval.</Alert>
        <label>Purpose *<input value={purpose} onChange={(e) => setPurpose(e.target.value)} required /></label>
        <table className="lines">
          <thead><tr><th>Item</th><th>Qty</th><th>Est. unit cost</th><th /></tr></thead>
          <tbody>
            {lines.map((l, i) => (
              <tr key={i}>
                <td><select value={l.itemId} onChange={(e) => setLine(i, 'itemId', e.target.value)} required aria-label="Item">
                  <option value="">Select…</option>
                  {(items.data ?? []).map((it) => <option key={it.id} value={it.id}>{it.code} – {it.name}</option>)}
                </select></td>
                <td><input type="number" min="1" value={l.quantity} onChange={(e) => setLine(i, 'quantity', e.target.value)} required aria-label="Quantity" /></td>
                <td><input type="number" min="0" step="0.01" value={l.estimatedUnitCost} onChange={(e) => setLine(i, 'estimatedUnitCost', e.target.value)} required aria-label="Estimated unit cost" /></td>
                <td>{lines.length > 1 && <button type="button" className="link" onClick={() => setLines(lines.filter((_, j) => j !== i))}>Remove</button>}</td>
              </tr>
            ))}
          </tbody>
        </table>
        <button type="button" className="link" onClick={() => setLines([...lines, { itemId: '', quantity: 1, estimatedUnitCost: '' }])}>+ Add item</button>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Submit</button></div>
      </form>
    </Modal>
  )
}

function RequestView({ id, onClose }) {
  const r = useApi(`/procurement/requests/${id}`)
  return (
    <Modal title={r.data?.requestNo ?? 'Request'} onClose={onClose}>
      <Alert>{r.error}</Alert>
      {r.data && (
        <>
          <p>{r.data.purpose} · {r.data.departmentCode} · raised by {r.data.requestedBy} · <StatusBadge value={r.data.status} /></p>
          {r.data.decidedBy && <p className="muted">Decided by {r.data.decidedBy}{r.data.decisionNote ? `: ${r.data.decisionNote}` : ''}</p>}
          <table><thead><tr><th>Item</th><th>Kind</th><th>Qty</th><th>Est. unit cost</th></tr></thead>
            <tbody>{r.data.lines.map((l) => <tr key={l.itemId}><td>{l.itemCode} – {l.itemName}</td><td>{l.kind}</td><td>{l.quantity}</td><td>{money(l.estimatedUnitCost)}</td></tr>)}</tbody>
          </table>
        </>
      )}
    </Modal>
  )
}

function PlaceOrder({ requestId, onClose, onSaved }) {
  const r = useApi(`/procurement/requests/${requestId}`)
  const vendors = useApi('/procurement/vendors')
  const [vendorId, setVendorId] = useState('')
  const [prices, setPrices] = useState({})
  const [qty, setQty] = useState({})
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    const lines = r.data.lines.map((l) => ({ itemId: l.itemId, quantity: Number(qty[l.itemId] ?? l.quantity), unitPrice: Number(prices[l.itemId] ?? l.estimatedUnitCost) }))
    try { onSaved(await api('/procurement/orders', { method: 'POST', body: { requestId, vendorId: Number(vendorId), lines } })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Order for ${r.data?.requestNo ?? ''}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error || r.error || vendors.error}</Alert>
        <label>Vendor *<select value={vendorId} onChange={(e) => setVendorId(e.target.value)} required>
          <option value="">Select…</option>
          {(vendors.data ?? []).filter((v) => v.active).map((v) => <option key={v.id} value={v.id}>{v.code} – {v.name}</option>)}
        </select></label>
        <table className="lines"><thead><tr><th>Item</th><th>Qty (max approved)</th><th>Unit price</th></tr></thead>
          <tbody>{(r.data?.lines ?? []).map((l) => (
            <tr key={l.itemId}><td>{l.itemCode}</td>
              <td><input type="number" min="1" max={l.quantity} value={qty[l.itemId] ?? l.quantity} onChange={(e) => setQty({ ...qty, [l.itemId]: e.target.value })} aria-label={`Quantity of ${l.itemCode}`} /></td>
              <td><input type="number" min="0" step="0.01" value={prices[l.itemId] ?? l.estimatedUnitCost} onChange={(e) => setPrices({ ...prices, [l.itemId]: e.target.value })} aria-label={`Unit price of ${l.itemCode}`} /></td></tr>
          ))}</tbody>
        </table>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Issue order</button></div>
      </form>
    </Modal>
  )
}

function Orders({ stores }) {
  const list = useApi('/procurement/orders')
  const [receive, setReceive] = useState(null)
  const act = useAction()
  return (
    <>
      <Alert>{list.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <table>
        <thead><tr><th>Order</th><th>Request</th><th>Department</th><th>Vendor</th><th>Total</th><th>Status</th><th /></tr></thead>
        <tbody>
          {(list.data ?? []).map((o) => (
            <tr key={o.id}><td>{o.poNo}</td><td>{o.requestNo}</td><td>{o.departmentCode}</td><td>{o.vendorName}</td><td>{money(o.total)}</td><td><StatusBadge value={o.status} /></td>
              <td>{stores && o.status !== 'RECEIVED' && <button className="link" onClick={() => setReceive(o.id)}>Receive goods</button>}</td></tr>
          ))}
          {list.data?.length === 0 && <tr><td colSpan={7} className="muted">No purchase orders.</td></tr>}
        </tbody>
      </table>
      {receive && <Receive orderId={receive} onClose={() => setReceive(null)} onSaved={(g) => {
        setReceive(null); list.reload()
        act.setNotice(`${g.grnNo} recorded.${g.assetTags.length ? ` New asset tags: ${g.assetTags.join(', ')}.` : ''}`)
      }} />}
    </>
  )
}

function Receive({ orderId, onClose, onSaved }) {
  const o = useApi(`/procurement/orders/${orderId}`)
  const [on, setOn] = useState(today)
  const [qty, setQty] = useState({})
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    const lines = Object.entries(qty).filter(([, q]) => Number(q) > 0).map(([itemId, q]) => ({ itemId: Number(itemId), quantity: Number(q) }))
    try { onSaved(await api(`/procurement/orders/${orderId}/receipts`, { method: 'POST', body: { receivedOn: on, lines } })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Receive against ${o.data?.poNo ?? ''}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error || o.error}</Alert>
        <Alert kind="info">Consumables go into stock. Each unit of an asset item gets its own tag in the register.</Alert>
        <label>Received on *<input type="date" value={on} onChange={(e) => setOn(e.target.value)} required /></label>
        <table className="lines"><thead><tr><th>Item</th><th>Kind</th><th>Ordered</th><th>Received</th><th>Receiving now</th></tr></thead>
          <tbody>{(o.data?.lines ?? []).map((l) => (
            <tr key={l.itemId}><td>{l.itemCode}</td><td>{l.kind}</td><td>{l.quantity}</td><td>{l.received}</td>
              <td><input type="number" min="0" max={l.quantity - l.received} value={qty[l.itemId] ?? ''} onChange={(e) => setQty({ ...qty, [l.itemId]: e.target.value })} disabled={l.received >= l.quantity} aria-label={`Receive ${l.itemCode}`} /></td></tr>
          ))}</tbody>
        </table>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Record receipt</button></div>
      </form>
    </Modal>
  )
}

function Items({ stores }) {
  const list = useApi('/procurement/items')
  const [modal, setModal] = useState(null)
  const act = useAction()
  return (
    <>
      {stores && <div className="toolbar"><span className="spacer" /><button onClick={() => setModal({ kind: 'vendor' })}>New vendor</button><button className="primary" onClick={() => setModal({ kind: 'item' })}>New item</button></div>}
      <Alert>{list.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <table>
        <thead><tr><th>Code</th><th>Item</th><th>Unit</th><th>Kind</th><th>In stock / in service</th><th /></tr></thead>
        <tbody>
          {(list.data ?? []).map((i) => (
            <tr key={i.id}><td>{i.code}</td><td>{i.name}</td><td>{i.unit}</td><td>{i.kind}</td>
              <td>{i.kind === 'CONSUMABLE' ? `${i.inStock} in stock` : `${i.assetsInService} in service`}</td>
              <td>{stores && i.kind === 'CONSUMABLE' && <button className="link" onClick={() => setModal({ kind: 'issue', item: i })}>Issue</button>}</td></tr>
          ))}
          {list.data?.length === 0 && <tr><td colSpan={6} className="muted">No items yet.</td></tr>}
        </tbody>
      </table>
      {modal?.kind === 'item' && <SimpleForm title="New item" path="/procurement/items" onClose={() => setModal(null)} onSaved={() => { setModal(null); list.reload() }}
        fields={[['code', 'Code'], ['name', 'Name'], ['unit', 'Unit (each, box, litre)'], ['kind', 'Kind', ['CONSUMABLE', 'ASSET']]]} />}
      {modal?.kind === 'vendor' && <SimpleForm title="New vendor" path="/procurement/vendors" onClose={() => setModal(null)} onSaved={(v) => { setModal(null); act.setNotice(`Vendor ${v.code} added.`) }}
        fields={[['code', 'Code'], ['name', 'Name'], ['gstin', 'GSTIN', null, false]]} />}
      {modal?.kind === 'issue' && <IssueStock item={modal.item} onClose={() => setModal(null)} onSaved={(i) => { setModal(null); list.reload(); act.setNotice(`Issued. ${i.inStock} ${i.unit} of ${i.code} left.`) }} />}
    </>
  )
}

/** A small create form: fields are [key, label, options?, required?]. */
export function SimpleForm({ title, path, fields, onClose, onSaved, extra = {}, numeric = [] }) {
  const [form, setForm] = useState(() => Object.fromEntries(fields.map(([k, , opts]) => [k, opts ? opts[0] : ''])))
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    const body = { ...extra }
    for (const [k, v] of Object.entries(form)) body[k] = numeric.includes(k) ? Number(v) : (v === '' ? null : v)
    try { onSaved(await api(path, { method: 'POST', body })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={title} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        {fields.map(([k, label, opts, required = true, type = 'text']) => (
          <label key={k}>{label}{required ? ' *' : ''}
            {opts ? <select value={form[k]} onChange={(e) => setForm({ ...form, [k]: e.target.value })}>{opts.map((o) => <option key={o}>{o}</option>)}</select>
              : <input type={type} value={form[k]} onChange={(e) => setForm({ ...form, [k]: e.target.value })} required={required} />}
          </label>
        ))}
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Save</button></div>
      </form>
    </Modal>
  )
}

function IssueStock({ item, onClose, onSaved }) {
  const depts = useApi('/master/departments?activeOnly=true')
  const [form, setForm] = useState({ departmentId: '', quantity: 1, note: '' })
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { onSaved(await api(`/procurement/items/${item.id}/issue`, { method: 'POST', body: { ...form, departmentId: Number(form.departmentId), quantity: Number(form.quantity) } })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Issue ${item.code} (${item.inStock} in stock)`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Department *<select value={form.departmentId} onChange={(e) => setForm({ ...form, departmentId: e.target.value })} required>
          <option value="">Select…</option>{(depts.data ?? []).map((d) => <option key={d.id} value={d.id}>{d.code} – {d.name}</option>)}
        </select></label>
        <label>Quantity *<input type="number" min="1" value={form.quantity} onChange={(e) => setForm({ ...form, quantity: e.target.value })} required /></label>
        <label>Note *<input value={form.note} onChange={(e) => setForm({ ...form, note: e.target.value })} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Issue</button></div>
      </form>
    </Modal>
  )
}

function Assets({ stores }) {
  const [status, setStatus] = useState('')
  const list = useApi(`/procurement/assets${status ? `?status=${status}` : ''}`)
  const [modal, setModal] = useState(null)
  const act = useAction()
  const post = (a, what, body) => act.run(() => api(`/procurement/assets/${a.id}/${what}`, { method: 'POST', body }), () => { setModal(null); list.reload() })
  return (
    <>
      <div className="toolbar">
        <select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status" style={{ maxWidth: 180 }}>
          <option value="">All</option><option value="IN_USE">In use</option><option value="UNDER_REPAIR">Under repair</option><option>DISPOSED</option>
        </select>
      </div>
      <Alert>{act.error || list.error}</Alert>
      <table>
        <thead><tr><th>Tag</th><th>Item</th><th>Department</th><th>Custodian</th><th>Location</th><th>Cost</th><th>Status</th><th /></tr></thead>
        <tbody>
          {(list.data ?? []).map((a) => (
            <tr key={a.id}>
              <td><button className="link" onClick={() => setModal({ kind: 'history', a })}>{a.tag}</button></td>
              <td>{a.itemName}</td><td>{a.departmentCode}</td><td>{a.custodianName ?? '–'}</td><td>{a.location ?? '–'}</td><td>{money(a.cost)}</td><td><StatusBadge value={a.status} /></td>
              <td>{stores && a.status !== 'DISPOSED' && (
                <>
                  <button className="link" onClick={() => setModal({ kind: 'transfer', a })}>Transfer</button>{' '}
                  {a.status === 'IN_USE' ? <button className="link" onClick={() => setModal({ kind: 'repair', a })}>Repair</button> : <button className="link" onClick={() => setModal({ kind: 'return', a })}>Back in use</button>}{' '}
                  <button className="link" onClick={() => setModal({ kind: 'dispose', a })}>Dispose</button>
                </>
              )}</td>
            </tr>
          ))}
          {list.data?.length === 0 && <tr><td colSpan={8} className="muted">No assets.</td></tr>}
        </tbody>
      </table>
      {modal?.kind === 'history' && <AssetHistory id={modal.a.id} onClose={() => setModal(null)} />}
      {modal?.kind === 'transfer' && <Transfer asset={modal.a} onClose={() => setModal(null)} onSaved={() => { setModal(null); list.reload() }} />}
      {(modal?.kind === 'repair' || modal?.kind === 'return') && <TextPrompt title={`${modal.kind === 'repair' ? 'Send for repair' : 'Back in use'}: ${modal.a.tag}`} label="Note"
        onClose={() => setModal(null)} onSubmit={(note) => post(modal.a, modal.kind, { note })} />}
      {modal?.kind === 'dispose' && <Dispose asset={modal.a} onClose={() => setModal(null)} onSaved={() => { setModal(null); list.reload() }} />}
    </>
  )
}

function AssetHistory({ id, onClose }) {
  const a = useApi(`/procurement/assets/${id}`)
  return (
    <Modal title={a.data?.tag ?? 'Asset'} onClose={onClose}>
      <Alert>{a.error}</Alert>
      {a.data && <>
        <p>{a.data.itemName} · received {a.data.receivedOn} on {a.data.grnNo} · <StatusBadge value={a.data.status} /></p>
        <table><thead><tr><th>Event</th><th>Detail</th><th>By</th></tr></thead>
          <tbody>{a.data.history.map((h, i) => <tr key={i}><td>{h.event}</td><td>{h.detail}</td><td>{h.createdBy}</td></tr>)}</tbody></table>
      </>}
    </Modal>
  )
}

function Transfer({ asset, onClose, onSaved }) {
  const depts = useApi('/master/departments?activeOnly=true')
  const [form, setForm] = useState({ departmentId: String(asset.departmentId), custodianId: '', location: asset.location ?? '' })
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try {
      onSaved(await api(`/procurement/assets/${asset.id}/transfer`, { method: 'POST', body: { departmentId: Number(form.departmentId), custodianId: form.custodianId ? Number(form.custodianId) : null, location: form.location || null } }))
    } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Transfer ${asset.tag}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <label>Department *<select value={form.departmentId} onChange={(e) => setForm({ ...form, departmentId: e.target.value })} required>
          {(depts.data ?? []).map((d) => <option key={d.id} value={d.id}>{d.code} – {d.name}</option>)}
        </select></label>
        <label>Custodian user id<input type="number" value={form.custodianId} onChange={(e) => setForm({ ...form, custodianId: e.target.value })} /></label>
        <label>Location<input value={form.location} onChange={(e) => setForm({ ...form, location: e.target.value })} /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Transfer</button></div>
      </form>
    </Modal>
  )
}

function Dispose({ asset, onClose, onSaved }) {
  const [form, setForm] = useState(() => ({ disposedOn: today(), reason: '' }))
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    try { onSaved(await api(`/procurement/assets/${asset.id}/dispose`, { method: 'POST', body: form })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`Dispose ${asset.tag}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <Alert kind="info">Disposal is final.</Alert>
        <label>Disposed on *<input type="date" value={form.disposedOn} onChange={(e) => setForm({ ...form, disposedOn: e.target.value })} required /></label>
        <label>Reason *<input value={form.reason} onChange={(e) => setForm({ ...form, reason: e.target.value })} required /></label>
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Dispose</button></div>
      </form>
    </Modal>
  )
}

function MyAssets() {
  const list = useApi('/procurement/assets/mine')
  return (
    <>
      <Alert>{list.error}</Alert>
      <table>
        <thead><tr><th>Tag</th><th>Item</th><th>Department</th><th>Location</th><th>Status</th></tr></thead>
        <tbody>
          {(list.data ?? []).map((a) => <tr key={a.id}><td>{a.tag}</td><td>{a.itemName}</td><td>{a.departmentCode}</td><td>{a.location ?? '–'}</td><td><StatusBadge value={a.status} /></td></tr>)}
          {list.data?.length === 0 && <tr><td colSpan={5} className="muted">You hold no university assets.</td></tr>}
        </tbody>
      </table>
    </>
  )
}
