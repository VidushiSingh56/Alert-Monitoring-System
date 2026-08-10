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

export function deliveryStatusClass(status) {
  switch ((status || '').toUpperCase()) {
    case 'SENT': return 'badge dlv-sent';
    case 'FAILED': return 'badge dlv-failed';
    case 'PENDING': return 'badge dlv-pending';
    default: return 'badge';
  }
}

export function channelLabel(channel) {
  switch ((channel || '').toLowerCase()) {
    case 'slack': return 'Slack';
    case 'console': return 'Console';
    default: return channel;
  }
}

export function deliveryBadgeText(d) {
  const label = channelLabel(d.channel);
  if (d.status === 'FAILED') {
    return `${label} ✗${d.attemptCount > 0 ? ` (${d.attemptCount})` : ''}`;
  }
  if (d.status === 'PENDING') {
    return `${label} pending`;
  }
  return `${label} ✓`;
}

export function deliveryError(d) {
  return d.status === 'FAILED' && d.lastError ? d.lastError : null;
}
