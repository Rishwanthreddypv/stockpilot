import { randomUUID } from 'node:crypto';
import { env } from 'node:process';
import { expect, type APIRequestContext, type Locator, type Page } from '@playwright/test';

export const api = 'http://127.0.0.1:18089';
const mailpit = 'http://127.0.0.1:' + (env.STOCKPILOT_E2E_MAILPIT_PORT ?? '18025');
export const admin = { email: 'playwright-admin@example.test', password: env.STOCKPILOT_E2E_ADMIN_PASSWORD! };

export function suffix() {
  return randomUUID().slice(0, 8).toUpperCase();
}

export async function apiLogin(request: APIRequestContext, credentials = admin) {
  const { email, password } = credentials;
  const response = await request.post(api + '/api/auth/login', { data: { email, password } });
  expect(response.status()).toBe(200);
  const { accessToken } = await response.json();
  return { Authorization: 'Bearer ' + accessToken };
}

export async function createEmployee(request: APIRequestContext, headers: Record<string, string>, role: 'STAFF' | 'MANAGER') {
  const credentials = { email: role.toLowerCase() + '-' + suffix() + '@example.test', password: randomUUID() };
  const response = await request.post(api + '/api/users', { headers, data: { ...credentials, name: 'E2E ' + role, role } });
  expect(response.status()).toBe(201);
  return { ...credentials, id: (await response.json()).id as number };
}

export async function createItem(request: APIRequestContext, headers: Record<string, string>, sku: string, reorderLevel = 10) {
  const response = await request.post(api + '/api/items', {
    headers, data: { sku, name: 'E2E ' + sku, unit: 'each', reorderLevel, reorderQty: 20 },
  });
  expect(response.status()).toBe(201);
  return { sku, id: (await response.json()).id as number };
}

export async function login(page: Page, credentials = admin) {
  await page.goto('/login');
  await page.getByLabel(/^Work email/).fill(credentials.email);
  await page.getByLabel(/^Password/).fill(credentials.password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
}

export async function openPage(page: Page, name: string) {
  await page.getByRole('navigation', { name: 'Main navigation' }).getByRole('link', { name, exact: true }).click();
}

export function row(page: Page, sku: string) {
  return page.getByRole('row').filter({ has: page.getByText(sku, { exact: true }) });
}

export async function pick(input: Locator, page: Page, option: string | RegExp) {
  await input.click();
  await page.getByRole('option', { name: option }).click();
}

export async function findItem(page: Page, sku: string) {
  const input = page.getByLabel(/^Item/).and(page.locator('input'));
  await input.click();
  await input.press('ControlOrMeta+A');
  await input.pressSequentially(sku);
  await page.getByRole('option', { name: new RegExp(sku) }).click();
  await expect(input).toHaveValue(new RegExp('^' + sku + ' '));
}

export async function movement(page: Page, sku: string, type: 'IN' | 'OUT' | 'ADJUSTMENT', quantity: number, balance?: number) {
  const item = page.getByLabel(/^Item/).and(page.locator('input'));
  if (!(await item.inputValue()).startsWith(sku + ' ')) await findItem(page, sku);
  await pick(page.getByLabel(/^Movement type/).and(page.locator('input')), page, new RegExp('^' + type + ' '));
  await page.getByLabel(/^Quantity/).fill(String(quantity));
  if (type === 'ADJUSTMENT') {
    await pick(page.getByLabel(/^Direction/).and(page.locator('input')), page, 'INCREASE');
    await page.getByLabel(/^Reason/).fill('E2E cycle count');
  }
  const submit = page.getByRole('button', { name: 'Submit movement' });
  await Promise.all([
    page.waitForResponse((response) => response.url() === api + '/api/movements' && response.request().method() === 'POST')
      .then((response) => expect(response.status()).toBe(201)),
    submit.click(),
  ]);
  if (balance === undefined) {
    await expect(page.getByText('Movement failed', { exact: true })).toBeVisible();
  } else {
    await expect(page.getByText('Confirmed balance after this movement: ' + balance + '.', { exact: true })).toBeVisible();
  }
}

export async function waitForEmail(request: APIRequestContext, sku: string) {
  await expect.poll(async () => {
    const response = await request.get(mailpit + '/api/v1/messages');
    expect(response.status()).toBe(200);
    const body: { messages: { Subject: string }[] } = await response.json();
    return body.messages.some((message) => message.Subject === 'StockPilot low stock: ' + sku);
  }).toBe(true);
}

export async function readChaos(request: APIRequestContext) {
  const response = await request.get(mailpit + '/api/v1/chaos');
  expect(response.status(), 'Start the dedicated Mailpit test instance with --enable-chaos').toBe(200);
  return response.json();
}

export async function setChaos(request: APIRequestContext, data: object) {
  const response = await request.put(mailpit + '/api/v1/chaos', { data });
  expect(response.status()).toBe(200);
}
