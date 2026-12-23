import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, fmtDate, useApi } from '../components/ui'

// M10 Fees, Scholarships and Finance.
export default function Fees() {
  const { hasRole } = useAuth()
  if (hasRole('STUDENT') && !hasRole('ADMIN', 'FINANCE', 'REGISTRAR', 'AUDITOR')) return <MyFees />
  return <FinanceDesk canEdit={hasRole('ADMIN', 'FINANCE')} />
}

function FinanceDesk({ canEdit }) {
  const programs = useApi('/master/programs?activeOnly=true')
  const years = useApi('/master/academic-years?activeOnly=true')
  const [f, setF] = useState({ programId: '', academicYearId: '', semester: 1, status: '' })
  const ready = f.programId && f.academicYearId
  const structure = useApi(ready ? `/finance/structure?programId=${f.programId}&academicYearId=${f.academicYearId}&semester=${f.semester}` : null)
  const invoices = useApi(ready ? `/finance/invoices?programId=${f.programId}&academicYearId=${f.academicYearId}${f.status ? `&status=${f.status}` : ''}` : null)
  const [item, setItem] = useState({ component: '', amount: '' })
  const [open, setOpen] = useState(null)
  const [error, setError] = useState(null)
  const [notice, setNotice] = useState(null)
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value })
  const addItem = async (e) => {
    e.preventDefault(); setError(null)
    try { await api('/finance/structure', { method: 'POST', body: { programId: Number(f.programId), academicYearId: Number(f.academicYearId), semester: Number(f.semester), component: item.component, amount: Number(item.amount) } }); setItem({ component: '', amount: '' }); structure.reload() }
    catch (err) { setError(err.message) }
  }
  const generate = async () => {
    setError(null)
    try { const r = await api('/finance/invoices/generate', { method: 'POST', body: { programId: Number(f.programId), academicYearId: Number(f.academicYearId), semester: Number(f.semester) } }); setNotice(`${r.issued} invoices issued (${r.alreadyInvoiced} already had one), ${r.invoiceTotal} each.`); invoices.reload() }
    catch (err) { setError(err.message) }
  }
  return (
    <>
      <h2>Fees</h2>
      <div className="toolbar">
        <select value={f.programId} onChange={set('programId')} aria-label="Program" style={{ maxWidth: 320 }}>
          <option value="">Program…</option>
          {(programs.data ?? []).map((p) => <option key={p.id} value={p.id}>{p.code} – {p.name}</option>)}
        </select>
        <select value={f.academicYearId} onChange={set('academicYearId')} aria-label="Academic year" style={{ maxWidth: 180 }}>
          <option value="">Year…</option>
          {(years.data ?? []).map((y) => <option key={y.id} value={y.id}>{y.code}</option>)}
        </select>
        <label className="inline">Semester <input type="number" min="1" max="14" value={f.semester} onChange={set('semester')} style={{ width: 70 }} /></label>
      </div>
      <Alert>{error || structure.error || invoices.error}</Alert>
      <Alert kind="info">{notice}</Alert>
      {ready && (
        <>
          <h3>Fee structure</h3>
          <table>
            <thead><tr><th>Component</th><th>Amount</th></tr></thead>
            <tbody>
              {(structure.data ?? []).map((i) => <tr key={i.id}><td>{i.component}</td><td>{i.amount}</td></tr>)}
              {structure.data?.length === 0 && <tr><td colSpan={2} className="muted">No fee components set.</td></tr>}
            </tbody>
          </table>
          {canEdit && (
            <form className="toolbar" onSubmit={addItem}>
              <input placeholder="Component, e.g. Tuition" value={item.component} onChange={(e) => setItem({ ...item, component: e.target.value })} required aria-label="Component" />
              <input type="number" min="0.01" step="0.01" placeholder="Amount" value={item.amount} onChange={(e) => setItem({ ...item, amount: e.target.value })} required aria-label="Amount" style={{ width: 140 }} />
              <button>Add component</button>
              <span className="spacer" />
              <button type="button" className="primary" onClick={generate} disabled={!structure.data?.length}>Issue invoices</button>
            </form>
          )}
          <h3>Invoices</h3>
          <div className="toolbar">
            <select value={f.status} onChange={set('status')} aria-label="Status" style={{ maxWidth: 180 }}>
              <option value="">All</option><option>UNPAID</option><option>PARTIAL</option><option>PAID</option>
            </select>
          </div>
          <InvoiceTable rows={invoices.data ?? []} onOpen={setOpen} />
        </>
      )}
      {open && <InvoiceModal id={open} canEdit={canEdit} onClose={() => { setOpen(null); invoices.reload() }} />}
    </>
  )
}

