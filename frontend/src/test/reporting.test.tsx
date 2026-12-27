import { MantineProvider } from '@mantine/core';
import { Notifications } from '@mantine/notifications';
import { QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { afterEach, expect, it, vi } from 'vitest';
import { App } from '../App';
import { queryClient } from '../api/queryClient';
import type { Role, StockAlert } from '../api/types';
import { useAuth } from '../auth/authStore';

const sample = {
  id: 1, itemId: 3, itemName: 'Failed card', sku: 'FAIL-1', onHand: 1, reorderLevel: 2, reorderQty: 5,
  channel: 'EMAIL', status: 'FAILED', lastError: 'Delivery failed', createdAt: '2025-02-10T09:00:00', sentAt: null,
} satisfies StockAlert;

function list<T>(content: T[]) {
  return Response.json({ content, page: { size: 10, number: 0, totalPages: 1, totalElements: content.length } });
}

function mount(path: string, role: Role) {
  useAuth.getState().signIn({ accessToken: 'local-test', tokenType: 'Bearer', expiresIn: 60, role }, 'test@example.test');
  render(<MantineProvider env="test"><Notifications /><QueryClientProvider client={queryClient}>
    <MemoryRouter initialEntries={[path]}><App /></MemoryRouter>
  </QueryClientProvider></MantineProvider>);
}

afterEach(() => vi.restoreAllMocks());

it('shows retry only for failed email and reloads alerts after acceptance', async () => {
  let finish!: (value: Response) => void;
  let queued = false;
  const fetcher = vi.fn((url: string) => {
    if (url.endsWith('/retry')) return new Promise<Response>((resolve) => { finish = resolve; });
    if (url.includes('/alerts?')) return list([
      queued ? { ...sample, status: 'QUEUED' } : sample,
      { ...sample, id: 2, itemName: 'Sent card', status: 'SENT' },
      { ...sample, id: 3, itemName: 'Other channel', channel: 'SLACK' },
    ]);
    return list([]);
  });
  vi.stubGlobal('fetch', fetcher);
  mount('/alerts', 'MANAGER');
  const table = await screen.findByRole('table', { name: 'Low-stock alerts' });
  const button = within(table).getByRole('button', { name: 'Retry notification' });
  await userEvent.click(button);
  expect(button).toBeDisabled();
  expect(fetcher.mock.calls.filter(([url]) => url.endsWith('/api/alerts/1/retry'))).toHaveLength(1);
  queued = true;
  finish(new Response(null, { status: 202 }));
  expect(await within(table).findByText('Queued')).toBeVisible();
  expect(within(table).queryByRole('button', { name: 'Retry notification' })).not.toBeInTheDocument();
});

it('surfaces a failed retry and keeps the failed alert visible', async () => {
  vi.stubGlobal('fetch', vi.fn((url: string) => url.endsWith('/retry')
    ? Response.json({ message: 'Worker is already retrying this alert' }, { status: 409 })
    : list(url.includes('/alerts?') ? [sample] : [])));
  mount('/alerts', 'ADMIN');
  await userEvent.click(await screen.findByRole('button', { name: 'Retry notification' }));
  expect(await screen.findByText('Worker is already retrying this alert')).toBeVisible();
  expect(within(screen.getByRole('table', { name: 'Low-stock alerts' })).getByText('Failed')).toBeVisible();
});

it('keeps the retry operation out of the STAFF route', async () => {
  const fetcher = vi.fn(() => list([sample]));
  vi.stubGlobal('fetch', fetcher);
  mount('/alerts', 'STAFF');
  expect(await screen.findByText('Your role does not have access to this page.')).toBeVisible();
  expect(screen.queryByRole('button', { name: 'Retry notification' })).not.toBeInTheDocument();
  expect(fetcher).not.toHaveBeenCalledWith(expect.stringContaining('/alerts?'), expect.anything());
});

it('applies combined filters, exports the applied set, and clears filters', async () => {
  const downloads: { file: string; url: string }[] = [];
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
    downloads.push({ file: this.download, url: this.href });
  });
  const makeUrl = vi.fn(() => 'blob:test-csv');
  const revokeUrl = vi.fn();
  vi.stubGlobal('URL', class extends URL {
    static createObjectURL = makeUrl;
    static revokeObjectURL = revokeUrl;
  });
  const fetcher = vi.fn((url: string, options: RequestInit) => {
    if (url.includes('/export?')) {
      expect(new Headers(options.headers).get('Authorization')).toBe('Bearer local-test');
      return new Response('id,sku\r\n1,BOX-1\r\n', { headers: { 'Content-Type': 'text/csv;charset=UTF-8' } });
    }
    return list([]);
  });
  vi.stubGlobal('fetch', fetcher);
  mount('/movements', 'STAFF');
  const user = userEvent.setup();
  fireEvent.change(screen.getByLabelText('From date'), { target: { value: '2025-02-10' } });
  fireEvent.change(screen.getByLabelText('To date'), { target: { value: '2025-02-09' } });
  expect(screen.getByRole('button', { name: 'Apply filters' })).toBeDisabled();
  fireEvent.change(screen.getByLabelText('To date'), { target: { value: '2025-02-11' } });
  await user.type(screen.getByLabelText('Employee ID'), '123');
  await user.click(screen.getByRole('button', { name: 'Apply filters' }));
  const search = 'dateFrom=2025-02-10&dateTo=2025-02-11&createdBy=123';
  await waitFor(() => expect(fetcher).toHaveBeenCalledWith(expect.stringContaining('page=0&size=10&' + search), expect.anything()));

  // Draft values are not part of the report until the user applies them.
  fireEvent.change(screen.getByLabelText('From date'), { target: { value: '2025-02-07' } });
  await user.click(screen.getByRole('button', { name: 'Export CSV' }));
  expect(fetcher).toHaveBeenCalledWith(expect.stringMatching(new RegExp('/export\\?' + search + '$')), expect.anything());
  expect(makeUrl).toHaveBeenCalledOnce();
  expect(downloads).toEqual([{ file: 'movements.csv', url: 'blob:test-csv' }]);
  await user.click(screen.getByRole('button', { name: 'Clear filters' }));
  expect(screen.getByLabelText('Employee ID')).toHaveValue('');
  expect(screen.getByLabelText('From date')).toHaveValue('');
  await waitFor(() => expect(revokeUrl).toHaveBeenCalledWith('blob:test-csv'), { timeout: 4000 });
}, 10_000);

it('reports a rejected CSV export without clearing a signed-in session on 403', async () => {
  vi.stubGlobal('fetch', vi.fn((url: string) => url.includes('/export?')
    ? Response.json({ message: 'Report access denied' }, { status: 403 })
    : list([])));
  mount('/movements', 'STAFF');
  await userEvent.click(screen.getByRole('button', { name: 'Export CSV' }));
  expect(await screen.findByText('Report access denied')).toBeVisible();
  expect(useAuth.getState().session?.role).toBe('STAFF');
  expect(screen.getByRole('button', { name: 'Export CSV' })).toBeEnabled();
});
