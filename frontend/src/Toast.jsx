import { createContext, useContext, useState, useCallback, useRef, useEffect } from 'react';
import { api } from './api';

const ToastContext = createContext(() => {});
// eslint-disable-next-line react-refresh/only-export-components
export function useToast() { return useContext(ToastContext); }

let counter = 0;
const AUTO_DISMISS_MS = 8000;
const MAX_TOASTS = 5;
const EXIT_ANIMATION_MS = 300;

export function ToastProvider({ children }) {
  const [toasts, setToasts] = useState([]);
  const timersRef = useRef({});

  const dismiss = useCallback((id) => {
    clearTimeout(timersRef.current[id]);
    delete timersRef.current[id];
    setToasts((t) => t.map((x) => x.id === id ? { ...x, exiting: true } : x));
    setTimeout(() => {
      setToasts((t) => t.filter((x) => x.id !== id));
    }, EXIT_ANIMATION_MS);
  }, []);

  const show = useCallback((message, type = 'info') => {
    const id = ++counter;
    setToasts((t) => {
      const next = [...t];
      const nonExiting = next.filter((x) => !x.exiting);
      if (nonExiting.length >= MAX_TOASTS) {
        const oldest = nonExiting[0];
        const idx = next.indexOf(oldest);
        next.splice(idx, 1);
      }
      return [...next, { id, message, type, exiting: false }];
    });
    timersRef.current[id] = setTimeout(() => dismiss(id), AUTO_DISMISS_MS);
  }, [dismiss]);

  useEffect(() => {
    return () => {
      Object.values(timersRef.current).forEach(clearTimeout);
      timersRef.current = {};
    };
  }, []);

  return (
    <ToastContext.Provider value={show}>
      {children}
      <NotificationWatcher show={show} />
      <div className="toast-wrap">
        {toasts.map((t) => (
          <div
            key={t.id}
            className={`toast toast-${t.type}${t.exiting ? ' toast-exit' : ''}`}
            onClick={() => dismiss(t.id)}
          >
            <span className="toast-msg">{t.message}</span>
            <button
              className="toast-close"
              onClick={(e) => { e.stopPropagation(); dismiss(t.id); }}
            >
              ✕
            </button>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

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
          lastId.current = maxId;
          return;
        }
        items
          .filter((n) => n.id > lastId.current)
          .sort((a, b) => a.id - b.id)
          .forEach((n) => show(n.message, 'alert'));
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
