// Single place that talks to the Java backend. CORS is enabled server-side,
// so we call the absolute URL directly.
const BASE = import.meta.env.VITE_API_BASE || 'http://localhost:7070';

async function req(path, options = {}) {
  const res = await fetch(BASE + path, {
    headers: { 'Content-Type': 'application/json' },
    ...options,
  });
  if (!res.ok) {
    let msg = `HTTP ${res.status}`;
    try {
      const body = await res.json();
      if (body && body.error) msg = body.error;
    } catch {
      /* non-JSON error body */
    }
    throw new Error(msg);
  }
  if (res.status === 204) return null;
  const text = await res.text();
  return text ? JSON.parse(text) : null;
}

function qs(params) {
  const clean = Object.fromEntries(
    Object.entries(params).filter(([, v]) => v !== '' && v != null)
  );
  const s = new URLSearchParams(clean).toString();
  return s ? `?${s}` : '';
}

export const api = {
  // health
  health: () => req('/health'),

  // dashboard
  dashboard: () => req('/dashboard'),

  // rule cache metrics
  cache: () => req('/internal/cache'),

  // rules
  listRules: (includeInactive = false) =>
    req(`/rules${includeInactive ? '?includeInactive=true' : ''}`),
  createRule: (body) => req('/rules', { method: 'POST', body: JSON.stringify(body) }),
  updateRule: (id, body) => req(`/rules/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
  deleteRule: (id) => req(`/rules/${id}`, { method: 'DELETE' }),

  // events
  listEvents: (params = {}) => req(`/events${qs(params)}`),
  ingestEvent: (body) => req('/events', { method: 'POST', body: JSON.stringify(body) }),

  // alerts
  listAlerts: (params = {}) => req(`/alerts${qs(params)}`),
  acknowledgeAlert: (id) => req(`/alerts/${id}/acknowledge`, { method: 'PATCH' }),
  resolveAlert: (id) => req(`/alerts/${id}/resolve`, { method: 'PATCH' }),

  // notifications
  listNotifications: () => req('/notifications'),
};
