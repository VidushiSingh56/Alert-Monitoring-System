export function formatDate(iso) {
  if (!iso) return '—';
  const d = new Date(iso);
  return d.toLocaleString();
}

export function severityClass(sev) {
  switch ((sev || '').toUpperCase()) {
    case 'CRITICAL': return 'badge sev-critical';
    case 'HIGH': return 'badge sev-high';
    case 'MEDIUM': return 'badge sev-medium';
    case 'LOW': return 'badge sev-low';
    default: return 'badge';
  }
}

export function statusClass(status) {
  switch ((status || '').toUpperCase()) {
    case 'OPEN': return 'badge st-open';
    case 'ACK': return 'badge st-ack';
    case 'RESOLVED': return 'badge st-resolved';
    default: return 'badge';
  }
}
