import { useEffect, useState, useCallback } from 'react';
import { api } from '../api';

const CARDS = [
  { key: 'openAlerts', label: 'Open Alerts', accent: 'card-red' },
  { key: 'resolvedAlerts', label: 'Resolved Alerts', accent: 'card-green' },
  { key: 'activeRules', label: 'Active Rules', accent: 'card-blue' },
  { key: 'eventsLastHour', label: 'Events (last hour)', accent: 'card-amber' },
];

const CACHE_CARDS = [
  { key: 'activeRules', label: 'Cached Rules', accent: 'card-blue' },
  { key: 'eventTypes', label: 'Event Types', accent: 'card-blue' },
  { key: 'cacheReads', label: 'Cache Reads', accent: 'card-green' },
  { key: 'cacheWrites', label: 'Cache Writes', accent: 'card-amber' },
  { key: 'cacheRebuilds', label: 'Index Rebuilds', accent: 'card-red' },
];

export default function Dashboard() {
  const [metrics, setMetrics] = useState(null);
  const [cache, setCache] = useState(null);
  const [error, setError] = useState(null);

  const load = useCallback(() => {
    api.dashboard().then(setMetrics).catch((e) => setError(e.message));
    api.cache().then(setCache).catch((e) => setError(e.message));
  }, []);

  useEffect(() => {
    load();
    const id = setInterval(load, 5000); // auto-refresh every 5s
    return () => clearInterval(id);
  }, [load]);

  return (
    <div>
      <div className="page-head">
        <h1>Dashboard</h1>
        <button className="btn" onClick={load}>Refresh</button>
      </div>
      {error && <div className="error-banner">{error}</div>}
      <div className="cards">
        {CARDS.map((c) => (
          <div key={c.key} className={`metric-card ${c.accent}`}>
            <div className="metric-value">{metrics ? metrics[c.key] : '—'}</div>
            <div className="metric-label">{c.label}</div>
          </div>
        ))}
      </div>

      <h2 style={{ marginTop: 24 }}>Rule Cache</h2>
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
      <p className="muted" style={{ marginTop: 16 }}>Auto-refreshing every 5 seconds.</p>
    </div>
  );
}
