import { readFile } from 'node:fs/promises';
import { expect, test } from '@playwright/test';
import {
  admin, api, apiLogin, createEmployee, createItem, findItem, login, movement, openPage, readChaos, row,
  setChaos, suffix, waitForEmail,
} from './fixtures';

test('redirects protected pages, rejects bad login, restores a session, and signs out', async ({ page, request }) => {
  await page.goto('/inventory');
  await expect(page).toHaveURL(/\/login$/);
  await page.getByLabel(/^Work email/).fill(admin.email);
  await page.getByLabel(/^Password/).fill('invalid-e2e-password');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByText('Invalid email or password')).toBeVisible();

  await login(page);
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
  await expect(page.getByText('Live updates connected')).toBeVisible();
  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page).toHaveURL(/\/login$/);
  expect(await page.evaluate(() => JSON.parse(sessionStorage.getItem('stockpilot-session') ?? '{}').state?.session))
    .toBeNull();
  expect((await request.get(api + '/api/items')).status()).toBe(401);
});

test('ADMIN creates an employee and creates, edits, finds, paginates, and deletes inventory', async ({ page, request }) => {
  const headers = await apiLogin(request);
  const prefix = 'AUDIT-' + suffix();
  await login(page);
  await openPage(page, 'Employees');
  await page.getByRole('button', { name: /Add employee/ }).click();
  let dialog = page.getByRole('dialog');
  const email = 'new-' + suffix() + '@example.test';
  await dialog.getByLabel(/^Name/).fill('Playwright employee');
  await dialog.getByLabel(/^Email/).fill(email);
  await dialog.getByLabel(/^Initial password/).fill('Disposable-e2e-password-2026');
  await dialog.getByRole('button', { name: 'Save employee' }).click();
  await expect(page.getByRole('table', { name: 'Employees' }).getByText(email)).toBeVisible();

  await openPage(page, 'Inventory');
  await page.getByRole('button', { name: /Add item/ }).click();
  dialog = page.getByRole('dialog');
  const sku = prefix + '-01';
  await dialog.getByLabel(/^Name/).fill('Disposable crate');
  await dialog.getByLabel(/^SKU/).fill(sku);
  await dialog.getByLabel(/^Unit/).fill('each');
  await dialog.getByRole('button', { name: 'Save item' }).click();
  await expect(row(page, sku)).toBeVisible();
  await row(page, sku).getByRole('button', { name: 'Edit' }).click();
  await dialog.getByLabel(/^Name/).fill('Edited crate');
  await dialog.getByRole('button', { name: 'Save item' }).click();
  await expect(row(page, sku)).toContainText('Edited crate');

  for (let index = 2; index <= 11; index++) {
    await createItem(request, headers, prefix + '-' + String(index).padStart(2, '0'), 0);
  }
  await page.getByLabel('Search inventory').fill(prefix);
  await expect(page.getByText('11 results', { exact: true })).toBeVisible();
  await expect(page.getByRole('table').locator('tbody tr')).toHaveCount(10);
  await page.getByRole('button', { name: '2', exact: true }).click();
  await expect(page.getByRole('table').locator('tbody tr')).toHaveCount(1);
  await expect(row(page, sku)).toBeVisible();
  await row(page, sku).getByRole('button', { name: 'Delete' }).click();
  await dialog.getByRole('button', { name: 'Confirm delete' }).click();
  await expect(page.getByText('10 results', { exact: true })).toBeVisible();
  await expect(row(page, sku)).toHaveCount(0);
});

