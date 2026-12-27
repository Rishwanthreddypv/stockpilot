import { MantineProvider } from '@mantine/core';
import { QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { describe, expect, it, vi } from 'vitest';
import type { ReactNode } from 'react';
import { App } from '../App';
import { ApiError, request } from '../api/client';
import { queryClient } from '../api/queryClient';
import type { LoginResponse, Movement, MovementInput, Role } from '../api/types';
import { useAuth } from '../auth/authStore';
import { MovementTracker } from '../features/movements/MovementForm';
import { isUncertain, movementAttempt } from '../features/movements/submission';
import { wholeNumber } from '../utils/form';

const emptyPage = { content: [], page: { number: 0, size: 10, totalPages: 0, totalElements: 0 } };
const json = (data: unknown, status = 200) => Response.json(data, { status });
const session = (role: Role) => ({ role, accessToken: 'test-token', expiresIn: 3600, tokenType: 'Bearer' } satisfies LoginResponse);

function page(path = '/', children: ReactNode = <App />) {
  return render(<MantineProvider env="test"><QueryClientProvider client={queryClient}>
    <MemoryRouter initialEntries={[path]}>{children}</MemoryRouter>
  </QueryClientProvider></MantineProvider>);
}

describe('session and permissions', () => {
  it('requires login, displays rejection, then signs in and logs out cleanly', async () => {
    const fetcher = vi.fn().mockImplementation((url: string, options: RequestInit) => {
      if (url.endsWith('/api/auth/login')) {
        const { password } = JSON.parse(String(options.body));
        return password === 'valid'
          ? json(session('STAFF'))
          : json({ message: 'Invalid email or password', fieldErrors: {} }, 401);
      }
      return json(emptyPage);
    });
    vi.stubGlobal('fetch', fetcher);
    page('/inventory');
    const user = userEvent.setup();
    await user.type(screen.getByLabelText(/^Work email/), 'staff@example.test');
    const password = screen.getByLabelText(/^Password/);
    await user.type(password, 'wrong');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByText('Invalid email or password')).toBeVisible();
    await user.clear(password);
    await user.type(password, 'valid');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByRole('heading', { name: 'Dashboard' })).toBeVisible();
    expect(screen.queryByRole('link', { name: 'Employees' })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Low-Stock Alerts' })).not.toBeInTheDocument();
    expect(sessionStorage.getItem('stockpilot-session')).toContain('test-token');
    expect(fetcher.mock.calls.some(([url, options]) => !url.endsWith('/login') &&
      new Headers(options.headers).get('Authorization') === 'Bearer test-token')).toBe(true);
    await user.click(screen.getByRole('button', { name: 'Sign out' }));
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeVisible();
    expect(queryClient.getQueryCache().getAll()).toHaveLength(0);
    expect(sessionStorage.getItem('stockpilot-session')).not.toContain('test-token');
  });

  it.each([
    ['STAFF', '/alerts', false, false],
    ['MANAGER', '/employees', true, false],
    ['ADMIN', '/', true, true],
  ] as const)('shows %s navigation and enforces direct routes', async (role, path, alerts, employees) => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(emptyPage)));
    useAuth.getState().signIn(session(role), 'employee@example.test');
    page(path);
    expect(Boolean(screen.queryByRole('link', { name: 'Low-Stock Alerts' }))).toBe(alerts);
    expect(Boolean(screen.queryByRole('link', { name: 'Employees' }))).toBe(employees);
    if (path !== '/') expect(await screen.findByText('Your role does not have access to this page.')).toBeVisible();
  });

  it('clears the current session on 401, but retains it on 403', async () => {
    const fetcher = vi.fn().mockResolvedValueOnce(json({ message: 'Forbidden' }, 403))
      .mockResolvedValueOnce(json({ message: 'Expired' }, 401));
    vi.stubGlobal('fetch', fetcher);
    useAuth.getState().signIn(session('STAFF'), 'staff@example.test');
    await expect(request('/api/alerts')).rejects.toMatchObject({ status: 403 });
    expect(useAuth.getState().session).not.toBeNull();
    await expect(request('/api/items')).rejects.toMatchObject({ status: 401 });
    expect(useAuth.getState().session).toBeNull();
    expect(useAuth.getState().expired).toBe(true);
  });

  it('rejects an expired stored login before requesting protected data', async () => {
    const fetcher = vi.fn();
    vi.stubGlobal('fetch', fetcher);
    useAuth.getState().signIn({ ...session('ADMIN'), expiresIn: -1 }, 'admin@example.test');
    page('/inventory');
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeVisible();
    expect(fetcher).not.toHaveBeenCalled();
  });

  it('restores a valid session from storage and sends the restored JWT', async () => {
    const fetcher = vi.fn().mockImplementation(() => json(emptyPage));
    vi.stubGlobal('fetch', fetcher);
    sessionStorage.setItem('stockpilot-session', JSON.stringify({
      state: { session: { token: 'restored', email: 'saved@example.test', role: 'MANAGER', expiresAt: Date.now() + 60_000 } },
      version: 0,
    }));
    await useAuth.persist.rehydrate();
    page('/inventory');
    expect(await screen.findByText('No items match your search.')).toBeVisible();
    expect(fetcher.mock.calls.some(([url, options]) => url.includes('/api/items?') &&
      new Headers(options.headers).get('Authorization') === 'Bearer restored')).toBe(true);
    expect(screen.getByRole('link', { name: 'Low-Stock Alerts' })).toBeVisible();
  });

  it('handles inventory loading, empty results, local validation, and a server conflict', async () => {
    let resolveItems!: (response: Response) => void;
    const fetcher = vi.fn((url: string, options: RequestInit) => {
      if (options.method === 'POST') return json({ message: 'An item with this SKU already exists' }, 409);
      return url.includes('/api/items?') ? new Promise<Response>((resolve) => { resolveItems = resolve; }) : json(emptyPage);
    });
    vi.stubGlobal('fetch', fetcher);
    useAuth.getState().signIn(session('ADMIN'), 'admin@example.test');
    page('/inventory');
    expect(screen.getByText('Loading…')).toBeVisible();
    resolveItems(json(emptyPage));
    expect(await screen.findByText('No items match your search.')).toBeVisible();
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: /Add item/ }));
    const dialog = within(screen.getByRole('dialog'));
    await user.click(dialog.getByRole('button', { name: 'Save item' }));
    expect(dialog.getByText('Enter an item name.')).toBeVisible();
    expect(fetcher.mock.calls.filter(([, options]) => options.method === 'POST')).toHaveLength(0);
    await user.type(dialog.getByLabelText(/^Name/), 'Crate');
    await user.type(dialog.getByLabelText(/^SKU/), 'BOX-1');
    await user.type(dialog.getByLabelText(/^Unit/), 'each');
    await user.click(dialog.getByRole('button', { name: 'Save item' }));
    expect(await dialog.findByText('An item with this SKU already exists')).toBeVisible();
  });
});

