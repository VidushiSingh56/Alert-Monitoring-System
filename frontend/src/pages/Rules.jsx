import { useEffect, useState, useCallback } from 'react';
import { api } from '../api';
import { severityClass, formatDate } from '../format';

const SEVERITIES = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];
const EMPTY = { name: '', eventType: '', threshold: 3, windowMinutes: 5, severity: 'HIGH' };

export default function Rules() {
  const [rules, setRules] = useState([]);
  const [includeInactive, setIncludeInactive] = useState(false);
  const [form, setForm] = useState(EMPTY);
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    api.listRules(includeInactive).then(setRules).catch((e) => setError(e.message));
  }, [includeInactive]);

  useEffect(() => { load(); }, [load]);

  const submit = async (e) => {
    e.preventDefault();
    setError(null);
    setBusy(true);
    try {
      await api.createRule({
        name: form.name,
        eventType: form.eventType,
        threshold: Number(form.threshold),
        windowMinutes: Number(form.windowMinutes),
        severity: form.severity,
      });
      setForm(EMPTY);
      load();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  const remove = async (id) => {
    if (!confirm(`Disable (soft-delete) rule #${id}?`)) return;
    try { await api.deleteRule(id); load(); } catch (e) { setError(e.message); }
  };

  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));

  return (
    <div>
      <div className="page-head"><h1>Rules</h1></div>
      {error && <div className="error-banner">{error}</div>}

      <div className="panel">
        <h2>Create Rule</h2>
        <form className="form-grid" onSubmit={submit}>
          <label>Name<input value={form.name} onChange={set('name')} placeholder="HighPaymentDeclines" required /></label>
          <label>Event Type<input value={form.eventType} onChange={set('eventType')} placeholder="PAYMENT_DECLINED" required /></label>
          <label>Threshold<input type="number" min="1" value={form.threshold} onChange={set('threshold')} required /></label>
          <label>Window (min)<input type="number" min="1" value={form.windowMinutes} onChange={set('windowMinutes')} required /></label>
          <label>Severity
            <select value={form.severity} onChange={set('severity')}>
              {SEVERITIES.map((s) => <option key={s} value={s}>{s}</option>)}
            </select>
          </label>
          <div className="form-actions">
            <button className="btn btn-primary" disabled={busy}>{busy ? 'Creating…' : 'Create Rule'}</button>
          </div>
        </form>
      </div>

      <div className="panel">
        <div className="panel-head">
          <h2>All Rules</h2>
          <label className="checkbox">
            <input type="checkbox" checked={includeInactive} onChange={(e) => setIncludeInactive(e.target.checked)} />
            Show inactive
          </label>
        </div>
        <table className="table">
          <thead>
            <tr><th>ID</th><th>Name</th><th>Event Type</th><th>Threshold</th><th>Window</th><th>Severity</th><th>Active</th><th>Created</th><th></th></tr>
          </thead>
          <tbody>
            {rules.length === 0 && <tr><td colSpan="9" className="muted">No rules.</td></tr>}
            {rules.map((r) => (
              <tr key={r.id} className={r.isActive ? '' : 'row-muted'}>
                <td>{r.id}</td>
                <td>{r.name}</td>
                <td><code>{r.eventType}</code></td>
                <td>{r.threshold}</td>
                <td>{r.windowMinutes}m</td>
                <td><span className={severityClass(r.severity)}>{r.severity}</span></td>
                <td>{r.isActive ? '✅' : '—'}</td>
                <td className="muted">{formatDate(r.createdAt)}</td>
                <td>{r.isActive && <button className="btn btn-danger" onClick={() => remove(r.id)}>Disable</button>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
