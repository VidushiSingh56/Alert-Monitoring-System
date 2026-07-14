import { useEffect, useState, useCallback } from 'react';
import { api } from '../api';
import { severityClass, statusClass, formatDate } from '../format';

const STATUSES = ['', 'OPEN', 'ACK', 'RESOLVED'];
const SEVERITIES = ['', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];

export default function Alerts() {
  const [alerts, setAlerts] = useState([]);
  const [status, setStatus] = useState('');
  const [severity, setSeverity] = useState('');
  const [error, setError] = useState(null);

  const load = useCallback(() => {
    api.listAlerts({ status, severity }).then(setAlerts).catch((e) => setError(e.message));
  }, [status, severity]);

  useEffect(() => { load(); }, [load]);

  const ack = async (id) => { try { await api.acknowledgeAlert(id); load(); } catch (e) { setError(e.message); } };
  const resolve = async (id) => { try { await api.resolveAlert(id); load(); } catch (e) { setError(e.message); } };

  return (
    <div>
      <div className="page-head">
        <h1>Alerts</h1>
        <button className="btn" onClick={load}>Refresh</button>
      </div>
      {error && <div className="error-banner">{error}</div>}

      <div className="panel">
        <div className="filters">
          <label>Status
            <select value={status} onChange={(e) => setStatus(e.target.value)}>
              {STATUSES.map((s) => <option key={s} value={s}>{s || 'All'}</option>)}
            </select>
          </label>
          <label>Severity
            <select value={severity} onChange={(e) => setSeverity(e.target.value)}>
              {SEVERITIES.map((s) => <option key={s} value={s}>{s || 'All'}</option>)}
            </select>
          </label>
        </div>

        <table className="table">
          <thead>
            <tr><th>ID</th><th>Rule</th><th>Severity</th><th>Status</th><th>Message</th><th>Created</th><th>Actions</th></tr>
          </thead>
          <tbody>
            {alerts.length === 0 && <tr><td colSpan="7" className="muted">No alerts match.</td></tr>}
            {alerts.map((a) => (
              <tr key={a.id}>
                <td>{a.id}</td>
                <td>#{a.ruleId}</td>
                <td><span className={severityClass(a.severity)}>{a.severity}</span></td>
                <td><span className={statusClass(a.status)}>{a.status}</span></td>
                <td>{a.message}</td>
                <td className="muted">{formatDate(a.createdAt)}</td>
                <td className="actions">
                  {a.status === 'OPEN' && <button className="btn" onClick={() => ack(a.id)}>Acknowledge</button>}
                  {a.status !== 'RESOLVED' && <button className="btn btn-primary" onClick={() => resolve(a.id)}>Resolve</button>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
