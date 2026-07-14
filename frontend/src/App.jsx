import { NavLink, Routes, Route, Navigate } from 'react-router-dom';
import Dashboard from './pages/Dashboard';
import Rules from './pages/Rules';
import EventSimulator from './pages/EventSimulator';
import Alerts from './pages/Alerts';
import Notifications from './pages/Notifications';
import NotificationBell from './NotificationBell';

const NAV = [
  { to: '/dashboard', label: 'Dashboard', icon: '📊' },
  { to: '/rules', label: 'Rules', icon: '📐' },
  { to: '/simulator', label: 'Event Simulator', icon: '⚡' },
  { to: '/alerts', label: 'Alerts', icon: '🚨' },
  { to: '/notifications', label: 'Notifications', icon: '🔔' },
];

export default function App() {
  return (
    <div className="layout">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-dot" /> AlertMon
        </div>
        <nav>
          {NAV.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) => (isActive ? 'nav-link active' : 'nav-link')}
            >
              <span className="nav-icon">{item.icon}</span>
              {item.label}
            </NavLink>
          ))}
        </nav>
        <NotificationBell />
        <div className="sidebar-foot">mini-Datadog · local</div>
      </aside>

      <main className="content">
        <Routes>
          <Route path="/" element={<Navigate to="/dashboard" replace />} />
          <Route path="/dashboard" element={<Dashboard />} />
          <Route path="/rules" element={<Rules />} />
          <Route path="/simulator" element={<EventSimulator />} />
          <Route path="/alerts" element={<Alerts />} />
          <Route path="/notifications" element={<Notifications />} />
          <Route path="*" element={<Navigate to="/dashboard" replace />} />
        </Routes>
      </main>
    </div>
  );
}
