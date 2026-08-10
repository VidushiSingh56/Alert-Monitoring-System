import { useEffect, useState, useCallback, useMemo } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import {
  severityClass,
  statusClass,
  deliveryStatusClass,
  deliveryBadgeText,
  deliveryError,
  formatDate,
} from '../format';

const CACHE_CARDS = [
  { key: 'activeRules', label: 'Cached Rules', accent: 'card-blue' },
  { key: 'eventTypes', label: 'Event Types', accent: 'card-blue' },
  { key: 'cacheReads', label: 'Cache Reads', accent: 'card-green' },
  { key: 'cacheWrites', label: 'Cache Writes', accent: 'card-amber' },
  { key: 'cacheRebuilds', label: 'Index Rebuilds', accent: 'card-red' },
];

const SEVERITY_ORDER = { CRITICAL: 0, HIGH: 1, MEDIUM: 2, LOW: 3 };

function eventsAtOpen(message) {
  if (!message) return null;
  const m = /:\s*(\d+)\s+events? of/.exec(message);
  return m ? Number(m[1]) : null;
}

function buildActivity(events) {
  if (!events || events.length === 0) return [];
  const buckets = new Map();
  events.forEach((e) => {
    if (!e.createdAt) return;
    const d = new Date(e.createdAt);
    const key = d.toISOString().slice(0, 16);
    if (!buckets.has(key)) buckets.set(key, { date: d, count: 0 });
    buckets.get(key).count += 1;
  });
  const entries = [...buckets.entries()].sort((a, b) => (a[0] < b[0] ? -1 : 1)).slice(-40);
  const max = Math.max(...entries.map(([, { count }]) => count), 1);
  return entries.map(([, { date, count }]) => ({
    minute: date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
    count,
    pct: Math.max(4, Math.round((count / max) * 100)),
  }));
}

function Stat({ label, value }) {
  return (
    <div className="alert-stat">
      <span className="alert-stat-value">{value}</span>
      <span className="alert-stat-label">{label}</span>
    </div>
  );
}

