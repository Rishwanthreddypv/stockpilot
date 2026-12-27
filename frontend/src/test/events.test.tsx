import { MantineProvider } from '@mantine/core';
import { QueryClientProvider } from '@tanstack/react-query';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { StrictMode } from 'react';
import { MemoryRouter } from 'react-router';
import { afterEach, expect, it, vi } from 'vitest';
import { App } from '../App';
import { queryClient } from '../api/queryClient';
import type { Role } from '../api/types';
import { useAuth } from '../auth/authStore';

const empty = { content: [], page: { number: 0, size: 10, totalPages: 0, totalElements: 0 } };
const mime = { 'content-type': 'text/event-stream' };

function signIn(role: Role, token = 'current-token') {
  useAuth.getState().signIn({ accessToken: token, tokenType: 'Bearer', expiresIn: 3600, role }, 'test@example.test');
}

function mount() {
  render(<StrictMode><MantineProvider env="test"><QueryClientProvider client={queryClient}>
    <MemoryRouter><App /></MemoryRouter>
  </QueryClientProvider></MantineProvider></StrictMode>);
}

function mockServer() {
  const connections: { options: RequestInit; body: ReadableStreamDefaultController<Uint8Array> }[] = [];
  const fetcher = vi.fn((url: string, options: RequestInit) => {
    if (url.endsWith('/api/auth/login')) {
      return Response.json({ accessToken: 'login-token', tokenType: 'Bearer', expiresIn: 3600, role: 'ADMIN' });
    }
    if (url.endsWith('/api/events/stream')) {
      const stream = new ReadableStream<Uint8Array>({
        start(body) { connections.push({ options, body }); },
      });
      return new Response(stream, { headers: mime });
    }
    return Response.json(empty);
  });
  vi.stubGlobal('fetch', fetcher);
  return { connections, fetcher };
}

function send(body: ReadableStreamDefaultController<Uint8Array>, name: string) {
  body.enqueue(new TextEncoder().encode('event:' + name + '\ndata:{"id":3}\n\n'));
}

afterEach(() => vi.restoreAllMocks());

it('starts one authenticated stream after login, shares it across pages and aborts on logout', async () => {
  const { connections } = mockServer();
  mount();
  const user = userEvent.setup();
  expect(connections).toHaveLength(0);
  await user.type(screen.getByLabelText(/^Work email/), 'test@example.test');
  await user.type(screen.getByLabelText(/^Password/), 'test-password');
  await user.click(screen.getByRole('button', { name: 'Sign in' }));
  expect(await screen.findByText('Live updates connected')).toBeVisible();
  expect(connections).toHaveLength(1);
  expect(new Headers(connections[0].options.headers).get('Authorization')).toBe('Bearer login-token');
  await user.click(screen.getByRole('link', { name: 'Inventory' }));
  await user.click(screen.getByRole('link', { name: 'Movement History' }));
  expect(connections).toHaveLength(1);
  await user.click(screen.getByRole('button', { name: 'Sign out' }));
  expect(connections[0].options.signal?.aborted).toBe(true);
  connections[0].body.close();
}, 10_000);

it.each(['ADMIN', 'STAFF'] as const)('invalidates the right REST data for %s events', async (role) => {
  const { connections } = mockServer();
  const invalidate = vi.spyOn(queryClient, 'invalidateQueries');
  signIn(role);
  mount();
  await screen.findByText('Live updates connected');
  invalidate.mockClear();
  const body = connections[0].body;
  await act(async () => {
    send(body, 'movement.updated');
    send(body, 'stock.updated');
    send(body, 'alert.created');
    send(body, 'alert.updated');
  });
  expect(invalidate.mock.calls.map(([options]) => options?.queryKey)).toEqual(
    role === 'ADMIN' ? [['movements'], ['items'], ['alerts'], ['alerts']] : [['movements'], ['items']],
  );
  body.close();
});

it('refetches current REST data when a disconnected stream reconnects', async () => {
  const { connections, fetcher } = mockServer();
  signIn('MANAGER');
  mount();
  await screen.findByText('Live updates connected');
  await screen.findAllByText('0');
  fetcher.mockClear();
  connections[0].body.close();
  await screen.findByText('Reconnecting');
  await waitFor(() => expect(connections).toHaveLength(2), { timeout: 3000 });
  await screen.findByText('Live updates connected');
  const urls = fetcher.mock.calls.map(([url]) => url);
  for (const resource of ['items', 'movements', 'alerts']) {
    expect(urls.some((url) => url.includes('/api/' + resource + '?'))).toBe(true);
  }
  connections[1].body.close();
});

it('aborts a previous stream when the JWT changes', async () => {
  const { connections } = mockServer();
  signIn('STAFF', 'previous');
  mount();
  await screen.findByText('Live updates connected');
  act(() => signIn('MANAGER', 'replacement'));
  await waitFor(() => expect(connections).toHaveLength(2));
  expect(connections[0].options.signal?.aborted).toBe(true);
  expect(new Headers(connections[1].options.headers).get('Authorization')).toBe('Bearer replacement');
  connections.forEach(({ body }) => body.close());
});

it('clears a session on a stream 401 and does not keep retrying', async () => {
  const fetcher = vi.fn((url: string) => url.endsWith('/api/events/stream')
    ? new Response(null, { status: 401 })
    : Response.json(empty));
  vi.stubGlobal('fetch', fetcher);
  signIn('STAFF');
  mount();
  expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeVisible();
  expect(useAuth.getState().session).toBeNull();
  expect(useAuth.getState().expired).toBe(true);
  expect(fetcher.mock.calls.filter(([url]) => url.endsWith('/api/events/stream'))).toHaveLength(1);
});

it('aborts the live stream when the current JWT reaches its expiry', async () => {
  const { connections } = mockServer();
  vi.useFakeTimers();
  try {
    useAuth.getState().signIn({
      accessToken: 'soon-expired', tokenType: 'Bearer', expiresIn: 2, role: 'STAFF',
    }, 'test@example.test');
    mount();
    await act(async () => { await vi.advanceTimersByTimeAsync(50); });
    expect(screen.getByText('Live updates connected')).toBeVisible();
    expect(connections).toHaveLength(1);
    await act(async () => { await vi.advanceTimersByTimeAsync(5000); });
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeVisible();
    expect(connections[0].options.signal?.aborted).toBe(true);
    expect(connections).toHaveLength(1);
    connections[0].body.close();
  } finally {
    vi.useRealTimers();
  }
});
