import { createContext, useContext, useState, useCallback, useRef, useEffect } from 'react';
import { api } from './api';

const ToastContext = createContext(() => {});
export function useToast() { return useContext(ToastContext); }

let counter = 0;
const DURATION = 2000; // snackbar visible for 2 seconds

export function ToastProvider({ children }) {
  const [toasts, setToasts] = useState([]);

  const show = useCallback((message, type = 'info') => {
    const id = ++counter;
    setToasts((t) => [...t, { id, message, type }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), DURATION);
  }, []);

  return (
    <ToastContext.Provider value={show}>
      {children}
      <NotificationWatcher show={show} />
      <div className="toast-wrap">
        {toasts.map((t) => (
          <div key={t.id} className={`toast toast-${t.type}`}>{t.message}</div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

/**
 * Polls notifications and pops a snackbar for any that are new since the last
 * check. On first load it just records the latest id (so existing ones don't
 * all toast at once) — only genuinely new alerts trigger a snackbar.
 */
function NotificationWatcher({ show }) {
  const lastId = useRef(null);

  useEffect(() => {
    let active = true;
    const poll = async () => {
      try {
        const items = await api.listNotifications();
        if (!active || !items) return;
        const maxId = items.length ? Math.max(...items.map((n) => n.id)) : 0;
        if (lastId.current === null) {
          lastId.current = maxId; // first run: baseline, don't toast history
          return;
        }
        items
          .filter((n) => n.id > lastId.current)
          .sort((a, b) => a.id - b.id)
          .forEach((n) => show(`🚨 Alert received — ${n.message}`, 'alert'));
        if (maxId > lastId.current) lastId.current = maxId;
      } catch {
        /* ignore transient errors */
      }
    };
    poll();
    const t = setInterval(poll, 2000);
    return () => { active = false; clearInterval(t); };
  }, [show]);

  return null;
}
