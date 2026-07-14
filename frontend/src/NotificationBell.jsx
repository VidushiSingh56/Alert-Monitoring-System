import { useState, useEffect, useRef, useCallback } from 'react';
import { Link } from 'react-router-dom';
import { api } from './api';
import { formatDate } from './format';

const POLL_MS = 5000;
const MAX_DRAWER_ITEMS = 10;

export default function NotificationBell() {
  const [open, setOpen] = useState(false);
  const [notifications, setNotifications] = useState([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const lastSeenId = useRef(null);
  const wrapperRef = useRef(null);

  const load = useCallback(async () => {
    try {
      const items = await api.listNotifications();
      if (!items) return;
      setNotifications(items.slice(0, MAX_DRAWER_ITEMS));
      const maxId = items.length ? Math.max(...items.map((n) => n.id)) : 0;
      if (lastSeenId.current === null) {
        lastSeenId.current = maxId;
        setUnreadCount(0);
        return;
      }
      const fresh = items.filter((n) => n.id > lastSeenId.current);
      if (fresh.length > 0) {
        setUnreadCount((c) => c + fresh.length);
      }
      if (maxId > lastSeenId.current) lastSeenId.current = maxId;
    } catch {
      /* ignore transient errors */
    }
  }, []);

  useEffect(() => {
    const initialTimer = setTimeout(load, 0);
    const id = setInterval(load, POLL_MS);
    return () => { clearInterval(id); clearTimeout(initialTimer); };
  }, [load]);

  useEffect(() => {
    if (!open) return;
    const handler = (e) => {
      if (wrapperRef.current && !wrapperRef.current.contains(e.target)) {
        setOpen(false);
      }
    };
    document.addEventListener('mousedown', handler);
    return () => document.removeEventListener('mousedown', handler);
  }, [open]);

  const handleToggle = () => {
    setOpen((o) => {
      if (!o) setUnreadCount(0);
      return !o;
    });
  };

  return (
    <div className="bell-wrap" ref={wrapperRef}>
      <button className="bell-btn" onClick={handleToggle} aria-label="Notifications">
        <span className="bell-icon">🔔</span>
        <span className="bell-label">Notifications</span>
        {unreadCount > 0 && (
          <span className="bell-badge">{unreadCount > 99 ? '99+' : unreadCount}</span>
        )}
      </button>
      {open && (
        <div className="bell-drawer">
          <div className="bell-drawer-head">Recent notifications</div>
          {notifications.length === 0 ? (
            <div className="bell-drawer-empty">No notifications yet</div>
          ) : (
            <ul className="bell-drawer-list">
              {notifications.map((n) => (
                <li key={n.id} className="bell-drawer-item">
                  <div className="bell-drawer-msg">{n.message}</div>
                  <div className="bell-drawer-meta">
                    alert #{n.alertId} &middot; {formatDate(n.createdAt)}
                  </div>
                </li>
              ))}
            </ul>
          )}
          <Link
            to="/notifications"
            className="bell-drawer-foot"
            onClick={() => setOpen(false)}
          >
            View all notifications &rarr;
          </Link>
        </div>
      )}
    </div>
  );
}
