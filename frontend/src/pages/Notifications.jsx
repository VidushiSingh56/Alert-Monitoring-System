import { useEffect, useState, useCallback } from 'react';
import { api } from '../api';
import { formatDate, deliveryStatusClass, deliveryBadgeText, deliveryError } from '../format';

export default function Notifications() {
  const [items, setItems] = useState([]);
  const [error, setError] = useState(null);

  const load = useCallback(() => {
    api.listNotifications().then(setItems).catch((e) => setError(e.message));
  }, []);

  useEffect(() => {
    load();
    const id = setInterval(load, 5000);
    return () => clearInterval(id);
  }, [load]);

  return (
    <div>
      <div className="page-head">
        <h1>Notifications</h1>
        <button className="btn" onClick={load}>Refresh</button>
      </div>
      {error && <div className="error-banner">{error}</div>}

      <div className="panel">
        {items.length === 0 && <p className="muted">No notifications yet. Trigger an alert to generate one.</p>}
        <ul className="feed">
          {items.map((n) => (
            <li key={n.id} className="feed-item">
              <div className="feed-bell">🔔</div>
              <div className="feed-body">
                <div className="feed-msg">{n.message}</div>
                <div className="feed-meta muted">alert #{n.alertId} · {formatDate(n.createdAt)}</div>
                {n.deliveries && n.deliveries.length > 0 && (
                  <div className="dlv-badges">
                    {n.deliveries.map((d) => {
                      const err = deliveryError(d);
                      return (
                        <span
                          key={d.id}
                          className={deliveryStatusClass(d.status)}
                          title={err || `attempts: ${d.attemptCount || 0}`}
                        >
                          {deliveryBadgeText(d)}
                        </span>
                      );
                    })}
                  </div>
                )}
              </div>
            </li>
          ))}
        </ul>
      </div>
    </div>
  );
}
