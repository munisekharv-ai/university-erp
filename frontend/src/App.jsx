import { Navigate, NavLink, Route, Routes } from 'react-router-dom'
import { useAuth } from './auth'
import Login from './pages/Login'
import Dashboard from './pages/Dashboard'
import MasterData from './pages/MasterData'
import Users from './pages/Users'
import Approvals from './pages/Approvals'
import AuditLog from './pages/AuditLog'
import Profile from './pages/Profile'
import Examinations from './pages/Examinations'
import Evaluation from './pages/Evaluation'
import Results from './pages/Results'
import MyResults from './pages/MyResults'
import Admissions from './pages/Admissions'
import Students, { MyRecord } from './pages/Students'
import Curriculum from './pages/Curriculum'
import Registration from './pages/Registration'
import Timetable from './pages/Timetable'
import Attendance from './pages/Attendance'
import Lms from './pages/Lms'
import Fees from './pages/Fees'
import Employees from './pages/Employees'
import Procurement from './pages/Procurement'
import Library from './pages/Library'
import Campus from './pages/Campus'
import Support from './pages/Support'
import Transport from './pages/Transport'

export default function App() {
  const { user, loading, logout, hasRole } = useAuth()
  if (loading) return <div className="center">Loading…</div>
  if (!user) return <Login />
  // TKT-0001: an administrator-set password must be replaced before anything else.
  if (user.mustChangePassword) {
    return (
      <div className="login-page">
        <div className="card login-card" style={{ width: 460 }}>
          <Profile required />
          <button className="link" onClick={logout}>Sign out</button>
        </div>
      </div>
    )
  }

  const nav = [
    { to: '/', label: 'Dashboard', show: true },
    { to: '/master', label: 'Master data', show: true },
    { to: '/approvals', label: 'Approvals', show: true },
    { to: '/admissions', label: 'Admissions', show: hasRole('ADMIN', 'REGISTRAR', 'ADMISSIONS', 'DEAN', 'HOD', 'AUDITOR') },
    { to: '/students', label: 'Students', show: hasRole('ADMIN', 'REGISTRAR', 'ADMISSIONS', 'HOD', 'DEAN', 'AUDITOR', 'COE') },
    { to: '/curriculum', label: 'Curriculum', show: hasRole('ADMIN', 'REGISTRAR', 'HOD', 'DEAN') },
    { to: '/registration', label: 'Course registration', show: hasRole('ADMIN', 'REGISTRAR', 'HOD', 'DEAN', 'FACULTY', 'AUDITOR', 'COE') },
    { to: '/timetable', label: 'Timetable', show: true },
    { to: '/attendance', label: hasRole('STUDENT') && !hasRole('FACULTY', 'ADMIN', 'REGISTRAR', 'HOD') ? 'My attendance' : 'Attendance', show: hasRole('ADMIN', 'REGISTRAR', 'HOD', 'DEAN', 'FACULTY', 'AUDITOR', 'STUDENT') },
    { to: '/lms', label: 'LMS sync', show: hasRole('ADMIN', 'REGISTRAR', 'HOD', 'DEAN', 'FACULTY', 'AUDITOR') },
    { to: '/fees', label: hasRole('STUDENT') && !hasRole('ADMIN', 'FINANCE', 'REGISTRAR', 'AUDITOR') ? 'My fees' : 'Fees', show: hasRole('ADMIN', 'FINANCE', 'REGISTRAR', 'AUDITOR', 'STUDENT') },
    { to: '/employees', label: 'Employees', show: hasRole('ADMIN', 'HR', 'HOD', 'DEAN', 'AUDITOR') },
    { to: '/procurement', label: 'Procurement and assets', show: hasRole('ADMIN', 'STORES', 'HOD', 'DEAN', 'FACULTY', 'REGISTRAR', 'FINANCE', 'AUDITOR') },
    { to: '/library', label: 'Library', show: true },
    { to: '/campus', label: 'Campus services', show: true },
    { to: '/support', label: 'Student support', show: hasRole('STUDENT', 'HOD', 'COE', 'FINANCE', 'CAMPUS', 'GRIEVANCE', 'COUNSELLOR', 'ADMIN', 'AUDITOR') },
    { to: '/transport', label: 'Transport', show: hasRole('STUDENT', 'ADMIN', 'TRANSPORT') },
    { to: '/my-record', label: 'My record', show: hasRole('STUDENT') },
    { to: '/exams', label: 'Examinations', show: hasRole('ADMIN', 'COE', 'REGISTRAR', 'AUDITOR', 'HOD', 'DEAN') },
    { to: '/evaluation', label: 'My evaluation', show: hasRole('EVALUATOR') },
    { to: '/results', label: 'Results', show: hasRole('ADMIN', 'COE', 'REGISTRAR', 'AUDITOR', 'HOD', 'DEAN') },
    { to: '/my-results', label: 'My results', show: hasRole('STUDENT') },
    { to: '/users', label: 'Users & roles', show: hasRole('ADMIN') },
    { to: '/audit', label: 'Audit trail', show: hasRole('ADMIN', 'AUDITOR') },
  ]

  return (
    <div className="shell">
      <aside className="sidebar">
        <div className="brand">University ERP</div>
        <nav>
          {nav.filter((n) => n.show).map((n) => (
            <NavLink key={n.to} to={n.to} end={n.to === '/'}>{n.label}</NavLink>
          ))}
        </nav>
        <div className="sidebar-foot">
          <NavLink to="/profile">{user.fullName}</NavLink>
          <button className="link" onClick={logout}>Sign out</button>
        </div>
      </aside>
      <main className="content">
        <Routes>
          <Route path="/" element={<Dashboard />} />
          <Route path="/master/:entity?" element={<MasterData />} />
          <Route path="/approvals" element={<Approvals />} />
          <Route path="/users" element={hasRole('ADMIN') ? <Users /> : <Navigate to="/" />} />
          <Route path="/audit" element={hasRole('ADMIN', 'AUDITOR') ? <AuditLog /> : <Navigate to="/" />} />
          <Route path="/admissions" element={<Admissions />} />
          <Route path="/students" element={<Students />} />
          <Route path="/curriculum" element={<Curriculum />} />
          <Route path="/registration" element={<Registration />} />
          <Route path="/timetable" element={<Timetable />} />
          <Route path="/attendance" element={<Attendance />} />
          <Route path="/lms" element={<Lms />} />
          <Route path="/fees" element={<Fees />} />
          <Route path="/employees" element={<Employees />} />
          <Route path="/procurement" element={<Procurement />} />
          <Route path="/library" element={<Library />} />
          <Route path="/campus" element={<Campus />} />
          <Route path="/support" element={<Support />} />
          <Route path="/transport" element={<Transport />} />
          <Route path="/my-record" element={<MyRecord />} />
          <Route path="/exams/:examId?" element={<Examinations />} />
          <Route path="/evaluation" element={<Evaluation />} />
          <Route path="/results" element={<Results />} />
          <Route path="/my-results" element={<MyResults />} />
          <Route path="/profile" element={<Profile />} />
          <Route path="*" element={<Navigate to="/" />} />
        </Routes>
      </main>
    </div>
  )
}
