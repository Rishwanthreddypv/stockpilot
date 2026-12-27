import { fetchEventSource } from '@microsoft/fetch-event-source';
import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { apiBaseUrl, rejectSession } from '../api/client';
import { useAuth } from '../auth/authStore';
import { canViewAlerts } from '../auth/permissions';

type ConnectionState = 'connecting' | 'connected' | 'reconnecting' | 'unavailable';
class StreamRejected extends Error {}

/** Mounted once in the authenticated layout, which stays mounted when a page changes. */
export function useStockEvents() {
  const session = useAuth((state) => state.session);
  const cache = useQueryClient();
  const [state, setState] = useState<ConnectionState>('connecting');

  useEffect(() => {
    if (!session) return;
    const controller = new AbortController();
    const canReadAlerts = canViewAlerts(session.role);
    let failures = 0;
    let connectedAt = 0;

    const refresh = (resource: 'movements' | 'items' | 'alerts') => {
      const matching = { queryKey: [resource] };
      // An in-flight REST read may have started before the database commit.
      void cache.cancelQueries(matching);
      void cache.invalidateQueries(matching);
    };

    // StrictMode can immediately clean up a trial mount. It never needs to open a socket.
    const start = window.setTimeout(() => {
      if (session.expiresAt <= Date.now()) {
        rejectSession(session.token);
        return;
      }
      setState('connecting');
      void fetchEventSource(apiBaseUrl + '/api/events/stream', {
        headers: { authorization: 'Bearer ' + session.token, accept: 'text/event-stream' },
        signal: controller.signal,
        cache: 'no-store',
        // Keep Inventory up to date when the user records a movement in another tab.
        openWhenHidden: true,
        async onopen(response) {
          if (controller.signal.aborted || useAuth.getState().session?.token !== session.token) {
            throw new StreamRejected();
          }
          if (response.status === 401) {
            rejectSession(session.token);
            throw new StreamRejected();
          }
          if (!response.ok) {
            if (response.status === 408 || response.status === 429 || response.status >= 500) {
              throw new Error('Live updates are temporarily unavailable.');
            }
            throw new StreamRejected();
          }
          if (!response.headers.get('content-type')?.startsWith('text/event-stream')) {
            throw new StreamRejected();
          }
          connectedAt = Date.now();
          setState('connected');
          // Also close the gap between the first REST reads and stream registration.
          refresh('items');
          refresh('movements');
          if (canReadAlerts) refresh('alerts');
        },
        onmessage(message) {
          if (controller.signal.aborted || useAuth.getState().session?.token !== session.token) return;
          if (message.event === 'stock.updated') refresh('items');
          if (message.event === 'movement.updated') refresh('movements');
          if (canReadAlerts && (message.event === 'alert.created' || message.event === 'alert.updated')) {
            refresh('alerts');
          }
        },
        onclose() {
          throw new Error('Live update connection ended.');
        },
        onerror(error: unknown) {
          if (controller.signal.aborted || error instanceof StreamRejected) throw error;
          if (session.expiresAt <= Date.now()) {
            rejectSession(session.token);
            throw new StreamRejected();
          }
          // A healthy connection gets a quick retry. Repeated failures back off to 30 seconds.
          if (connectedAt && Date.now() - connectedAt >= 10_000) failures = 0;
          connectedAt = 0;
          setState('reconnecting');
          const delay = Math.min(30_000, 1_000 * 2 ** Math.min(failures, 5));
          failures++;
          return delay;
        },
      }).catch(() => {
        if (!controller.signal.aborted) setState('unavailable');
      });
    }, 0);

    return () => {
      window.clearTimeout(start);
      controller.abort();
    };
  }, [session, cache]);

  return state;
}
