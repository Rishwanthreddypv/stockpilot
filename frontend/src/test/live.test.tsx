import { env } from 'node:process';
import { transferableAbortController } from 'node:util';
import { MantineProvider } from '@mantine/core';
import { QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { expect, it, vi } from 'vitest';
import { App } from '../App';
import { queryClient } from '../api/queryClient';

const adminEmail = env.STOCKPILOT_LIVE_ADMIN_EMAIL;
const adminPassword = env.STOCKPILOT_LIVE_ADMIN_PASSWORD;

async function findRow(text: string) {
  const cell = await screen.findByText(text, {}, {
    timeout: 5000,
    onTimeout: () => new Error('Missing row for ' + text + '. Page content: ' + screen.getByRole('main').textContent),
  });
  const row = cell.closest('tr');
  if (!row) throw new Error(text + ' was found outside a table row.');
  return row;
}

it.skipIf(!adminEmail || !adminPassword)('runs all three role workflows against an isolated Spring Boot backend', async () => {
  const nativeFetch = globalThis.fetch;
  // Node fetch needs a Node AbortSignal. The controls run in jsdom, with its own AbortSignal.
  vi.stubGlobal('fetch', (input: RequestInfo | URL, options?: RequestInit) => {
    const signal = options?.signal;
    if (!signal) return nativeFetch(input, options);
    const controller = transferableAbortController();
    if (signal.aborted) controller.abort(signal.reason);
    else signal.addEventListener('abort', () => controller.abort(signal.reason), { once: true });
    return nativeFetch(input, { ...options, signal: controller.signal });
  });
  const user = userEvent.setup();
  const run = Date.now().toString(36);
  const sku = 'UI-' + run.toUpperCase();
  const staffEmail = 'staff-' + run + '@example.test';
  const managerEmail = 'manager-' + run + '@example.test';
  const employeePassword = crypto.randomUUID();

  render(<MantineProvider env="test"><QueryClientProvider client={queryClient}>
    <MemoryRouter><App /></MemoryRouter>
  </QueryClientProvider></MantineProvider>);

  async function login(email: string, password: string) {
    await user.type(await screen.findByLabelText(/^Work email/), email);
    await user.type(screen.getByLabelText(/^Password/), password);
    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    await screen.findByRole('heading', { name: 'Dashboard' }, { timeout: 5000 });
  }
  async function navigate(name: string) {
    const navigation = await screen.findByRole('navigation', { name: 'Main navigation' });
    await user.click(within(navigation).getByRole('link', { name }));
  }
  async function fill(label: string, value: string, area: HTMLElement = document.body) {
    const input = await within(area).findByLabelText(label, { exact: false });
    await user.clear(input);
    await user.type(input, value);
  }
  async function choose(label: string, option: string | RegExp, area: HTMLElement = document.body) {
    await user.click(await within(area).findByLabelText(label, { exact: false, selector: 'input' }));
    await user.click(await screen.findByRole('option', { name: option }, { timeout: 5000 }));
  }
  async function createItem(name: string, itemSku: string, level: string) {
    await user.click(await screen.findByRole('button', { name: /Add item/ }));
    const dialog = screen.getByRole('dialog');
    await fill('Name', name, dialog);
    await fill('SKU', itemSku, dialog);
    await fill('Unit', 'each', dialog);
    await fill('Reorder level', level, dialog);
    await user.click(within(dialog).getByRole('button', { name: 'Save item' }));
    await findRow(itemSku);
  }
  async function createEmployee(email: string, role: 'STAFF' | 'MANAGER') {
    await user.click(await screen.findByRole('button', { name: /Add employee/ }));
    const dialog = screen.getByRole('dialog');
    await fill('Name', role + ' workflow', dialog);
    await fill('Email', email, dialog);
    await choose('Role', role, dialog);
    await fill('Initial password', employeePassword, dialog);
    await user.click(within(dialog).getByRole('button', { name: 'Save employee' }));
    await screen.findByText(email);
  }
  async function movement(type: RegExp, quantity: string, result: number, adjustment = false) {
    await choose('Movement type', type);
    await fill('Quantity', quantity);
    if (adjustment) {
      await choose('Direction', 'INCREASE');
      await fill('Reason', 'Cycle count correction');
    }
    await user.click(screen.getByRole('button', { name: 'Submit movement' }));
    expect(await screen.findByText('Confirmed balance after this movement: ' + result + '.', {}, { timeout: 12000 })).toBeVisible();
  }

  await login(adminEmail!, adminPassword!);
  await navigate('Inventory');
  await createItem('Worker verification', sku, '10');
  const trackedRow = await findRow(sku);
  await user.click(within(trackedRow).getByRole('button', { name: 'View' }));
  expect(await within(await screen.findByRole('dialog')).findByText('Worker verification')).toBeVisible();
  await user.keyboard('{Escape}');
  await user.click(within(await findRow(sku)).getByRole('button', { name: 'Edit' }));
  const edit = await screen.findByRole('dialog');
  await fill('Name', 'Tracked inventory', edit);
  await user.click(within(edit).getByRole('button', { name: 'Save item' }));
  await screen.findByText('Tracked inventory');
  const disposable = sku + '-DEL';
  await createItem('Disposable inventory', disposable, '0');
  await user.click(within(await findRow(disposable)).getByRole('button', { name: 'Delete' }));
  await user.click(await screen.findByRole('button', { name: 'Confirm delete' }));
  await waitFor(() => expect(screen.queryByText(disposable)).not.toBeInTheDocument());

  await navigate('Employees');
  await createEmployee(staffEmail, 'STAFF');
  await createEmployee(managerEmail, 'MANAGER');
  const employeeRow = await findRow(managerEmail);
  await user.click(within(employeeRow).getByRole('button', { name: 'Edit' }));
  const editEmployee = await screen.findByRole('dialog');
  await fill('Name', 'Manager verification', editEmployee);
  await user.click(within(editEmployee).getByRole('button', { name: 'Save employee' }));
  await screen.findByText('Manager verification');

  await user.click(screen.getByRole('button', { name: 'Sign out' }));
  await login(staffEmail, employeePassword);
  expect(screen.queryByRole('link', { name: 'Employees' })).not.toBeInTheDocument();
  expect(screen.queryByRole('link', { name: 'Low-Stock Alerts' })).not.toBeInTheDocument();
  await navigate('Stock Movements');
  await choose('Item', new RegExp(sku));
  await movement(/^IN —/, '20', 20);
  await movement(/^OUT —/, '15', 5);
  await navigate('Movement History');
  expect(await screen.findAllByText(sku)).toHaveLength(2);
  await user.click(screen.getByRole('button', { name: 'Sign out' }));

  await login(managerEmail, employeePassword);
  await navigate('Stock Movements');
  await choose('Item', new RegExp(sku));
  await movement(/^ADJUSTMENT —/, '2', 7, true);
  await navigate('Low-Stock Alerts');
  await choose('Item', new RegExp(sku));
  const alert = await findRow(sku);
  expect(within(alert).getByText('5')).toBeVisible();
  await user.click(within(alert).getByRole('button', { name: 'View' }));
  expect(await screen.findByText(/Current inventory: Tracked inventory · 7/)).toBeVisible();
}, 60000);