const body: MovementInput = { itemId: 4, type: 'OUT', quantity: 3, direction: null, reason: null, reference: null };
const pending: Movement = {
  ...body, id: 32, sku: 'BOX-04', createdAt: '2026-12-26T10:15:00', createdBy: '2',
  status: 'PENDING', balanceAfter: null, failureReason: null, processedAt: null,
};

describe('movement safety', () => {
  it('validates whole numbers and reuses a key only for the same uncertain intent', async () => {
    expect(wholeNumber(3)).toBe(true);
    expect(wholeNumber('')).toBe(false);
    expect(wholeNumber(1.5)).toBe(false);
    expect(wholeNumber(-1)).toBe(false);
    const first = movementAttempt(body, null);
    expect(movementAttempt({ ...body }, first).key).toBe(first.key);
    expect(movementAttempt({ ...body, quantity: 4 }, first).key).not.toBe(first.key);
    expect(isUncertain(new ApiError(0, 'offline'))).toBe(true);
    expect(isUncertain(new ApiError(400, 'invalid'))).toBe(false);
    const fetcher = vi.fn().mockResolvedValue(json(pending, 201));
    vi.stubGlobal('fetch', fetcher);
    await request<Movement>('/api/movements', { method: 'POST', body, idempotencyKey: first.key });
    const options = fetcher.mock.calls[0][1] as RequestInit;
    expect(new Headers(options.headers).get('Idempotency-Key')).toBe(first.key);
    expect(JSON.parse(String(options.body))).toEqual(body);
  });

  it('blocks an invalid movement form and hides staff adjustment controls', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(emptyPage)));
    useAuth.getState().signIn(session('STAFF'), 'staff@example.test');
    page('/movements/new');
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Submit movement' }));
    expect(await screen.findByText('Choose an item.')).toBeVisible();
    expect(screen.getByText('Enter a positive whole number.')).toBeVisible();
    expect(screen.queryByLabelText('Direction')).not.toBeInTheDocument();
  });

  it.each([
    { status: 'COMPLETED', balanceAfter: 7, failureReason: null, message: 'Confirmed balance after this movement: 7.' },
    { status: 'FAILED', balanceAfter: null, failureReason: 'Insufficient stock.', message: 'Insufficient stock.' },
  ])('polls until $status and shows the worker result', async ({ message, ...outcome }) => {
    const fetcher = vi.fn().mockImplementation(async () => json({ ...pending, ...outcome }));
    vi.stubGlobal('fetch', fetcher);
    page('/', <MovementTracker initial={pending} interval={20} duration={1000} />);
    expect(screen.getByText('Checking processing status…')).toBeVisible();
    expect(await screen.findByText(message)).toBeVisible();
    await waitFor(() => expect(screen.queryByText('Checking processing status…')).not.toBeInTheDocument());
    expect(fetcher.mock.calls[0][0]).toContain('/api/movements/32');
  });
});
