import { useEffect, useState, useCallback } from 'react';
import { api } from '../api';
import { formatDate } from '../format';

const EMPTY = { service: 'payment-service', eventType: 'PAYMENT_DECLINED', reason: 'BANK_TIMEOUT' };

export default function EventSimulator() {
  const [form, setForm] = useState(EMPTY);
  const [events, setEvents] = useState([]);
  const [error, setError] = useState(null);
  const [toast, setToast] = useState(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    api.listEvents({ limit: 20 }).then(setEvents).catch((e) => setError(e.message));
  }, []);

  useEffect(() => { load(); }, [load]);

  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));

  const send = async (e) => {
    e.preventDefault();
    setError(null);
    setBusy(true);
    try {
      const ev = await api.ingestEvent(form);
      setToast(`Event #${ev.id} ingested (${ev.eventStatus})`);
      load();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div>
      <div className="page-head"><h1>Event Simulator</h1></div>
      {error && <div className="error-banner">{error}</div>}
      {toast && <div className="success-banner">{toast}</div>}

      <div className="panel">
        <h2>Send Event</h2>
        <p className="muted">Send an event repeatedly within a rule's window to cross its threshold and trigger an alert.</p>
        <form className="form-grid" onSubmit={send}>
          <label>Service<input value={form.service} onChange={set('service')} placeholder="payment-service" /></label>
          <label>Event Type<input value={form.eventType} onChange={set('eventType')} placeholder="PAYMENT_DECLINED" required /></label>
          <label>Reason<input value={form.reason} onChange={set('reason')} placeholder="BANK_TIMEOUT" /></label>
          <div className="form-actions">
            <button className="btn btn-primary" disabled={busy}>{busy ? 'Sending…' : 'Send Event'}</button>
          </div>
        </form>
      </div>

      <div className="panel">
        <h2>Recent Events</h2>
        <table className="table">
          <thead>
            <tr><th>ID</th><th>Service</th><th>Event Type</th><th>Reason</th><th>Status</th><th>Created</th></tr>
          </thead>
          <tbody>
            {events.length === 0 && <tr><td colSpan="6" className="muted">No events yet.</td></tr>}
            {events.map((ev) => (
              <tr key={ev.id}>
                <td>{ev.id}</td>
                <td>{ev.service || '—'}</td>
                <td><code>{ev.eventType}</code></td>
                <td>{ev.reason || '—'}</td>
                <td><span className="badge st-ack">{ev.eventStatus}</span></td>
                <td className="muted">{formatDate(ev.createdAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