function InvoiceTable({ rows, onOpen }) {
  return (
    <table>
      <thead><tr><th>Invoice</th><th>Student</th><th>Year</th><th>Sem</th><th>Total</th><th>Concessions</th><th>Paid</th><th>Balance</th><th>Status</th></tr></thead>
      <tbody>
        {rows.map((i) => (
          <tr key={i.id}>
            <td><button className="link" onClick={() => onOpen(i.id)}>{i.invoiceNo}</button></td><td>{i.rollNo} {i.fullName}</td><td>{i.academicYear}</td><td>{i.semester}</td>
            <td>{i.total}</td><td>{i.concessions}</td><td>{i.paid}</td><td><strong>{i.balance}</strong></td><td><StatusBadge value={i.status} /></td>
          </tr>
        ))}
        {rows.length === 0 && <tr><td colSpan={9} className="muted">No invoices.</td></tr>}
      </tbody>
    </table>
  )
}

function InvoiceModal({ id, canEdit, onClose }) {
  const inv = useApi(`/finance/invoices/${id}`)
  const [pay, setPay] = useState({ amount: '', mode: 'UPI', reference: '' })
  const [con, setCon] = useState({ amount: '', reason: '' })
  const [error, setError] = useState(null)
  const [notice, setNotice] = useState(null)
  const d = inv.data
  const post = async (path, body, msg) => {
    setError(null); setNotice(null)
    try { const r = await api(`/finance/invoices/${id}/${path}`, { method: 'POST', body }); setNotice(msg(r)); inv.reload() } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={d ? `${d.invoiceNo} · ${d.rollNo}` : 'Invoice'} onClose={onClose}>
      <Alert>{error || inv.error}</Alert>
      <Alert kind="info">{notice}</Alert>
      {d && (
        <>
          <p>{d.fullName} · {d.academicYear} semester {d.semester} · <StatusBadge value={d.status} /> · balance <strong>{d.balance}</strong></p>
          <table>
            <tbody>
              {d.lines.map((l) => <tr key={l.component}><td>{l.component}</td><td>{l.amount}</td></tr>)}
              {d.concessions.map((c, i) => <tr key={`c${i}`}><td>Concession: {c.reason}</td><td>−{c.amount}</td></tr>)}
              {d.payments.map((p) => <tr key={p.receiptNo}><td>Payment {p.receiptNo} · {p.mode} · {p.reference} · {fmtDate(p.receivedAt)}</td><td>−{p.amount}</td></tr>)}
            </tbody>
          </table>
          {canEdit && Number(d.balance) > 0 && (
            <>
              <form className="toolbar" onSubmit={(e) => { e.preventDefault(); post('payments', { ...pay, amount: Number(pay.amount) }, (r) => `Payment recorded, receipt ${r.receiptNo}.`) }}>
                <input type="number" min="0.01" step="0.01" placeholder="Amount" value={pay.amount} onChange={(e) => setPay({ ...pay, amount: e.target.value })} required aria-label="Payment amount" style={{ width: 120 }} />
                <select value={pay.mode} onChange={(e) => setPay({ ...pay, mode: e.target.value })} aria-label="Mode" style={{ width: 150 }}>
                  {['UPI', 'BANK_TRANSFER', 'CARD', 'CASH', 'DD'].map((m) => <option key={m}>{m}</option>)}
                </select>
                <input placeholder="Reference" value={pay.reference} onChange={(e) => setPay({ ...pay, reference: e.target.value })} required aria-label="Reference" />
                <button className="primary">Record payment</button>
              </form>
              <form className="toolbar" onSubmit={(e) => { e.preventDefault(); post('concessions', { ...con, amount: Number(con.amount) }, () => 'Concession recorded.') }}>
                <input type="number" min="0.01" step="0.01" placeholder="Amount" value={con.amount} onChange={(e) => setCon({ ...con, amount: e.target.value })} required aria-label="Concession amount" style={{ width: 120 }} />
                <input placeholder="Reason, e.g. Merit scholarship" value={con.reason} onChange={(e) => setCon({ ...con, reason: e.target.value })} required aria-label="Reason" />
                <button>Grant concession</button>
              </form>
            </>
          )}
        </>
      )}
    </Modal>
  )
}

function MyFees() {
  const mine = useApi('/finance/invoices/me')
  const [open, setOpen] = useState(null)
  return (
    <>
      <h2>My fees</h2>
      <Alert>{mine.error}</Alert>
      <InvoiceTable rows={mine.data ?? []} onOpen={setOpen} />
      {open && <InvoiceModal id={open} canEdit={false} onClose={() => setOpen(null)} />}
    </>
  )
}
