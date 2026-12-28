import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Alert, Modal, StatusBadge, Tabs, today, useAction, useApi } from '../components/ui'
import { SimpleForm } from './Procurement'

// M13 Library Management.
export default function Library() {
  const { hasRole } = useAuth()
  const desk = hasRole('ADMIN', 'LIBRARIAN')
  const [tab, setTab] = useState(desk ? 'desk' : 'mine')
  return (
    <>
      <h2>Library</h2>
      <Tabs value={tab} onChange={setTab} tabs={[
        desk && ['desk', 'Issue and return'],
        ['catalogue', 'Catalogue'],
        desk && ['fines', 'Fines'],
        ['mine', 'My library'],
      ]} />
      {tab === 'desk' && <Desk />}
      {tab === 'catalogue' && <Catalogue desk={desk} />}
      {tab === 'fines' && <Fines />}
      {tab === 'mine' && <MyLibrary />}
    </>
  )
}

function Desk() {
  const loans = useApi('/library/loans?open=true')
  const [q, setQ] = useState('')
  const [who, setWho] = useState(null)
  const [found, setFound] = useState(null)
  const [form, setForm] = useState(() => ({ accessionNo: '', issuedOn: today() }))
  const [back, setBack] = useState(null)
  const act = useAction()
  const search = (e) => { e.preventDefault(); act.run(() => api(`/library/borrowers?q=${encodeURIComponent(q)}`), setFound) }
  const issue = (e) => {
    e.preventDefault()
    act.run(() => api('/library/loans', { method: 'POST', body: { ...form, userId: who.id } }),
      (l) => { loans.reload(); setForm({ ...form, accessionNo: '' }); return `${l.accessionNo} "${l.title}" issued to ${l.borrower}, due ${l.dueOn}.` })
  }
  return (
    <>
      <Alert>{act.error || loans.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <div className="split">
        <div className="card">
          <h3>Issue a book</h3>
          <form className="toolbar" onSubmit={search}>
            <input placeholder="Borrower name, username or roll no." value={q} onChange={(e) => setQ(e.target.value)} aria-label="Find borrower" required />
            <button>Find</button>
          </form>
          {found && !who && (
            <table><tbody>
              {found.map((u) => <tr key={u.id}><td>{u.fullName}</td><td>{u.rollNo ?? u.username}</td><td>{u.userType}</td><td>{u.openLoans} on loan</td>
                <td><button className="link" onClick={() => setWho(u)}>Choose</button></td></tr>)}
              {found.length === 0 && <tr><td className="muted">No one found.</td></tr>}
            </tbody></table>
          )}
          {who && (
            <form className="form" onSubmit={issue}>
              <p>Borrower: <strong>{who.fullName}</strong> ({who.userType.toLowerCase()}) <button type="button" className="link" onClick={() => { setWho(null); setFound(null) }}>change</button></p>
              <label>Accession no. *<input value={form.accessionNo} onChange={(e) => setForm({ ...form, accessionNo: e.target.value })} required /></label>
              <label>Issued on *<input type="date" value={form.issuedOn} onChange={(e) => setForm({ ...form, issuedOn: e.target.value })} required /></label>
              <div className="form-actions"><button className="primary">Issue</button></div>
            </form>
          )}
        </div>
        <div className="card">
          <h3>Books out ({loans.data?.length ?? 0})</h3>
          <table>
            <thead><tr><th>Copy</th><th>Title</th><th>Borrower</th><th>Due</th><th /></tr></thead>
            <tbody>
              {(loans.data ?? []).map((l) => (
                <tr key={l.id}><td>{l.accessionNo}</td><td>{l.title}</td><td>{l.borrower}</td>
                  <td>{l.dueOn < today() ? <StatusBadge value="OVERDUE" /> : null} {l.dueOn}</td>
                  <td><button className="link" onClick={() => setBack({ kind: 'return', l })}>Return</button>{' '}<button className="link" onClick={() => setBack({ kind: 'lost', l })}>Lost</button></td></tr>
              ))}
              {loans.data?.length === 0 && <tr><td colSpan={5} className="muted">Nothing on loan.</td></tr>}
            </tbody>
          </table>
        </div>
      </div>
      {back && <ReturnForm kind={back.kind} loan={back.l} onClose={() => setBack(null)} onSaved={(l) => {
        setBack(null); loans.reload()
        const parts = [`${l.accessionNo} ${back.kind === 'lost' ? 'recorded as lost' : 'returned'}.`]
        if (l.fine) parts.push(`Fine ${l.fine.amount}: ${l.fine.reason}.`)
        if (l.copyStatus === 'ON_HOLD') parts.push('Keep this copy aside: someone is waiting for it.')
        act.setNotice(parts.join(' '))
      }} />}
    </>
  )
}

function ReturnForm({ kind, loan, onClose, onSaved }) {
  const [on, setOn] = useState(today)
  const [cost, setCost] = useState('')
  const [error, setError] = useState(null)
  const submit = async (e) => {
    e.preventDefault()
    const body = kind === 'lost' ? { reportedOn: on, replacementCost: Number(cost) } : { returnedOn: on }
    try { onSaved(await api(`/library/loans/${loan.id}/${kind}`, { method: 'POST', body })) } catch (err) { setError(err.message) }
  }
  return (
    <Modal title={`${kind === 'lost' ? 'Lost' : 'Return'}: ${loan.accessionNo}`} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <Alert>{error}</Alert>
        <p>{loan.title}, borrowed by {loan.borrower}, due {loan.dueOn}.</p>
        <label>{kind === 'lost' ? 'Reported on' : 'Returned on'} *<input type="date" value={on} onChange={(e) => setOn(e.target.value)} required /></label>
        {kind === 'lost' && <label>Replacement cost *<input type="number" min="1" step="0.01" value={cost} onChange={(e) => setCost(e.target.value)} required /></label>}
        <div className="form-actions"><button type="button" onClick={onClose}>Cancel</button><button className="primary">Save</button></div>
      </form>
    </Modal>
  )
}

function Catalogue({ desk }) {
  const { hasRole } = useAuth()
  const [q, setQ] = useState('')
  const [term, setTerm] = useState('')
  const list = useApi(`/library/titles${term ? `?q=${encodeURIComponent(term)}` : ''}`)
  const [modal, setModal] = useState(null)
  const act = useAction()
  const hold = (t) => act.run(() => api('/library/holds', { method: 'POST', body: { titleId: t.id } }), (h) => { list.reload(); return `You are number ${h.position} in the queue for "${h.title}".` })
  return (
    <>
      <form className="toolbar" onSubmit={(e) => { e.preventDefault(); setTerm(q) }}>
        <input placeholder="Title, author or ISBN" value={q} onChange={(e) => setQ(e.target.value)} aria-label="Search catalogue" />
        <button>Search</button>
        <span className="spacer" />
        {desk && <button className="primary" onClick={(e) => { e.preventDefault(); setModal({ kind: 'title' }) }}>New title</button>}
      </form>
      <Alert>{act.error || list.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <table>
        <thead><tr><th>Title</th><th>Authors</th><th>ISBN</th><th>On shelf</th><th>Waiting</th><th /></tr></thead>
        <tbody>
          {(list.data ?? []).map((t) => (
            <tr key={t.id}><td>{t.title}</td><td>{t.authors}</td><td>{t.isbn}</td><td>{t.available} of {t.inCirculation}</td><td>{t.waiting}</td>
              <td>
                {desk && <button className="link" onClick={() => setModal({ kind: 'copy', t })}>Add copy</button>}
                {!desk && hasRole('STUDENT', 'FACULTY', 'STAFF', 'HOD') && t.available === 0 && t.inCirculation > 0 && <button className="link" onClick={() => hold(t)}>Join queue</button>}
              </td></tr>
          ))}
          {list.data?.length === 0 && <tr><td colSpan={6} className="muted">No titles found.</td></tr>}
        </tbody>
      </table>
      {modal?.kind === 'title' && <SimpleForm title="New title" path="/library/titles" numeric={['year']} onClose={() => setModal(null)} onSaved={() => { setModal(null); list.reload() }}
        fields={[['isbn', 'ISBN'], ['title', 'Title'], ['authors', 'Authors'], ['publisher', 'Publisher', null, false], ['year', 'Year', null, false, 'number']]} />}
      {modal?.kind === 'copy' && <SimpleForm title={`Add a copy of "${modal.t.title}"`} path={`/library/titles/${modal.t.id}/copies`} onClose={() => setModal(null)} onSaved={() => { setModal(null); list.reload() }}
        fields={[['accessionNo', 'Accession no.'], ['shelf', 'Shelf', null, false]]} />}
    </>
  )
}

function Fines() {
  const list = useApi('/library/fines?unpaid=true')
  const act = useAction()
  const pay = (f) => act.run(() => api(`/library/fines/${f.id}/pay`, { method: 'POST' }), (r) => { list.reload(); return `Receipt ${r.receiptNo} for ${r.amount}.` })
  return (
    <>
      <Alert>{act.error || list.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      <table>
        <thead><tr><th>Borrower</th><th>Reason</th><th>Amount</th><th /></tr></thead>
        <tbody>
          {(list.data ?? []).map((f) => <tr key={f.id}><td>{f.borrower}</td><td>{f.reason}</td><td>{f.amount}</td><td><button className="link" onClick={() => pay(f)}>Record payment</button></td></tr>)}
          {list.data?.length === 0 && <tr><td colSpan={4} className="muted">No unpaid fines.</td></tr>}
        </tbody>
      </table>
    </>
  )
}

function MyLibrary() {
  const me = useApi('/library/loans/me')
  const act = useAction()
  const renew = (l) => act.run(() => api(`/library/loans/${l.id}/renew`, { method: 'POST', body: { renewedOn: today() } }), (r) => { me.reload(); return `Renewed. Now due ${r.dueOn}.` })
  const cancel = (h) => act.run(() => api(`/library/holds/${h.id}/cancel`, { method: 'POST' }), () => { me.reload() })
  const d = me.data
  const open = (d?.loans ?? []).filter((l) => !l.returnedOn)
  return (
    <>
      <Alert>{act.error || me.error}</Alert>
      <Alert kind="success">{act.notice}</Alert>
      {d && Number(d.unpaidFines) > 0 && <Alert>You have unpaid library fines of {d.unpaidFines}. Pay them at the library desk before borrowing again.</Alert>}
      <h3>On loan</h3>
      <table>
        <thead><tr><th>Title</th><th>Copy</th><th>Borrowed</th><th>Due</th><th /></tr></thead>
        <tbody>
          {open.map((l) => <tr key={l.id}><td>{l.title}</td><td>{l.accessionNo}</td><td>{l.issuedOn}</td>
            <td>{l.dueOn < today() ? <StatusBadge value="OVERDUE" /> : null} {l.dueOn}</td>
            <td>{!l.renewed && l.dueOn >= today() && <button className="link" onClick={() => renew(l)}>Renew</button>}{l.renewed && <span className="muted">renewed</span>}</td></tr>)}
          {d && open.length === 0 && <tr><td colSpan={5} className="muted">No books on loan.</td></tr>}
        </tbody>
      </table>
      <h3>Waiting for</h3>
      <table>
        <thead><tr><th>Title</th><th>Status</th><th /></tr></thead>
        <tbody>
          {(d?.holds ?? []).map((h) => <tr key={h.id}><td>{h.title}</td>
            <td>{h.status === 'READY' ? <><StatusBadge value="READY" /> collect {h.accessionNo} at the desk</> : `Number ${h.position} in the queue`}</td>
            <td><button className="link" onClick={() => cancel(h)}>Leave queue</button></td></tr>)}
          {d?.holds?.length === 0 && <tr><td colSpan={3} className="muted">You are not waiting for any book.</td></tr>}
        </tbody>
      </table>
      <h3>Fines</h3>
      <table>
        <thead><tr><th>Reason</th><th>Amount</th><th>Paid</th></tr></thead>
        <tbody>
          {(d?.fines ?? []).map((f) => <tr key={f.id}><td>{f.reason}</td><td>{f.amount}</td><td>{f.receiptNo ?? <StatusBadge value="UNPAID" />}</td></tr>)}
          {d?.fines?.length === 0 && <tr><td colSpan={3} className="muted">No fines.</td></tr>}
        </tbody>
      </table>
    </>
  )
}