export default function Dashboard() {
  const [metrics, setMetrics] = useState(null);
  const [cache, setCache] = useState(null);
  const [alerts, setAlerts] = useState([]);
  const [rules, setRules] = useState([]);
  const [notifications, setNotifications] = useState([]);
  const [events, setEvents] = useState([]);
  const [health, setHealth] = useState(null);
  const [error, setError] = useState(null);

  const load = useCallback(() => {
    api.health().then(setHealth).catch((e) => setError(e.message));
    api.dashboard().then(setMetrics).catch((e) => setError(e.message));
    api.cache().then(setCache).catch((e) => setError(e.message));
    api.listAlerts().then(setAlerts).catch((e) => setError(e.message));
    api.listRules(true).then(setRules).catch((e) => setError(e.message));
    api.listNotifications().then(setNotifications).catch((e) => setError(e.message));
    api.listEvents({ limit: 200 }).then(setEvents).catch((e) => setError(e.message));
  }, []);

  useEffect(() => {
    load();
    const id = setInterval(load, 5000); // auto-refresh every 5s
    return () => clearInterval(id);
  }, [load]);

  const ruleMap = useMemo(() => {
    const m = new Map();
    (rules || []).forEach((r) => m.set(r.id, r));
    return m;
  }, [rules]);

  const deliveriesByAlert = useMemo(() => {
    const m = new Map();
    (notifications || []).forEach((n) => m.set(n.alertId, n.deliveries || []));
    return m;
  }, [notifications]);

  const activeAlerts = useMemo(() => {
    return (alerts || [])
      .filter((a) => a.status !== 'RESOLVED')
      .sort((a, b) => {
        const sev = (SEVERITY_ORDER[a.severity] ?? 9) - (SEVERITY_ORDER[b.severity] ?? 9);
        if (sev !== 0) return sev;
        return new Date(b.createdAt) - new Date(a.createdAt);
      });
  }, [alerts]);

  const activity = useMemo(() => buildActivity(events), [events]);

  const healthRows = useMemo(() => {
    return [
      {
        label: 'Backend API',
        value: health ? health.status : '…',
        tone: health && health.status === 'UP' ? 'ok' : 'warn',
      },
      {
        label: 'Database',
        value: metrics ? 'OK' : error ? 'Unreachable' : '…',
        tone: metrics ? 'ok' : error ? 'warn' : 'na',
      },
      {
        label: 'Rule Cache',
        value: cache ? `${cache.activeRules} rules cached` : '…',
        tone: cache ? 'ok' : 'na',
      },
    ];
  }, [health, metrics, cache, error]);

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>Dashboard</h1>
          <p className="page-sub">Real-time system overview</p>
        </div>
        <button className="btn" onClick={load}>Refresh</button>
      </div>
      {error && <div className="error-banner">{error}</div>}

      <div className="cards">
        <div className="metric-card card-red featured">
          <div className="metric-value">{metrics ? metrics.openAlerts : '—'}</div>
          <div className="metric-label">Open Alerts</div>
          {metrics != null && (
            <div className="metric-sub">{metrics.resolvedAlerts ?? 0} resolved</div>
          )}
        </div>
        <div className="metric-card card-amber">
          <div className="metric-value">
            {metrics ? Math.round(metrics.eventsLastHour / 60) : '—'}
          </div>
          <div className="metric-label">Events/min</div>
          <div className="metric-sub">≈ hourly avg · last 60 min</div>
        </div>
        <div className="metric-card card-blue">
          <div className="metric-value">{notifications ? notifications.length : '—'}</div>
          <div className="metric-label">Notifications</div>
          <div className="metric-sub">recent</div>
        </div>
        <div className="metric-card card-green">
          <div className="metric-value">{metrics ? metrics.activeRules : '—'}</div>
          <div className="metric-label">Active Rules</div>
        </div>
      </div>

      <div className="panel">
        <div className="panel-head">
          <h2>Active Alerts</h2>
          <Link className="panel-link" to="/alerts">View all alerts →</Link>
        </div>
        {activeAlerts.length === 0 && <p className="muted">No active alerts. All clear.</p>}
        <div className="alert-grid">
          {activeAlerts.map((alert) => {
            const rule = ruleMap.get(alert.ruleId);
            const deliveries = deliveriesByAlert.get(alert.alertId) || [];
            return (
              <div key={alert.id} className="alert-card">
                <div className="alert-card-top">
                  <span className={severityClass(alert.severity)}>{alert.severity}</span>
                  <span className={statusClass(alert.status)}>{alert.status}</span>
                </div>
                <div className="alert-card-title">{rule ? rule.name : `Alert #${alert.id}`}</div>
                <div className="alert-card-meta">
                  <span>{rule ? rule.eventType : '—'}</span>
                  <span>· opened {formatDate(alert.createdAt)}</span>
                </div>
                <div className="alert-card-stats">
                  <Stat label="Events" value={eventsAtOpen(alert.message) ?? '—'} />
                  <Stat label="Threshold" value={rule ? rule.threshold : '—'} />
                  <Stat label="Window" value={rule ? `${rule.windowMinutes}m` : '—'} />
                </div>
                {deliveries.length > 0 && (
                  <div className="dlv-badges">
                    {deliveries.map((d) => {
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
                <div className="alert-card-foot">
                  <Link className="btn" to="/alerts">Manage</Link>
                </div>
              </div>
            );
          })}
        </div>
      </div>

      <div className="panel">
        <div className="panel-head">
          <h2>Event Activity</h2>
          <span className="muted">Recent event activity (sample)</span>
        </div>
        {activity.length === 0 ? (
          <p className="muted">No events recorded.</p>
        ) : (
          <>
            <div className="activity-chart">
              <div className="activity-gridlines">
                <div className="activity-gridline top" />
                <div className="activity-gridline mid" />
              </div>
              {activity.map((p, i) => (
                <div key={i} className="activity-col" title={`${p.count} events`}>
                  <div className="activity-bar" style={{ height: `${p.pct}%` }} />
                </div>
              ))}
            </div>
            <div className="activity-meta">
              <span>{activity[0].minute}</span>
              <span>peak {Math.max(...activity.map((p) => p.count), 1)}/min</span>
              <span>{activity[activity.length - 1].minute}</span>
            </div>
          </>
        )}
      </div>

      <div className="panel">
        <div className="panel-head">
          <h2>Recent Notifications</h2>
          <Link className="panel-link" to="/notifications">View all →</Link>
        </div>
        {notifications.length === 0 && (
          <p className="muted">No notifications yet. Trigger an alert to generate one.</p>
        )}
        <ul className="feed">
          {notifications.slice(0, 4).map((n) => (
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

      <div className="panel">
        <div className="panel-head">
          <h2>System Health</h2>
        </div>
        <div className="health-grid">
          {healthRows.map((row) => (
            <div key={row.label} className="health-row">
              <div className="health-label">{row.label}</div>
              <div className={`health-value health-${row.tone}`}>{row.value}</div>
            </div>
          ))}
        </div>
      </div>

      <div className="panel">
        <div className="panel-head">
          <h2>System Internals — Rule Cache</h2>
        </div>
        <div className="cards">
          {CACHE_CARDS.map((c) => (
            <div key={c.key} className={`metric-card ${c.accent}`}>
              <div className="metric-value">{cache ? cache[c.key] : '—'}</div>
              <div className="metric-label">{c.label}</div>
            </div>
          ))}
        </div>
        {cache && cache.lastRebuild && (
          <p className="muted" style={{ marginTop: 8 }}>
            Last index rebuild: {new Date(cache.lastRebuild).toLocaleString()}
          </p>
        )}
      </div>

      <p className="muted">Auto-refreshing every 5 seconds.</p>
    </div>
  );
}
