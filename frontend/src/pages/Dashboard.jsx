import { Link } from 'react-router-dom'
import { useAuth } from '../auth'
import { useApi } from '../components/ui'

export default function Dashboard() {
  const { user } = useAuth()
  const summary = useApi('/master/summary')
  const inbox = useApi('/workflow/requests/inbox')
  const year = useApi('/master/academic-years/current')

  const tiles = [
    ['Campuses', summary.data?.campuses, '/master/campuses'],
    ['Schools', summary.data?.schools, '/master/schools'],
    ['Departments', summary.data?.departments, '/master/departments'],
    ['Programs', summary.data?.programs, '/master/programs'],
    ['Courses', summary.data?.courses, '/master/courses'],
    ['Awaiting my approval', inbox.data?.length, '/approvals'],
  ]

  return (
    <>
      <h2>Welcome, {user.fullName}</h2>
      <p className="muted">
        Roles: {user.roles.map((r) => r.name).join(', ')}
        {' · '}Current academic year: <strong>{year.data?.code ?? 'not set'}</strong>
      </p>
      <div className="tiles">
        {tiles.map(([label, value, to]) => (
          <Link key={label} to={to} className="tile">
            <div className="tile-value">{value ?? '–'}</div>
            <div className="tile-label">{label}</div>
          </Link>
        ))}
      </div>
    </>
  )
}