test('real worker processes IN, OUT, and ADJUSTMENT, protects STAFF, and recovers Inventory across an SSE break', async ({ page, request }) => {
  const headers = await apiLogin(request);
  const staff = await createEmployee(request, headers, 'STAFF');
  const manager = await createEmployee(request, headers, 'MANAGER');
  const stock = await createItem(request, headers, 'LIVE-' + suffix());
  const staffHeaders = await apiLogin(request, staff);
  expect((await request.get(api + '/api/alerts', { headers: staffHeaders })).status()).toBe(403);

  // Only interrupt the actual SSE fetch. All stock and alert reads still use the running backend.
  await page.addInitScript(() => {
    const nativeFetch = window.fetch.bind(window);
    window.fetch = (input, init) => {
      if (!String(input).endsWith('/api/events/stream')) return nativeFetch(input, init);
      const fault = new AbortController();
      const interrupt = () => fault.abort();
      window.addEventListener('e2e-disconnect-stock-stream', interrupt, { once: true, signal: init?.signal ?? undefined });
      const signal = init?.signal ? AbortSignal.any([init.signal, fault.signal]) : fault.signal;
      return nativeFetch(input, { ...init, signal });
    };
  });
  await login(page);
  await openPage(page, 'Inventory');
  await page.getByLabel('Search inventory').fill(stock.sku);
  await expect(row(page, stock.sku).getByRole('cell', { name: '0 each' })).toBeVisible();
  await expect(page.getByText('Live updates connected')).toBeVisible();

  const staffPage = await page.context().newPage();
  try {
    await login(staffPage, staff);
    await expect(staffPage.getByRole('link', { name: 'Low-Stock Alerts' })).toHaveCount(0);
    await expect(staffPage.getByRole('link', { name: 'Employees' })).toHaveCount(0);
    await staffPage.goto('/alerts');
    await expect(staffPage.getByText('Your role does not have access to this page.')).toBeVisible();
    await openPage(staffPage, 'Stock Movements');
    await movement(staffPage, stock.sku, 'IN', 20, 20);
    await expect(row(page, stock.sku).getByRole('cell', { name: '20 each' })).toBeVisible();
    await movement(staffPage, stock.sku, 'OUT', 15, 5);
    await expect(row(page, stock.sku).getByRole('cell', { name: '5 each' })).toBeVisible();
    await waitForEmail(request, stock.sku);

    await page.route('**/api/events/stream', (route) => route.abort('internetdisconnected'));
    await page.evaluate(() => window.dispatchEvent(new Event('e2e-disconnect-stock-stream')));
    await expect(page.getByText('Reconnecting', { exact: true })).toBeVisible();
    await movement(staffPage, stock.sku, 'OUT', 1, 4);
    await expect(row(page, stock.sku).getByRole('cell', { name: '5 each' })).toBeVisible();
    await page.unroute('**/api/events/stream');
    await expect(page.getByText('Live updates connected')).toBeVisible();
    await expect(row(page, stock.sku).getByRole('cell', { name: '4 each' })).toBeVisible();

    await movement(staffPage, stock.sku, 'OUT', 100);
    await expect(row(page, stock.sku).getByRole('cell', { name: '4 each' })).toBeVisible();
    const alertResponse = await request.get(api + '/api/alerts?itemId=' + stock.id, { headers });
    expect(alertResponse.status()).toBe(200);
    expect((await alertResponse.json()).content).toMatchObject([{ sku: stock.sku, onHand: 5, status: 'SENT' }]);
    await openPage(staffPage, 'Movement History');
    await findItem(staffPage, stock.sku);
    await staffPage.getByRole('button', { name: 'Apply filters' }).click();
    await expect(staffPage.getByRole('table').locator('tbody tr')).toHaveCount(4);
    await expect(staffPage.getByRole('table').getByText('Failed', { exact: true })).toBeVisible();
  } finally {
    await staffPage.close();
  }

  const managerPage = await page.context().newPage();
  try {
    await login(managerPage, manager);
    await openPage(managerPage, 'Stock Movements');
    await movement(managerPage, stock.sku, 'ADJUSTMENT', 3, 7);
    await expect(row(page, stock.sku).getByRole('cell', { name: '7 each' })).toBeVisible();
  } finally {
    await managerPage.close();
  }
});

test('retries a failed email through the worker, combines audit filters, and downloads the matching CSV', async ({ page, request }) => {
  const headers = await apiLogin(request);
  const manager = await createEmployee(request, headers, 'MANAGER');
  const loginManager = await apiLogin(request, manager);
  const stock = await createItem(request, headers, 'CSV-' + suffix());
  await login(page, manager);
  await openPage(page, 'Stock Movements');
  await movement(page, stock.sku, 'IN', 20, 20);

  const original = await readChaos(request);
  try {
    // Reject recipients on the disposable SMTP sink while keeping the real notifier and worker in use.
    await setChaos(request, { ...original, Recipient: { ErrorCode: 550, Probability: 100 } });
    await movement(page, stock.sku, 'OUT', 15, 5);
    await expect.poll(async () => {
      const result = await request.get(api + '/api/alerts?itemId=' + stock.id, { headers: loginManager });
      return (await result.json()).content?.[0]?.status;
    }).toBe('FAILED');
  } finally {
    await setChaos(request, original);
  }
  await openPage(page, 'Low-Stock Alerts');
  await findItem(page, stock.sku);
  await expect(row(page, stock.sku).getByText('Failed', { exact: true })).toBeVisible();
  await row(page, stock.sku).getByRole('button', { name: 'Retry notification' }).click();
  await expect(row(page, stock.sku).getByText('Sent', { exact: true })).toBeVisible();
  await waitForEmail(request, stock.sku);
  const confirmed = await request.get(api + '/api/items/' + stock.id, { headers: loginManager });
  expect((await confirmed.json()).onHand).toBe(5);
  const history = await request.get(api + '/api/movements?itemId=' + stock.id, { headers: loginManager });
  const movements: { createdAt: string; createdBy: string }[] = (await history.json()).content;
  expect(movements).toHaveLength(2);
  const dates = movements.map(({ createdAt }) => createdAt.slice(0, 10)).sort();
  const alerts = await request.get(api + '/api/alerts?itemId=' + stock.id, { headers: loginManager });
  expect((await alerts.json()).content).toHaveLength(1);

  await openPage(page, 'Movement History');
  await findItem(page, stock.sku);
  await page.getByLabel('From date').fill(dates[0]);
  await page.getByLabel('To date').fill(dates[dates.length - 1]);
  await page.getByLabel('Employee ID').fill(String(manager.id));
  await page.getByRole('button', { name: 'Apply filters' }).click();
  await expect(page.getByRole('table').locator('tbody tr')).toHaveCount(2);
  await expect(row(page, stock.sku)).toHaveCount(2);
  const downloadPromise = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Export CSV' }).click();
  const download = await downloadPromise;
  expect(download.suggestedFilename()).toBe('movements.csv');
  const csv = await readFile((await download.path())!, 'utf8');
  expect(csv).toMatch(/^id,sku,type,direction,quantity,status,createdBy,/);
  expect(csv.trim().split('\r\n')).toHaveLength(3);
  expect(csv).toContain(',"' + stock.sku + '","OUT",,"15","COMPLETED","' + manager.id + '",');
  expect(csv).toContain(',"' + stock.sku + '","IN",,"20","COMPLETED","' + manager.id + '",');

  await page.getByLabel('Employee ID').fill('999999');
  await page.getByRole('button', { name: 'Apply filters' }).click();
  await expect(page.getByText('No matching movements.')).toBeVisible();
});
